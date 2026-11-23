package app.slabless.grading

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import org.opencv.core.Core
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.MatOfPoint
import org.opencv.core.MatOfPoint2f
import org.opencv.core.Point
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc

/** The card's four outer corners in the source image: top-left, top-right, bottom-right, bottom-left. */
data class CardQuad(val tl: Point, val tr: Point, val br: Point, val bl: Point) {
    val corners: List<Point> get() = listOf(tl, tr, br, bl)
}

/** A detected card plus how well its outline matches real edges in the photo (0..1). */
data class CardDetection(val quad: CardQuad, val support: Double)

/**
 * Finds the card in a photo, robust to busy backgrounds such as patterned playmats.
 *
 * 1. Candidates come from two sources: closed outlines in the edge map, and long straight
 *    lines (a card's sides are the longest straight edges in view; patterns make short ones)
 *    combined in pairs from two perpendicular directions.
 * 2. Each candidate must be card-shaped (≈63:88) and is scored by edge support: the share of
 *    its four sides that actually lies on an edge in the photo. A shape that cuts across the
 *    background scores low and is rejected.
 * 3. Of the well-supported candidates the largest wins (the card's printed inner frame is a
 *    strong rectangle too, but smaller than the card's outer edge).
 * 4. Each side is re-fitted to the edge pixels along it; corners are where those lines meet,
 *    which also handles the card's rounded corners.
 */
object CardDetector {

    private const val MIN_AREA_FRACTION = 0.08
    private const val MAX_AREA_FRACTION = 0.97
    /** A side must lie on photo edges for at least this share of its length. */
    private const val MIN_SIDE_SUPPORT = 0.45
    private const val MIN_SUPPORT = 0.65

    fun detect(bgr: Mat): CardQuad? = detectScored(bgr)?.quad

    fun detectScored(bgr: Mat): CardDetection? {
        val gray = Mat()
        val edges = Mat()
        val tolerant = Mat()
        try {
            Imgproc.cvtColor(bgr, gray, Imgproc.COLOR_BGR2GRAY)
            Imgproc.GaussianBlur(gray, gray, Size(5.0, 5.0), 0.0)
            Imgproc.Canny(gray, edges, 40.0, 120.0)
            // ±1 px tolerance when checking whether a side lies on an edge.
            Imgproc.dilate(edges, tolerant, Imgproc.getStructuringElement(Imgproc.MORPH_RECT, Size(3.0, 3.0)))
            val map = EdgeMap(tolerant)

            val imageArea = bgr.width().toDouble() * bgr.height()
            val candidates = (contourCandidates(edges) + lineCandidates(edges, bgr.width(), bgr.height()))
                .filter { q ->
                    val area = area(q)
                    area >= imageArea * MIN_AREA_FRACTION && area <= imageArea * MAX_AREA_FRACTION && cardShaped(q) && convex(q)
                }
                .mapNotNull { q -> map.support(q)?.let { CardDetection(q, it) } }
                .filter { it.support >= MIN_SUPPORT }
            if (candidates.isEmpty()) return null

            // Largest well-supported outline = the card's outer edge.
            val bestSupport = candidates.maxOf { it.support }
            val chosen = candidates.filter { it.support >= bestSupport - 0.15 }.maxBy { area(it.quad) }
            val refined = refineToEdges(chosen.quad, edges)?.takeIf { cardShaped(it) && convex(it) } ?: chosen.quad
            return CardDetection(refined, map.support(refined) ?: chosen.support)
        } finally {
            gray.release(); edges.release(); tolerant.release()
        }
    }

    // ---- Candidates ----------------------------------------------------------------------

    private fun contourCandidates(edges: Mat): List<CardQuad> {
        val closed = Mat()
        val hierarchy = Mat()
        val contours = mutableListOf<MatOfPoint>()
        try {
            // A light close joins small gaps in the card's outline without merging it with
            // the background (the old version's heavier dilation did exactly that).
            Imgproc.morphologyEx(edges, closed, Imgproc.MORPH_CLOSE, Imgproc.getStructuringElement(Imgproc.MORPH_RECT, Size(3.0, 3.0)))
            Imgproc.findContours(closed, contours, hierarchy, Imgproc.RETR_LIST, Imgproc.CHAIN_APPROX_SIMPLE)
            return contours
                .sortedByDescending { Imgproc.contourArea(it) }
                .take(40)
                .mapNotNull { c ->
                    val curve = MatOfPoint2f(*c.toArray())
                    val approx = MatOfPoint2f()
                    try {
                        Imgproc.approxPolyDP(curve, approx, 0.02 * Imgproc.arcLength(curve, true), true)
                        approx.toArray().takeIf { it.size == 4 }?.let { order(it.toList()) }
                    } finally {
                        curve.release(); approx.release()
                    }
                }
        } finally {
            closed.release(); hierarchy.release(); contours.forEach { it.release() }
        }
    }

    /** Line in normal form: points p with p·(cos θ, sin θ) = rho; θ in [0, π). */
    private data class NLine(val theta: Double, val rho: Double, val weight: Double)

    private fun lineCandidates(edges: Mat, width: Int, height: Int): List<CardQuad> {
        val segments = Mat()
        try {
            val minLen = 0.18 * min(width, height)
            Imgproc.HoughLinesP(edges, segments, 1.0, PI / 180, 60, minLen, 12.0)
            val lines = (0 until segments.rows()).map { r ->
                val v = segments.get(r, 0)
                normalForm(v[0], v[1], v[2], v[3])
            }
            if (lines.size < 4) return emptyList()

            // Dominant direction (length-weighted, 2° bins), and the perpendicular one.
            val bins = DoubleArray(90)
            lines.forEach { bins[((it.theta * 180 / PI) / 2).toInt().coerceIn(0, 89)] += it.weight }
            val quads = mutableListOf<CardQuad>()
            // Try the strongest two directions as "A" in case the strongest is the background's.
            bins.indices.sortedByDescending { bins[it] }.take(2).forEach { bin ->
                val a = (bin * 2 + 1) * PI / 180
                val familyA = clusterByRho(lines.filter { angleDiff(it.theta, a) < 8 * PI / 180 })
                val familyB = clusterByRho(lines.filter { angleDiff(it.theta, a + PI / 2) < 8 * PI / 180 })
                for (i in familyA.indices) for (j in i + 1 until familyA.size) {
                    for (k in familyB.indices) for (l in k + 1 until familyB.size) {
                        val corners = listOf(
                            intersect(familyA[i], familyB[k]), intersect(familyA[i], familyB[l]),
                            intersect(familyA[j], familyB[l]), intersect(familyA[j], familyB[k]),
                        )
                        if (corners.any { it == null }) continue
                        quads += order(corners.filterNotNull())
                    }
                }
            }
            return quads
        } finally {
            segments.release()
        }
    }

    private fun normalForm(x1: Double, y1: Double, x2: Double, y2: Double): NLine {
        var theta = atan2(x2 - x1, -(y2 - y1)) // normal direction
        var rho = x1 * cos(theta) + y1 * sin(theta)
        if (theta < 0) { theta += PI; rho = -rho }
        if (theta >= PI) { theta -= PI; rho = -rho }
        return NLine(theta, rho, hypot(x2 - x1, y2 - y1))
    }

    private fun angleDiff(a: Double, b: Double): Double {
        val d = abs(((a - b) % PI + PI) % PI)
        return min(d, PI - d)
    }

    /** Merges near-collinear lines; keeps the 7 strongest distinct lines of a direction. */
    private fun clusterByRho(lines: List<NLine>): List<NLine> {
        if (lines.isEmpty()) return emptyList()
        val ref = lines.maxBy { it.weight }.theta
        // Express every line with the reference angle so rho values are comparable.
        val aligned = lines.map { l -> if (abs(l.theta - ref) > PI / 2) NLine(if (l.theta < ref) l.theta + PI else l.theta - PI, -l.rho, l.weight) else l }
            .sortedBy { it.rho }
        val clusters = mutableListOf<MutableList<NLine>>()
        aligned.forEach { l -> if (clusters.isNotEmpty() && abs(clusters.last().last().rho - l.rho) < 8) clusters.last() += l else clusters += mutableListOf(l) }
        return clusters.map { c ->
            val w = c.sumOf { it.weight }
            NLine(c.sumOf { it.theta * it.weight } / w, c.sumOf { it.rho * it.weight } / w, w)
        }.sortedByDescending { it.weight }.take(7)
    }

    private fun intersect(a: NLine, b: NLine): Point? {
        val det = cos(a.theta) * sin(b.theta) - sin(a.theta) * cos(b.theta)
        if (abs(det) < 1e-6) return null
        val x = (a.rho * sin(b.theta) - b.rho * sin(a.theta)) / det
        val y = (b.rho * cos(a.theta) - a.rho * cos(b.theta)) / det
        return Point(x, y)
    }

    // ---- Scoring & refinement --------------------------------------------------------------

    /** Fast lookups into the (tolerant) edge map. */
    private class EdgeMap(m: Mat) {
        val w = m.width()
        val h = m.height()
        val data = ByteArray(w * h).also { m.get(0, 0, it) }

        fun on(x: Double, y: Double): Boolean {
            val xi = x.roundToInt()
            val yi = y.roundToInt()
            return xi in 0 until w && yi in 0 until h && data[yi * w + xi].toInt() != 0
        }

        /** Mean support of the four sides, or null if any side is barely on an edge. */
        fun support(q: CardQuad): Double? {
            val c = q.corners
            val sides = (0 until 4).map { i ->
                val a = c[i]
                val b = c[(i + 1) % 4]
                val len = dist(a, b)
                val n = max(10, (len / 2).toInt())
                // Skip the ends: rounded corners don't lie on the straight side.
                val hits = (0 until n).count { s ->
                    val t = 0.08 + 0.84 * s / (n - 1)
                    on(a.x + (b.x - a.x) * t, a.y + (b.y - a.y) * t)
                }
                hits.toDouble() / n
            }
            return if (sides.any { it < MIN_SIDE_SUPPORT }) null else sides.average()
        }
    }

    /** Re-fits each side to the edge pixels within a few px of it, then intersects the sides. */
    private fun refineToEdges(q: CardQuad, edges: Mat): CardQuad? {
        val nonZero = MatOfPoint()
        try {
            Core.findNonZero(edges, nonZero)
            val pts = nonZero.toArray()
            val c = q.corners
            val lines = (0 until 4).map { i ->
                val a = c[i]
                val b = c[(i + 1) % 4]
                val band = max(3.0, dist(a, b) * 0.006)
                val near = pts.filter { p ->
                    val t = projection(a, b, p)
                    t in 0.1..0.9 && distanceToLine(a, b, p) <= band
                }
                if (near.size < 20) return null
                fitLine(near)
            }
            val corners = (0 until 4).map { i -> intersectFitted(lines[(i + 3) % 4], lines[i]) ?: return null }
            return CardQuad(corners[0], corners[1], corners[2], corners[3])
        } finally {
            nonZero.release()
        }
    }

    private data class Fitted(val px: Double, val py: Double, val dx: Double, val dy: Double)

    private fun fitLine(points: List<Point>): Fitted {
        val mat = MatOfPoint2f(*points.toTypedArray())
        val out = Mat()
        try {
            Imgproc.fitLine(mat, out, Imgproc.DIST_HUBER, 0.0, 0.01, 0.01)
            out.convertTo(out, CvType.CV_32F)
            val v = FloatArray(4)
            out.get(0, 0, v)
            return Fitted(v[2].toDouble(), v[3].toDouble(), v[0].toDouble(), v[1].toDouble())
        } finally {
            mat.release(); out.release()
        }
    }

    private fun intersectFitted(l1: Fitted, l2: Fitted): Point? {
        val det = l1.dx * l2.dy - l1.dy * l2.dx
        if (abs(det) < 1e-9) return null
        val t = ((l2.px - l1.px) * l2.dy - (l2.py - l1.py) * l2.dx) / det
        return Point(l1.px + t * l1.dx, l1.py + t * l1.dy)
    }

    // ---- Geometry helpers ------------------------------------------------------------------

    /** Orders corners TL, TR, BR, BL; a landscape-looking card is turned to portrait. */
    internal fun order(pts: List<Point>): CardQuad {
        val bySum = pts.sortedBy { it.x + it.y }
        val byDiff = pts.sortedBy { it.y - it.x }
        var q = CardQuad(tl = bySum.first(), tr = byDiff.first(), br = bySum.last(), bl = byDiff.last())
        if (dist(q.tl, q.tr) > dist(q.tl, q.bl) * 1.15) {
            q = CardQuad(tl = q.bl, tr = q.tl, br = q.tr, bl = q.br)
        }
        return q
    }

    private fun cardShaped(q: CardQuad): Boolean {
        val width = (dist(q.tl, q.tr) + dist(q.bl, q.br)) / 2
        val height = (dist(q.tl, q.bl) + dist(q.tr, q.br)) / 2
        if (width < 1 || height < 1) return false
        // Perspective changes the apparent ratio a little; a tilted phone shouldn't distort more.
        if (abs(width / height - CardGeometry.ASPECT) > 0.12) return false
        // Opposite sides of a card seen at a moderate angle have similar lengths.
        val w = dist(q.tl, q.tr) / dist(q.bl, q.br)
        val h = dist(q.tl, q.bl) / dist(q.tr, q.br)
        return w in 0.75..1.33 && h in 0.75..1.33
    }

    private fun convex(q: CardQuad): Boolean {
        val c = q.corners
        val signs = (0 until 4).map { i ->
            val a = c[i]; val b = c[(i + 1) % 4]; val d = c[(i + 2) % 4]
            (b.x - a.x) * (d.y - b.y) - (b.y - a.y) * (d.x - b.x) > 0
        }
        return signs.all { it } || signs.none { it }
    }

    private fun area(q: CardQuad): Double {
        val c = q.corners
        return abs((0 until 4).sumOf { i -> c[i].x * c[(i + 1) % 4].y - c[(i + 1) % 4].x * c[i].y }) / 2
    }

    private fun projection(a: Point, b: Point, p: Point): Double {
        val dx = b.x - a.x
        val dy = b.y - a.y
        return ((p.x - a.x) * dx + (p.y - a.y) * dy) / (dx * dx + dy * dy)
    }

    private fun distanceToLine(a: Point, b: Point, p: Point): Double {
        val dx = b.x - a.x
        val dy = b.y - a.y
        return abs(dy * p.x - dx * p.y + b.x * a.y - b.y * a.x) / hypot(dx, dy)
    }

    internal fun dist(a: Point, b: Point) = hypot(a.x - b.x, a.y - b.y)
}

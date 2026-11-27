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
import kotlin.math.sqrt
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

    /** The same quad in an image [factor] times as large. */
    fun scaled(factor: Double) = CardQuad(tl * factor, tr * factor, br * factor, bl * factor)

    private operator fun Point.times(f: Double) = Point(x * f, y * f)
}

/**
 * A detected card plus how well its outline matches real edges in the photo (0..1), overall
 * and per side ([sides]: top, right, bottom, left).
 */
data class CardDetection(val quad: CardQuad, val support: Double, val sides: List<Double> = emptyList())

/**
 * Finds the card in a photo, robust to busy backgrounds such as patterned playmats and to
 * glare on foil borders.
 *
 * 1. Candidates come from three sources: closed outlines in the edge map; long straight
 *    lines, ranked by length and by colour contrast across them (card on one side, table on
 *    the other), combined in pairs from two perpendicular directions; and pairs of the
 *    clearest parallel lines whose ends are joined by the best-supported sides, for sides that
 *    only show as broken pieces (sparkly foil, glare).
 * 2. Each candidate must be card-shaped: after undoing the perspective its ratio must be close
 *    to 63:88 ([trueAspect]). It is scored by edge support: the share of its four sides that
 *    lies on an edge running across that side. A shape that cuts across the table scores low.
 * 3. A card's printed inner frame is also a strong rectangle, and where glare hides the outer
 *    edge a candidate may follow the inner frame on some sides. Each side is therefore pushed
 *    outwards to a parallel edge further out if only a calm band (the border) lies between.
 * 4. The largest result wins; each side is re-fitted to the edge pixels along it and the
 *    corners are where those lines meet, which also handles the card's rounded corners.
 */
object CardDetector {

    private const val MIN_AREA_FRACTION = 0.08
    private const val MAX_AREA_FRACTION = 0.97
    /** A side must lie on photo edges for at least this share of its length. */
    private const val MIN_SIDE_SUPPORT = 0.45
    private const val MIN_SUPPORT = 0.65
    /** Allowed difference from 63/88 after undoing perspective. */
    private const val ASPECT_TOLERANCE = 0.03
    /** Typical phone main-camera focal length, in units of the image's longest side. */
    private const val TYPICAL_FOCAL = 0.85
    private val FOCAL_RANGE = listOf(0.6, 0.75, 0.9, 1.1, 1.3)
    /** Lines per direction used to complete broken sides, how far past their ends to look, and in what steps. */
    private const val BRIDGE_LINES = 5
    private const val BRIDGE_REACH = 60
    private const val BRIDGE_STEP = 8
    private const val EXPAND_MIN_PX = 4
    /** Up to ~13 mm: the art window's top edge can be that far below the card's top. */
    private const val EXPAND_MAX_FRACTION = 0.15
    private const val EXPAND_MIN_SUPPORT = 0.4
    private const val EXPAND_MAX_ROUGHNESS = 2.5
    private const val EXPAND_WEAK_SUPPORT = 0.3
    /** Colour difference (8-bit Lab units) that counts as "looks different". */
    private const val EXPAND_MIN_CONTRAST = 25.0
    private const val PROFILE_PARTS = 12
    /** Colour-mask outlines ([maskCandidates]) are worked out on a copy at most this big... */
    private const val MASK_MAX_SIDE = 640.0
    /** ...the table's colours sampled in this share of the picture along its edges... */
    private const val MASK_BORDER = 0.04
    /** ...as up to this many colours, each kept if it covers at least this share of that band... */
    private const val MASK_COLOURS = 3
    private const val MASK_MIN_SHARE = 0.12
    /** ...and a pixel is table within 1.3× the colour's 95th-percentile spread, at least this (Lab units). */
    private const val MASK_MIN_DIST = 12.0
    /** How far a rough colour-mask side may be moved onto an edge, as a share of the outline's diagonal. */
    private const val SNAP_FRACTION = 0.04
    /** ...after which each end may still move this many px on its own. */
    private const val SNAP_TILT = 8

    fun detect(bgr: Mat): CardQuad? = detectScored(bgr)?.quad

    fun detectScored(bgr: Mat): CardDetection? {
        val smooth = Mat()
        val gray = Mat()
        val lab = Mat()
        val edges = Mat()
        val channels = mutableListOf<Mat>()
        try {
            Imgproc.GaussianBlur(bgr, smooth, Size(5.0, 5.0), 0.0)
            Imgproc.cvtColor(smooth, gray, Imgproc.COLOR_BGR2GRAY)
            Imgproc.cvtColor(smooth, lab, Imgproc.COLOR_BGR2Lab)
            // Edges in colour, not just brightness: a dark blue card back on a dark mat differs
            // in colour only. Each channel is searched and the strongest gradient kept.
            Core.split(smooth, channels)
            val map = EdgeMap.fromChannels(channels, gray, lab, edges)

            val imageArea = bgr.width().toDouble() * bgr.height()
            val longSide = max(bgr.width(), bgr.height()).toDouble()
            val center = Point(bgr.width() / 2.0, bgr.height() / 2.0)
            fun plausible(q: CardQuad): Boolean {
                val area = area(q)
                return area >= imageArea * MIN_AREA_FRACTION && area <= imageArea * MAX_AREA_FRACTION &&
                    convex(q) && cardShaped(q, center, longSide)
            }
            val all = (contourCandidates(edges) + lineCandidates(edges, bgr.width(), bgr.height(), map) + maskCandidates(lab).mapNotNull { snapSides(it, map) })
            val candidates = all
                .filter(::plausible)
                .mapNotNull { q -> map.support(q)?.let { CardDetection(q, it) } }
                .filter { it.support >= MIN_SUPPORT }
            if (candidates.isEmpty()) return null

            // Some candidates are the card's printed inner frame on one or more sides (the outer
            // edge was lost in glare there): push those sides out to the card's real edge. A
            // side's move is kept only if the result is closer to a real card's shape, so a line
            // on the table can't win. Then the largest outline is the card's outer edge.
            val bestSupport = candidates.maxOf { it.support }
            val expanded = candidates.filter { it.support >= bestSupport - 0.15 }
                .sortedByDescending { it.support }
                .take(12)
                .map { expand(it.quad, map, ::plausible) }
            val chosen = expanded.maxBy { area(it) }
            val refined = refineToEdges(chosen, map)?.takeIf(::plausible) ?: chosen
            val sides = refined.corners.indices.map { i -> map.segmentSupport(refined.corners[i], refined.corners[(i + 1) % 4]) }
            return CardDetection(refined, sides.average(), sides)
        } finally {
            smooth.release(); gray.release(); lab.release(); edges.release(); channels.forEach { it.release() }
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

    /**
     * Outlines from colour instead of edges: the table is whatever looks like the main colours around the
     * picture's edges (we ask for a plain surface), and the card is the largest patch that doesn't. On a
     * busy full-art holo card the art makes over a thousand line segments and the card's own sides lose
     * out among them (card-videos25: card found in 14 of 55 frames, though whole and sharp in most); its
     * outline against the table stays simple. The result is rough (art the table's colour leaves holes,
     * which the hull closes; a dark border can match a dark mat), so these only join the other candidates:
     * the same shape and edge-support checks pick, and the expand/refine steps move sides onto the edges.
     */
    private fun maskCandidates(lab: Mat): List<CardQuad> {
        val scale = min(1.0, MASK_MAX_SIDE / max(lab.width(), lab.height()).toDouble())
        val small = Mat()
        val samples = Mat()
        val labels = Mat()
        val centers = Mat()
        val mask = Mat()
        val ccLabels = Mat()
        val stats = Mat()
        val centroids = Mat()
        val hierarchy = Mat()
        val contours = mutableListOf<MatOfPoint>()
        try {
            Imgproc.resize(lab, small, Size(), scale, scale, Imgproc.INTER_AREA)
            val w = small.width()
            val h = small.height()
            val px = ByteArray(w * h * 3).also { small.get(0, 0, it) }
            fun v(i: Int, c: Int) = (px[i * 3 + c].toInt() and 0xff).toFloat()
            val band = max(2, (MASK_BORDER * min(w, h)).toInt())
            val border = ArrayList<Int>()
            var n = 0
            for (y in 0 until h) for (x in 0 until w) {
                if (x < band || y < band || x >= w - band || y >= h - band) { if (n++ % 3 == 0) border += y * w + x }
            }
            if (border.size < 50) return emptyList()
            samples.create(border.size, 3, CvType.CV_32F)
            samples.put(0, 0, FloatArray(border.size * 3) { k -> v(border[k / 3], k % 3) })
            val k = MASK_COLOURS
            Core.kmeans(samples, k, labels, org.opencv.core.TermCriteria(org.opencv.core.TermCriteria.EPS + org.opencv.core.TermCriteria.MAX_ITER, 20, 1.0), 2, Core.KMEANS_PP_CENTERS, centers)
            val lab3 = IntArray(border.size).also { labels.get(0, 0, it) }
            val cen = FloatArray(k * 3).also { centers.get(0, 0, it) }
            val table = BooleanArray(w * h)
            for (c in 0 until k) {
                val members = border.indices.filter { lab3[it] == c }
                if (members.size < MASK_MIN_SHARE * border.size) continue
                fun d(i: Int) = sqrt((0..2).sumOf { ch -> ((v(i, ch) - cen[c * 3 + ch]) * (v(i, ch) - cen[c * 3 + ch])).toDouble() })
                val spread = members.map { d(border[it]) }.sorted()
                val limit = max(MASK_MIN_DIST, spread[(spread.size * 0.95).toInt().coerceAtMost(spread.size - 1)] * 1.3)
                for (i in 0 until w * h) if (!table[i] && d(i) < limit) table[i] = true
            }
            mask.create(h, w, CvType.CV_8UC1)
            mask.put(0, 0, ByteArray(w * h) { if (table[it]) 0 else -1 })
            Imgproc.morphologyEx(mask, mask, Imgproc.MORPH_OPEN, Imgproc.getStructuringElement(Imgproc.MORPH_RECT, Size(5.0, 5.0)))
            Imgproc.morphologyEx(mask, mask, Imgproc.MORPH_CLOSE, Imgproc.getStructuringElement(Imgproc.MORPH_RECT, Size(15.0, 15.0)))
            val count = Imgproc.connectedComponentsWithStats(mask, ccLabels, stats, centroids)
            if (count < 2) return emptyList()
            val biggest = (1 until count).maxBy { stats.get(it, Imgproc.CC_STAT_AREA)[0] }
            Core.compare(ccLabels, org.opencv.core.Scalar(biggest.toDouble()), mask, Core.CMP_EQ)
            Imgproc.findContours(mask, contours, hierarchy, Imgproc.RETR_EXTERNAL, Imgproc.CHAIN_APPROX_SIMPLE)
            val outline = contours.maxByOrNull { Imgproc.contourArea(it) } ?: return emptyList()
            val hullIdx = org.opencv.core.MatOfInt()
            Imgproc.convexHull(outline, hullIdx)
            val pts = outline.toArray()
            val hull = MatOfPoint2f(*hullIdx.toArray().map { pts[it] }.toTypedArray())
            hullIdx.release()
            val out = ArrayList<CardQuad>()
            val perimeter = Imgproc.arcLength(hull, true)
            for (eps in listOf(0.01, 0.02, 0.03, 0.05)) {
                val approx = MatOfPoint2f()
                Imgproc.approxPolyDP(hull, approx, eps * perimeter, true)
                val corners = approx.toArray()
                approx.release()
                if (corners.size == 4) { out += order(corners.map { Point(it.x / scale, it.y / scale) }); break }
            }
            val box = Imgproc.minAreaRect(hull)
            val boxPts = arrayOfNulls<Point>(4).also { box.points(it) }
            out += order(boxPts.map { Point(it!!.x / scale, it.y / scale) })
            hull.release()
            return out
        } catch (e: Exception) {
            return emptyList()
        } finally {
            small.release(); samples.release(); labels.release(); centers.release(); mask.release()
            ccLabels.release(); stats.release(); centroids.release(); hierarchy.release(); contours.forEach { it.release() }
        }
    }

    /** Line in normal form: points p with p·(cos θ, sin θ) = rho; θ in [0, π). */
    private data class NLine(val theta: Double, val rho: Double, val weight: Double, val p1: Point, val p2: Point, val contrast: Double = 0.0)

    private fun lineCandidates(edges: Mat, width: Int, height: Int, map: EdgeMap): List<CardQuad> {
        val segments = Mat()
        try {
            val minLen = 0.07 * min(width, height)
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
            // Try the strongest two directions as "A" in case the strongest is the background's, and the
            // two strongest perpendicular PAIRS: a card's sides come in a pair at right angles, the lines
            // in busy art (full-art holo cards) mostly don't, and they can outweigh the sides on their own.
            val single = bins.indices.sortedByDescending { bins[it] }.take(2)
            val paired = (0 until 45).sortedByDescending { bins[it] + bins[it + 45] }.take(2)
                .map { if (bins[it] >= bins[it + 45]) it else it + 45 }
            (single + paired).distinctBy { it % 45 }.forEach { bin ->
                val a = (bin * 2 + 1) * PI / 180
                val allA = clusterByRho(lines.filter { angleDiff(it.theta, a) < 8 * PI / 180 }, map)
                val allB = clusterByRho(lines.filter { angleDiff(it.theta, a + PI / 2) < 8 * PI / 180 }, map)
                val familyA = pick(allA)
                val familyB = pick(allB)
                // Sides that only show as broken pieces (sparkly foil, glare) never become one
                // clean line: complete them by joining the ends of the two clearest parallel
                // lines (card against table has the most contrast).
                val minLen = 0.1 * min(width, height)
                fun clearest(all: List<NLine>) = all.filter { it.weight >= minLen }.sortedByDescending { it.contrast }.take(BRIDGE_LINES)
                quads += bridged(clearest(allA), map) + bridged(clearest(allB), map)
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

    /**
     * For each pair of parallel lines, finds the two sides joining their ends: lines between
     * points near each line's end (within [BRIDGE_REACH] px along it) that best follow real
     * edges. The pieces a line was found from may stop short of the card's corners.
     */
    private fun bridged(family: List<NLine>, map: EdgeMap): List<CardQuad> {
        val quads = mutableListOf<CardQuad>()
        for (i in family.indices) for (j in i + 1 until family.size) {
            val a = family[i]
            val b = family[j]
            if (abs(a.rho - b.rho) < 40) continue
            // Common direction along the lines, ends of each line ordered along it.
            val dx = b.p2.x - b.p1.x
            val dy = b.p2.y - b.p1.y
            fun ordered(l: NLine) = if ((l.p2.x - l.p1.x) * dx + (l.p2.y - l.p1.y) * dy >= 0) l.p1 to l.p2 else l.p2 to l.p1
            val (a1, a2) = ordered(a)
            val (b1, b2) = ordered(b)
            val ua = unit(a1, a2) ?: continue
            val ub = unit(b1, b2) ?: continue
            val start = bestJoin(a1, ua, b1, ub, map) ?: continue
            val end = bestJoin(a2, ua, b2, ub, map) ?: continue
            quads += order(listOf(start.first, end.first, end.second, start.second))
        }
        return quads
    }

    private fun unit(p: Point, q: Point): Point? {
        val len = dist(p, q)
        return if (len < 1) null else Point((q.x - p.x) / len, (q.y - p.y) / len)
    }

    /** The best-supported segment from near [pa] (along [ua]) to near [pb] (along [ub]). */
    private fun bestJoin(pa: Point, ua: Point, pb: Point, ub: Point, map: EdgeMap): Pair<Point, Point>? {
        fun at(s: Int, t: Int, from: Pair<Point, Point>) =
            Point(from.first.x + ua.x * s, from.first.y + ua.y * s) to Point(from.second.x + ub.x * t, from.second.y + ub.y * t)
        // Coarse to fine: a quick, sparse look over the whole reach, then denser checks in
        // smaller steps around the best so far.
        var best = pa to pb
        var bestSupport = -1.0
        for ((reach, step, spacing) in listOf(Triple(BRIDGE_REACH, BRIDGE_STEP, 10.0), Triple(BRIDGE_STEP, 2, 4.0), Triple(2, 1, 2.0))) {
            val centre = best
            bestSupport = -1.0
            for (s in -reach..reach step step) for (t in -reach..reach step step) {
                val (p, q) = at(s, t, centre)
                val support = map.segmentSupport(p, q, spacing = spacing)
                if (support > bestSupport) { bestSupport = support; best = p to q }
            }
            if (bestSupport < MIN_SIDE_SUPPORT * 0.8) return null
        }
        return best.takeIf { bestSupport >= MIN_SIDE_SUPPORT }
    }

    private fun normalForm(x1: Double, y1: Double, x2: Double, y2: Double): NLine {
        var theta = atan2(x2 - x1, -(y2 - y1)) // normal direction
        var rho = x1 * cos(theta) + y1 * sin(theta)
        if (theta < 0) { theta += PI; rho = -rho }
        if (theta >= PI) { theta -= PI; rho = -rho }
        return NLine(theta, rho, hypot(x2 - x1, y2 - y1), Point(x1, y1), Point(x2, y2))
    }

    private fun angleDiff(a: Double, b: Double): Double {
        val d = abs(((a - b) % PI + PI) % PI)
        return min(d, PI - d)
    }

    /** Merges near-collinear lines; keeps the strongest and the outermost lines of a direction. */
    private fun clusterByRho(lines: List<NLine>, map: EdgeMap): List<NLine> {
        if (lines.isEmpty()) return emptyList()
        val ref = lines.maxBy { it.weight }.theta
        // Express every line with the reference angle so rho values are comparable.
        val aligned = lines.map { l -> if (abs(l.theta - ref) > PI / 2) l.copy(theta = if (l.theta < ref) l.theta + PI else l.theta - PI, rho = -l.rho) else l }
            .sortedBy { it.rho }
        val clusters = mutableListOf<MutableList<NLine>>()
        // Compare with the cluster's first line, not its last: a chain of short parallel lines
        // (foil sparkle in a border) must not join the card's edge to the printed face's edge.
        // Lines join a cluster only if they point the same way too: in a playmat's dot
        // columns, a line at another angle can pass close by without being the same line.
        aligned.forEach { l ->
            val home = clusters.firstOrNull { c -> abs(c.first().rho - l.rho) < 6 && abs(c.first().theta - l.theta) < 1.5 * PI / 180 }
            if (home != null) home += l else clusters += mutableListOf(l)
        }
        val merged = clusters.map { c ->
            val w = c.sumOf { it.weight }
            val theta = c.sumOf { it.theta * it.weight } / w
            val rho = c.sumOf { it.rho * it.weight } / w
            // The stretch of the line its segments cover.
            val dx = -sin(theta)
            val dy = cos(theta)
            val ts = c.flatMap { listOf(it.p1, it.p2) }.map { it.x * dx + it.y * dy }
            fun at(t: Double) = Point(rho * cos(theta) + t * dx, rho * sin(theta) + t * dy)
            NLine(theta, rho, w, at(ts.min()), at(ts.max()))
        }
        // A card's edge has card on one side and table on the other; a row of dots in a
        // playmat looks about the same on both sides.
        return merged.map { it.copy(contrast = map.sideContrast(it.p1, it.p2)) }
    }

    /**
     * The lines to combine into quads: the best by length and contrast, plus the two outermost
     * clear edges on each side (rows of printed text can score higher than a card edge broken
     * up by glare, but they lie inside the card).
     */
    private fun pick(all: List<NLine>): List<NLine> {
        fun score(l: NLine) = l.weight * l.contrast / (l.contrast + 15)
        val clear = all.filter { it.contrast >= 15 }.sortedBy { it.rho }
        return (all.sortedByDescending(::score).take(10) + clear.take(2) + clear.takeLast(2)).distinct()
    }

    private fun intersect(a: NLine, b: NLine): Point? {
        val det = cos(a.theta) * sin(b.theta) - sin(a.theta) * cos(b.theta)
        if (abs(det) < 1e-6) return null
        val x = (a.rho * sin(b.theta) - b.rho * sin(a.theta)) / det
        val y = (b.rho * cos(a.theta) - a.rho * cos(b.theta)) / det
        return Point(x, y)
    }

    // ---- Scoring & refinement --------------------------------------------------------------

    /**
     * Fast lookups into the edge map. An edge pixel only counts for a side when its gradient
     * runs across that side: a card edge does, while a patterned mat's edges point every way.
     */
    private class EdgeMap(edges: Mat, gray: Mat, lab: Mat, val gxs: FloatArray, val gys: FloatArray) {
        val w = edges.width()
        val h = edges.height()
        val data = ByteArray(w * h).also { edges.get(0, 0, it) }
        val grays = ByteArray(w * h).also { gray.get(0, 0, it) }
        val labs = ByteArray(w * h * 3).also { lab.get(0, 0, it) }

        companion object {
            /** Edges of all colour [channels] combined (into [edges]); per pixel, the strongest channel's gradient. */
            fun fromChannels(channels: List<Mat>, gray: Mat, lab: Mat, edges: Mat): EdgeMap {
                val w = gray.width()
                val n = w * gray.height()
                val gxs = FloatArray(n)
                val gys = FloatArray(n)
                val mag = FloatArray(n)
                val e = Mat()
                val gx = Mat()
                val gy = Mat()
                val bx = FloatArray(n)
                val by = FloatArray(n)
                try {
                    channels.forEachIndexed { i, ch ->
                        Imgproc.Canny(ch, e, 40.0, 120.0)
                        if (i == 0) e.copyTo(edges) else Core.bitwise_or(edges, e, edges)
                        Imgproc.Sobel(ch, gx, CvType.CV_32F, 1, 0)
                        Imgproc.Sobel(ch, gy, CvType.CV_32F, 0, 1)
                        gx.get(0, 0, bx)
                        gy.get(0, 0, by)
                        for (k in 0 until n) {
                            val m = bx[k] * bx[k] + by[k] * by[k]
                            if (m > mag[k]) { mag[k] = m; gxs[k] = bx[k]; gys[k] = by[k] }
                        }
                    }
                } finally {
                    e.release(); gx.release(); gy.release()
                }
                return EdgeMap(edges, gray, lab, gxs, gys)
            }
        }

        fun isEdge(x: Int, y: Int) = x in 0 until w && y in 0 until h && data[y * w + x].toInt() != 0

        /** An edge at (x, y) whose gradient is within ~30° of the unit normal (nx, ny). */
        fun isEdgeAcross(x: Int, y: Int, nx: Double, ny: Double): Boolean {
            if (!isEdge(x, y)) return false
            val i = y * w + x
            val gxv = gxs[i].toDouble()
            val gyv = gys[i].toDouble()
            return abs(gxv * nx + gyv * ny) >= 0.85 * hypot(gxv, gyv)
        }

        /** Share of a segment (between [from] and [to] of its length) lying on a matching edge, ±1 px. */
        fun segmentSupport(a: Point, b: Point, from: Double = 0.08, to: Double = 0.92, spacing: Double = 2.0): Double {
            val len = dist(a, b)
            if (len < 1) return 0.0
            val nx = -(b.y - a.y) / len
            val ny = (b.x - a.x) / len
            val n = max(10, (len / spacing).toInt())
            val hits = (0 until n).count { s ->
                val t = from + (to - from) * s / (n - 1)
                val x = a.x + (b.x - a.x) * t
                val y = a.y + (b.y - a.y) * t
                (-1..1).any { o -> isEdgeAcross((x + nx * o).roundToInt(), (y + ny * o).roundToInt(), nx, ny) }
            }
            return hits.toDouble() / n
        }

        /** Mean support of the four sides, or null if any side is barely on an edge. */
        fun support(q: CardQuad, minSide: Double = MIN_SIDE_SUPPORT): Double? {
            val c = q.corners
            // Skip the ends: rounded corners don't lie on the straight side.
            val sides = (0 until 4).map { i -> segmentSupport(c[i], c[(i + 1) % 4]) }
            return if (sides.any { it < minSide }) null else sides.average()
        }

        /**
         * How much brightness flickers along a strip parallel to a side (mean change per 3 px).
         * A card's border is calm, even under soft glare; a patterned table flickers.
         */
        fun roughness(a: Point, b: Point, nx: Double, ny: Double, fromOffset: Int, toOffset: Int): Double {
            if (toOffset < fromOffset) return 0.0
            val len = dist(a, b)
            val ux = (b.x - a.x) / len
            val uy = (b.y - a.y) / len
            var sum = 0.0
            var count = 0
            for (o in fromOffset..toOffset step 2) {
                var s = 0.12 * len
                while (s + 3 < 0.88 * len) {
                    val x = a.x + ux * s + nx * o
                    val y = a.y + uy * s + ny * o
                    val v1 = gray(x, y)
                    val v2 = gray(x + ux * 3, y + uy * 3)
                    if (v1 != null && v2 != null) { sum += abs(v1 - v2); count++ }
                    s += 3
                }
            }
            return if (count == 0) Double.MAX_VALUE else sum / count
        }

        /**
         * Whether a parallel edge [d] px outside a side can be the card's real edge. Either the
         * edge is clear and the band in between is calm (a plain border), or the strip beyond
         * the edge has the [table]'s colour while the strip just inside it does not (foil or the
         * name bar against the table); then even an edge mostly hidden by glare counts. A row
         * of printed text has card beyond it; a line on a patterned table has table on both
         * sides and a flickering band, and runs on past the card's corners.
         */
        fun isCardEdge(a: Point, b: Point, nx: Double, ny: Double, d: Int, support: Double, table: Array<DoubleArray?>): Boolean {
            // A card's edge stops at its corners; a line in the table's pattern runs on.
            val sa = Point(a.x + nx * d, a.y + ny * d)
            val sb = Point(b.x + nx * d, b.y + ny * d)
            val runsOn = max(segmentSupport(sa, sb, 1.12, 1.35), segmentSupport(sa, sb, -0.35, -0.12))
            if (runsOn > 0.6 * support + 0.05) return false
            if (support >= EXPAND_MIN_SUPPORT && roughness(a, b, nx, ny, 3, d - 3) <= EXPAND_MAX_ROUGHNESS) return true
            if (d < 10) return false
            // Compared place by place along the side, so glare over part of it (which brightens
            // the table there) only spoils those places.
            val inside = colourProfile(a, b, nx, ny, max(3, d - 15), d - 3)
            val beyond = colourProfile(a, b, nx, ny, d + 3, d + 15)
            var seen = 0
            var agree = 0
            for (k in table.indices) {
                val t = table[k] ?: continue
                val i = inside[k] ?: continue
                val o = beyond[k] ?: continue
                seen++
                if (colourDistance(o, t) < EXPAND_MIN_CONTRAST && colourDistance(i, t) >= EXPAND_MIN_CONTRAST) agree++
            }
            return seen >= 5 && agree >= 0.4 * seen
        }

        /**
         * Mean colour (Lab) of a strip parallel to a side, in [PROFILE_PARTS] pieces along it
         * (null = outside the picture).
         */
        private fun colourProfile(a: Point, b: Point, nx: Double, ny: Double, fromOffset: Int, toOffset: Int): Array<DoubleArray?> {
            val len = dist(a, b)
            val ux = (b.x - a.x) / len
            val uy = (b.y - a.y) / len
            return Array(PROFILE_PARTS) { k ->
                val sum = DoubleArray(3)
                var count = 0
                val from = (0.12 + 0.76 * k / PROFILE_PARTS) * len
                val to = (0.12 + 0.76 * (k + 1) / PROFILE_PARTS) * len
                for (o in fromOffset..toOffset step 2) {
                    var s = from
                    while (s < to) {
                        val xi = (a.x + ux * s + nx * o).roundToInt()
                        val yi = (a.y + uy * s + ny * o).roundToInt()
                        if (xi in 0 until w && yi in 0 until h) {
                            val i = (yi * w + xi) * 3
                            for (c in 0..2) sum[c] += (labs[i + c].toInt() and 0xff).toDouble()
                            count++
                        }
                        s += 3
                    }
                }
                if (count < 4) null else DoubleArray(3) { sum[it] / count }
            }
        }

        /** Typical colour difference (Lab) between the two sides of the segment a–b, 4–10 px out. */
        fun sideContrast(a: Point, b: Point): Double {
            val len = dist(a, b)
            if (len < 1) return 0.0
            val nx = -(b.y - a.y) / len
            val ny = (b.x - a.x) / len
            val diffs = (0 until 24).mapNotNull { k ->
                val t = (k + 0.5) / 24
                val x = a.x + (b.x - a.x) * t
                val y = a.y + (b.y - a.y) * t
                val left = meanLab(x, y, nx, ny, 4..10) ?: return@mapNotNull null
                val right = meanLab(x, y, -nx, -ny, 4..10) ?: return@mapNotNull null
                colourDistance(left, right)
            }.sorted()
            return if (diffs.isEmpty()) 0.0 else diffs[diffs.size / 2]
        }

        private fun meanLab(x: Double, y: Double, nx: Double, ny: Double, offsets: IntRange): DoubleArray? {
            val sum = DoubleArray(3)
            var count = 0
            for (o in offsets) {
                val xi = (x + nx * o).roundToInt()
                val yi = (y + ny * o).roundToInt()
                if (xi !in 0 until w || yi !in 0 until h) continue
                val i = (yi * w + xi) * 3
                for (c in 0..2) sum[c] += (labs[i + c].toInt() and 0xff).toDouble()
                count++
            }
            return if (count == 0) null else DoubleArray(3) { sum[it] / count }
        }

        private fun colourDistance(p: DoubleArray, q: DoubleArray): Double =
            sqrt((p[0] - q[0]) * (p[0] - q[0]) + (p[1] - q[1]) * (p[1] - q[1]) + (p[2] - q[2]) * (p[2] - q[2]))

        private fun gray(x: Double, y: Double): Int? {
            val xi = x.roundToInt()
            val yi = y.roundToInt()
            return if (xi in 0 until w && yi in 0 until h) grays[yi * w + xi].toInt() and 0xff else null
        }

        /**
         * For each side, looks outwards for a parallel edge a little further out that is the
         * card's real edge ([isCardEdge]); the side may currently be on the printed inner
         * frame, the art window or the face edge.
         */
        fun outwardShifts(q: CardQuad): List<Point?> {
            val c = q.corners
            val cx = c.sumOf { it.x } / 4
            val cy = c.sumOf { it.y } / 4
            val width = (dist(c[0], c[1]) + dist(c[3], c[2])) / 2
            val height = (dist(c[0], c[3]) + dist(c[1], c[2])) / 2
            return (0 until 4).map { i ->
                val a = c[i]
                val b = c[(i + 1) % 4]
                val len = dist(a, b)
                var nx = -(b.y - a.y) / len
                var ny = (b.x - a.x) / len
                // Point the normal away from the card's centre.
                if (((a.x + b.x) / 2 - cx) * nx + ((a.y + b.y) / 2 - cy) * ny < 0) { nx = -nx; ny = -ny }
                val maxShift = ((if (i % 2 == 0) height else width) * EXPAND_MAX_FRACTION).toInt()
                val support = DoubleArray(maxShift + 2) { d ->
                    if (d < EXPAND_MIN_PX) 0.0 else segmentSupport(Point(a.x + nx * d, a.y + ny * d), Point(b.x + nx * d, b.y + ny * d), 0.12, 0.88)
                }
                // What the table looks like, along the side: a strip beyond the whole search range.
                val table = colourProfile(a, b, nx, ny, maxShift + 12, maxShift + 32)
                // The outermost edge that passes.
                val best = (maxShift downTo EXPAND_MIN_PX).firstOrNull { d ->
                    support[d] >= EXPAND_WEAK_SUPPORT && support[d] >= support[d - 1] && support[d] >= support[d + 1] &&
                        isCardEdge(a, b, nx, ny, d, support[d], table)
                }
                best?.let { Point(nx * it, ny * it) }
            }
        }
    }

    /** The best version of [q] with any of its sides pushed out to a parallel edge further out. */
    private fun expand(q: CardQuad, map: EdgeMap, plausible: (CardQuad) -> Boolean): CardQuad {
        val shifts = map.outwardShifts(q)
        if (shifts.all { it == null }) return q
        // Prefer moving every side that found an edge; drop moves only if the shape then
        // can't be a card.
        return (15 downTo 0)
            .filter { mask -> (0 until 4).all { i -> mask and (1 shl i) == 0 || shifts[i] != null } }
            .sortedByDescending { Integer.bitCount(it) }
            .firstNotNullOfOrNull { mask -> shift(q, List(4) { i -> if (mask and (1 shl i) != 0) shifts[i] else null })?.takeIf(plausible) }
            ?: q
    }

    /** Moves each side by its shift (null = stays), re-intersecting neighbouring sides. */
    private fun shift(q: CardQuad, shifts: List<Point?>): CardQuad? {
        val c = q.corners
        val lines = (0 until 4).map { i ->
            val a = c[i]
            val b = c[(i + 1) % 4]
            val s = shifts[i] ?: Point(0.0, 0.0)
            Fitted(a.x + s.x, a.y + s.y, b.x - a.x, b.y - a.y)
        }
        val corners = (0 until 4).map { i -> intersectFitted(lines[(i + 3) % 4], lines[i]) ?: return null }
        return CardQuad(corners[0], corners[1], corners[2], corners[3])
    }

    /**
     * Moves each side of a rough outline ([maskCandidates]) onto the best-supported edge near it: each end
     * shifted along the side's normal by up to [SNAP_FRACTION] of the picture's long side, coarse then fine,
     * then the sides intersected.
     */
    private fun snapSides(q: CardQuad, map: EdgeMap): CardQuad? {
        val c = q.corners
        val reach = (SNAP_FRACTION * max(dist(c[0], c[2]), dist(c[1], c[3]))).roundToInt().coerceAtLeast(6)
        val sides = (0 until 4).map { i ->
            val a = c[i]
            val b = c[(i + 1) % 4]
            val len = dist(a, b)
            if (len < 1) return null
            val nx = -(b.y - a.y) / len
            val ny = (b.x - a.x) / len
            fun at(d1: Int, d2: Int) = Point(a.x + nx * d1, a.y + ny * d1) to Point(b.x + nx * d2, b.y + ny * d2)
            var best = 0 to 0
            var bestScore = -1.0
            fun tryAt(d1: Int, d2: Int) {
                val (p, r) = at(d1, d2)
                val score = map.segmentSupport(p, r)
                if (score > bestScore) { bestScore = score; best = d1 to d2 }
            }
            // the whole side moved first, then each end on its own (the outline's sides are near the right angle)
            for (d in -reach..reach step 2) tryAt(d, d)
            val (c1, c2) = best
            for (d1 in c1 - SNAP_TILT..c1 + SNAP_TILT step 2) for (d2 in c2 - SNAP_TILT..c2 + SNAP_TILT step 2) tryAt(d1, d2)
            val (f1, f2) = best
            for (d1 in f1 - 1..f1 + 1) for (d2 in f2 - 1..f2 + 1) tryAt(d1, d2)
            at(best.first, best.second)
        }
        val corners = (0 until 4).map { i ->
            val (p1, p2) = sides[(i + 3) % 4]
            val (p3, p4) = sides[i]
            lineIntersection(p1, p2, p3, p4) ?: return null
        }
        return CardQuad(corners[0], corners[1], corners[2], corners[3])
    }

    private fun lineIntersection(p1: Point, p2: Point, p3: Point, p4: Point): Point? {
        val d = (p1.x - p2.x) * (p3.y - p4.y) - (p1.y - p2.y) * (p3.x - p4.x)
        if (abs(d) < 1e-9) return null
        val t = ((p1.x - p3.x) * (p3.y - p4.y) - (p1.y - p3.y) * (p3.x - p4.x)) / d
        return Point(p1.x + t * (p2.x - p1.x), p1.y + t * (p2.y - p1.y))
    }

    /** Re-fits each side to the matching edge pixels within a few px of it, then intersects the sides. */
    private fun refineToEdges(q: CardQuad, map: EdgeMap): CardQuad? {
        val c = q.corners
        val lines = (0 until 4).map { i ->
            val a = c[i]
            val b = c[(i + 1) % 4]
            val len = dist(a, b)
            val nx = -(b.y - a.y) / len
            val ny = (b.x - a.x) / len
            val band = max(3, (len * 0.006).roundToInt())
            val near = mutableSetOf<Pair<Int, Int>>()
            val n = len.toInt()
            for (s in 0 until n) {
                val t = 0.1 + 0.8 * s / (n - 1)
                val x = a.x + (b.x - a.x) * t
                val y = a.y + (b.y - a.y) * t
                for (o in -band..band) {
                    val px = (x + nx * o).roundToInt()
                    val py = (y + ny * o).roundToInt()
                    if (map.isEdgeAcross(px, py, nx, ny)) near += px to py
                }
            }
            if (near.size < 20) return null
            fitLine(near.map { Point(it.first.toDouble(), it.second.toDouble()) })
        }
        val corners = (0 until 4).map { i -> intersectFitted(lines[(i + 3) % 4], lines[i]) ?: return null }
        return CardQuad(corners[0], corners[1], corners[2], corners[3])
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

    /**
     * True when the quad could be a 63 × 88 mm card seen through a phone camera. Its ratio in
     * the photo depends on the viewing angle, so the real ratio is recovered first: from the
     * quad's vanishing points and the camera's focal length (estimated from the quad itself,
     * or a typical phone value), the method of Zhang & He for rectangles under perspective.
     * A shape that mixes the card's outer edge with its printed inner frame fails this.
     */
    internal fun cardShaped(q: CardQuad, center: Point, longSide: Double): Boolean {
        val w = dist(q.tl, q.tr) / dist(q.bl, q.br)
        val h = dist(q.tl, q.bl) / dist(q.tr, q.br)
        if (w !in 0.7..1.43 || h !in 0.7..1.43) return false
        val error = aspectError(q, center, longSide) ?: return false
        return error <= ASPECT_TOLERANCE
    }

    /**
     * How far the real ratio behind [q] is from 63:88, for the phone focal length that fits
     * best. Phone cameras range from about 0.6 to 1.3 image widths (more zoom or a cropped,
     * stabilised video); estimating it from a single quad is too sensitive to small errors.
     */
    internal fun aspectError(q: CardQuad, center: Point, longSide: Double): Double? =
        FOCAL_RANGE.mapNotNull { f -> trueAspect(q, center, longSide, f * longSide) }
            .minOfOrNull { abs(it - CardGeometry.ASPECT) }

    /** Width/height of the real rectangle behind [q] for a camera with [focal] px, or null if the quad can't be one. */
    internal fun trueAspect(q: CardQuad, center: Point, longSide: Double, focal: Double = TYPICAL_FOCAL * longSide): Double? {
        fun h(p: Point) = doubleArrayOf(p.x - center.x, p.y - center.y, 1.0)
        fun cross(a: DoubleArray, b: DoubleArray) = doubleArrayOf(a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0])
        fun dot(a: DoubleArray, b: DoubleArray) = a[0] * b[0] + a[1] * b[1] + a[2] * b[2]
        val m1 = h(q.tl); val m2 = h(q.tr); val m3 = h(q.bl); val m4 = h(q.br)
        val c14 = cross(m1, m4)
        val d2 = dot(cross(m2, m4), m3)
        val d3 = dot(cross(m3, m4), m2)
        if (abs(d2) < 1e-9 || abs(d3) < 1e-9) return null
        val k2 = dot(c14, m3) / d2
        val k3 = dot(c14, m2) / d3
        if (k2 <= 0 || k3 <= 0) return null
        val n2 = DoubleArray(3) { k2 * m2[it] - m1[it] }
        val n3 = DoubleArray(3) { k3 * m3[it] - m1[it] }
        val f2 = focal * focal
        val num = n2[0] * n2[0] + n2[1] * n2[1] + f2 * n2[2] * n2[2]
        val den = n3[0] * n3[0] + n3[1] * n3[1] + f2 * n3[2] * n3[2]
        if (den <= 0) return null
        return sqrt(num / den)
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

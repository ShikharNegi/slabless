package app.slabless.grading

import kotlin.math.abs
import kotlin.math.hypot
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

/**
 * Finds the card in a photo of it lying on a contrasting surface:
 * edges → outer contours → the largest four-sided shape with a card-like aspect ratio.
 * Cards have rounded corners, so the corners are refined by fitting a straight line to each
 * side and intersecting neighbouring lines (the "virtual" sharp corner a ruler would use).
 */
object CardDetector {

    /** Fraction of the image a card must cover to be considered. */
    private const val MIN_AREA_FRACTION = 0.08

    fun detect(bgr: Mat): CardQuad? {
        val gray = Mat()
        val edges = Mat()
        val hierarchy = Mat()
        val contours = mutableListOf<MatOfPoint>()
        try {
            Imgproc.cvtColor(bgr, gray, Imgproc.COLOR_BGR2GRAY)
            Imgproc.GaussianBlur(gray, gray, Size(5.0, 5.0), 0.0)
            Imgproc.Canny(gray, edges, 30.0, 90.0)
            Imgproc.dilate(edges, edges, Imgproc.getStructuringElement(Imgproc.MORPH_RECT, Size(3.0, 3.0)), Point(-1.0, -1.0), 2)
            Imgproc.findContours(edges, contours, hierarchy, Imgproc.RETR_EXTERNAL, Imgproc.CHAIN_APPROX_NONE)

            val minArea = bgr.width() * bgr.height() * MIN_AREA_FRACTION
            return contours
                .asSequence()
                .map { it to Imgproc.contourArea(it) }
                .filter { (_, area) -> area >= minArea }
                .sortedByDescending { (_, area) -> area }
                .take(5)
                .mapNotNull { (contour, _) -> quadFrom(contour) }
                .firstOrNull()
        } finally {
            gray.release(); edges.release(); hierarchy.release(); contours.forEach { it.release() }
        }
    }

    private fun quadFrom(contour: MatOfPoint): CardQuad? {
        val curve = MatOfPoint2f(*contour.toArray())
        val approx = MatOfPoint2f()
        try {
            val perimeter = Imgproc.arcLength(curve, true)
            Imgproc.approxPolyDP(curve, approx, 0.02 * perimeter, true)
            val pts = approx.toArray()
            if (pts.size != 4 || !Imgproc.isContourConvex(MatOfPoint(*pts))) return null
            val ordered = order(pts.toList())
            val refined = refine(ordered, contour.toArray()) ?: ordered
            return refined.takeIf(::cardShaped)
        } finally {
            curve.release(); approx.release()
        }
    }

    /** Orders corners TL, TR, BR, BL; a landscape-looking card is turned to portrait. */
    internal fun order(pts: List<Point>): CardQuad {
        val bySum = pts.sortedBy { it.x + it.y }
        val byDiff = pts.sortedBy { it.y - it.x }
        var q = CardQuad(tl = bySum.first(), tr = byDiff.first(), br = bySum.last(), bl = byDiff.last())
        if (dist(q.tl, q.tr) > dist(q.tl, q.bl) * 1.15) {
            // Lying sideways: rotate the labelling so the long side is vertical.
            q = CardQuad(tl = q.bl, tr = q.tl, br = q.tr, bl = q.br)
        }
        return q
    }

    private fun cardShaped(q: CardQuad): Boolean {
        val width = (dist(q.tl, q.tr) + dist(q.bl, q.br)) / 2
        val height = (dist(q.tl, q.bl) + dist(q.tr, q.br)) / 2
        if (width < 1 || height < 1) return false
        val aspect = width / height
        // Perspective changes the apparent ratio, so allow a generous band around 63:88.
        return abs(aspect - CardGeometry.ASPECT) < 0.2
    }

    /** Fits a line to the contour points along each side (ignoring rounded corners) and intersects them. */
    private fun refine(q: CardQuad, contour: Array<Point>): CardQuad? {
        val c = q.corners
        val lines = (0 until 4).map { i ->
            val a = c[i]
            val b = c[(i + 1) % 4]
            val len = dist(a, b)
            val tolerance = maxOf(4.0, len * 0.02)
            val sidePoints = contour.filter { p ->
                val t = projection(a, b, p)
                t in 0.15..0.85 && distanceToLine(a, b, p) < tolerance
            }
            if (sidePoints.size < 10) return null
            fitLine(sidePoints)
        }
        val corners = (0 until 4).map { i -> intersect(lines[(i + 3) % 4], lines[i]) ?: return null }
        return CardQuad(corners[0], corners[1], corners[2], corners[3])
    }

    /** Line as point + unit direction. */
    private data class Line(val px: Double, val py: Double, val dx: Double, val dy: Double)

    private fun fitLine(points: List<Point>): Line {
        val mat = MatOfPoint2f(*points.toTypedArray())
        val out = Mat()
        try {
            Imgproc.fitLine(mat, out, Imgproc.DIST_L2, 0.0, 0.01, 0.01)
            val v = FloatArray(4)
            out.convertTo(out, CvType.CV_32F)
            out.get(0, 0, v)
            return Line(v[2].toDouble(), v[3].toDouble(), v[0].toDouble(), v[1].toDouble())
        } finally {
            mat.release(); out.release()
        }
    }

    private fun intersect(l1: Line, l2: Line): Point? {
        val det = l1.dx * l2.dy - l1.dy * l2.dx
        if (abs(det) < 1e-9) return null
        val t = ((l2.px - l1.px) * l2.dy - (l2.py - l1.py) * l2.dx) / det
        return Point(l1.px + t * l1.dx, l1.py + t * l1.dy)
    }

    private fun projection(a: Point, b: Point, p: Point): Double {
        val dx = b.x - a.x
        val dy = b.y - a.y
        val len2 = dx * dx + dy * dy
        return ((p.x - a.x) * dx + (p.y - a.y) * dy) / len2
    }

    private fun distanceToLine(a: Point, b: Point, p: Point): Double {
        val dx = b.x - a.x
        val dy = b.y - a.y
        return abs(dy * p.x - dx * p.y + b.x * a.y - b.y * a.x) / hypot(dx, dy)
    }

    internal fun dist(a: Point, b: Point) = hypot(a.x - b.x, a.y - b.y)

}

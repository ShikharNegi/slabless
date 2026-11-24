package app.slabless.grading

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.sqrt
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.MatOfPoint2f
import org.opencv.core.Point
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc

/**
 * Lines up one frame of a quarter close-up with the card: finds the card's corner, measures the
 * scale from the border widths already measured on the full-card video, and flattens the frame to
 * a standard view for [FlawMapper]: [PX_PER_MM] px per mm, the corner at ([CORNER_MM], [CORNER_MM]),
 * the card to the right and below (corners on other sides come out mirrored into this view).
 *
 * Why not feature matching against the full card: tried, unreliable (the close-up and the full
 * view look too different under the torch). The card's outline against the table is dependable:
 * - From the table side, scan lines walk toward the card until the colour stays different from
 *   that line's own start for a while (each line takes its own reference: lens shading darkens
 *   the picture toward its corners; averaging across the scan direction ignores wood grain).
 * - A robust line is fitted to each edge's hits away from the rounded corner; the corner is
 *   where the two lines cross.
 * - Scale: the border's width in pixels along each edge, divided by its width in mm. Glare or
 *   print near a border makes it look too narrow, so an axis more than 30% below the other uses
 *   the other's (a phone held at a slight angle changes the two by far less than that).
 *
 * Pixel constants are for 4K frames (3840 px long side) and scale with the frame.
 */
object CloseUpRegistration {
    const val PX_PER_MM = 30.0
    const val CORNER_MM = 2.0
    /** Flattened view: 2 mm of table, then 40 × 50 mm of card. */
    private const val VIEW_W_MM = 42.0
    private const val VIEW_H_MM = 52.0

    /** Where the card's corner is in a frame and which way its edges run into the card. */
    data class Located(val corner: Point, val alongTop: Point, val alongSide: Point)

    /**
     * [borderAcrossMm]: width of the border beside the vertical (left/right) edge;
     * [borderDownMm]: beside the horizontal (top/bottom) edge. Returns null when the card's corner
     * can't be found.
     */
    fun flatten(frame: Mat, corner: CardCorner, borderAcrossMm: Double, borderDownMm: Double): Mat? {
        val loc = locate(frame, corner) ?: return null
        val k = frame.longSide() / 3840.0
        val lab = Mat()
        Imgproc.cvtColor(frame, lab, Imgproc.COLOR_BGR2Lab)
        val pxX = borderPx(lab, loc.corner, loc.alongSide, loc.alongTop, k) / borderAcrossMm
        val pxY = borderPx(lab, loc.corner, loc.alongTop, loc.alongSide, k) / borderDownMm
        lab.release()
        if (pxX.isNaN() && pxY.isNaN()) return null
        val best = max(if (pxX.isNaN()) 0.0 else pxX, if (pxY.isNaN()) 0.0 else pxY)
        val sx = if (pxX.isNaN() || pxX < best * 0.7) best else pxX
        val sy = if (pxY.isNaN() || pxY < best * 0.7) best else pxY
        val u = loc.alongTop
        val w = loc.alongSide
        val s = PX_PER_MM
        val ox = loc.corner.x - (u.x * sx + w.x * sy) * CORNER_MM
        val oy = loc.corner.y - (u.y * sx + w.y * sy) * CORNER_MM
        val m = Mat(2, 3, CvType.CV_64F)
        m.put(0, 0, u.x * sx / s, w.x * sy / s, ox, u.y * sx / s, w.y * sy / s, oy)
        val out = Mat()
        Imgproc.warpAffine(frame, out, m, Size(VIEW_W_MM * s, VIEW_H_MM * s), Imgproc.INTER_LINEAR + Imgproc.WARP_INVERSE_MAP)
        m.release()
        return out
    }

    private fun Mat.longSide() = max(width(), height()).toDouble()

    fun locate(frame: Mat, corner: CardCorner): Located? {
        // work at half of 4K whatever the input, so the constants below hold
        val factor = 1920.0 / frame.longSide()
        val small = Mat()
        Imgproc.resize(frame, small, Size(frame.width() * factor, frame.height() * factor), 0.0, 0.0, Imgproc.INTER_AREA)
        val lab = Mat()
        Imgproc.GaussianBlur(small, lab, Size(7.0, 7.0), 0.0)
        small.release()
        Imgproc.cvtColor(lab, lab, Imgproc.COLOR_BGR2Lab)
        lab.convertTo(lab, CvType.CV_32FC3)
        val w = lab.width()
        val h = lab.height()
        val buf = FloatArray(w * h * 3).also { lab.get(0, 0, it) }
        lab.release()
        val top = corner == CardCorner.TOP_LEFT || corner == CardCorner.TOP_RIGHT
        val left = corner == CardCorner.TOP_LEFT || corner == CardCorner.BOTTOM_LEFT

        // the table's colour variation, from the frame's outer corner (always table)
        val patch = 120
        val x0 = if (left) 0 else w - patch
        val y0 = if (top) 0 else h - patch
        val tc = FloatArray(3)
        for (y in y0 until y0 + patch) for (x in x0 until x0 + patch) for (c in 0..2) tc[c] += buf[(y * w + x) * 3 + c]
        for (c in 0..2) tc[c] /= patch * patch
        var spread = 0.0
        for (y in y0 until y0 + patch) for (x in x0 until x0 + patch) spread += dist(buf, (y * w + x) * 3, tc)
        spread /= patch * patch
        val threshold = max(20.0, spread * 3.5)

        fun average(x: Int, y: Int, rowScan: Boolean, into: FloatArray) {
            into.fill(0f)
            var n = 0
            for (o in -12..12 step 3) {
                val xx = if (rowScan) x else x + o
                val yy = if (rowScan) y + o else y
                if (xx in 0 until w && yy in 0 until h) {
                    val i = (yy * w + xx) * 3
                    for (j in 0..2) into[j] += buf[i + j]
                    n++
                }
            }
            for (j in 0..2) into[j] /= n
        }

        val ref = FloatArray(3)
        val cur = FloatArray(3)
        fun scan(positions: List<Int>, rowScan: Boolean, fixed: Int): Int? {
            ref.fill(0f)
            for (k in 0 until 15) {
                val p = positions[k]
                if (rowScan) average(p, fixed, true, cur) else average(fixed, p, false, cur)
                for (j in 0..2) ref[j] += cur[j] / 15
            }
            var run = 0
            for (k in 15 until positions.size) {
                val p = positions[k]
                if (rowScan) average(p, fixed, true, cur) else average(fixed, p, false, cur)
                if (dist(cur, ref) > threshold) {
                    run++
                    if (run >= 30) return positions[k - 29]
                } else run = 0
            }
            return null
        }

        val rows = if (left) (0 until w).toList() else (w - 1 downTo 0).toList()
        val cols = if (top) (0 until h).toList() else (h - 1 downTo 0).toList()
        val sidePts = ArrayList<Point>()
        val topPts = ArrayList<Point>()
        for (y in 0 until h step 6) scan(rows, true, y)?.let { sidePts += Point(it.toDouble(), y.toDouble()) }
        for (x in 0 until w step 6) scan(cols, false, x)?.let { topPts += Point(x.toDouble(), it.toDouble()) }
        // only the half of each edge away from the corner: the rounded corner bends the hits
        val side = robustFit(sidePts.filter { if (top) it.y > h * 0.35 else it.y < h * 0.65 }) ?: return null
        val across = robustFit(topPts.filter { if (left) it.x > w * 0.35 else it.x < w * 0.65 }) ?: return null
        val det = side[0] * across[1] - side[1] * across[0]
        if (abs(det) < 0.5) return null // not two crossing edges
        val t = ((across[2] - side[2]) * across[1] - (across[3] - side[3]) * across[0]) / det
        val c = Point(side[2] + t * side[0], side[3] + t * side[1])
        var u = Point(across[0], across[1])
        if ((u.x > 0) != left) u = Point(-u.x, -u.y)
        var v = Point(side[0], side[1])
        if ((v.y > 0) != top) v = Point(-v.x, -v.y)
        return Located(Point(c.x / factor, c.y / factor), u, v)
    }

    /** Line through the most common edge position: fit, drop far points, refit. Returns (vx, vy, x0, y0). */
    private fun robustFit(pts: List<Point>): DoubleArray? {
        if (pts.size < 10) return null
        var keep = pts
        var line = DoubleArray(4)
        repeat(3) {
            val m = MatOfPoint2f(*keep.toTypedArray())
            val l = Mat()
            Imgproc.fitLine(m, l, Imgproc.DIST_HUBER, 0.0, 0.01, 0.01)
            line = DoubleArray(4) { i -> l.get(i, 0)[0] }
            m.release()
            l.release()
            val res = pts.map { p -> abs((p.x - line[2]) * line[1] - (p.y - line[3]) * line[0]) }
            val med = res.sorted()[res.size / 2]
            keep = pts.filterIndexed { i, _ -> res[i] <= max(3.0, med * 2) }
            if (keep.size < 10) return null
        }
        return line
    }

    /** Border width in px: from the edge (at [c]) inward along [dir], sampled at points along [along]. */
    private fun borderPx(lab: Mat, c: Point, along: Point, dir: Point, k: Double): Double {
        val widths = ArrayList<Double>()
        val px = DoubleArray(3)
        fun at(bx: Double, by: Double, d: Double): Boolean {
            val x = (bx + dir.x * d).toInt()
            val y = (by + dir.y * d).toInt()
            if (x !in 0 until lab.width() || y !in 0 until lab.height()) return false
            val v = lab.get(y, x)
            for (j in 0..2) px[j] = v[j]
            return true
        }
        for (i in 0 until 40) {
            // 300..1300 px (at 4K) along the edge, away from the rounded corner
            val s = (300.0 + i * 25) * k
            val bx = c.x + along.x * s
            val by = c.y + along.y * s
            val ref = DoubleArray(3)
            var n = 0
            for (d in (15 * k).toInt()..(35 * k).toInt()) {
                if (!at(bx, by, d.toDouble())) continue
                for (j in 0..2) ref[j] += px[j]
                n++
            }
            if (n == 0) continue
            for (j in 0..2) ref[j] /= n
            var run = 0
            for (d in (40 * k).toInt()..(400 * k).toInt()) {
                if (!at(bx, by, d.toDouble())) break
                val dd = sqrt((px[0] - ref[0]) * (px[0] - ref[0]) + (px[1] - ref[1]) * (px[1] - ref[1]) + (px[2] - ref[2]) * (px[2] - ref[2]))
                if (dd > 25) {
                    run++
                    if (run >= max(3, (6 * k).toInt())) {
                        widths += d - run + 1.0
                        break
                    }
                } else run = 0
            }
        }
        return if (widths.size < 5) Double.NaN else widths.sorted()[widths.size / 2]
    }

    private fun dist(buf: FloatArray, i: Int, c: FloatArray): Double {
        val a = buf[i] - c[0]
        val b = buf[i + 1] - c[1]
        val d = buf[i + 2] - c[2]
        return sqrt((a * a + b * b + d * d).toDouble())
    }

    private fun dist(a: FloatArray, b: FloatArray): Double {
        val x = a[0] - b[0]
        val y = a[1] - b[1]
        val z = a[2] - b[2]
        return sqrt((x * x + y * y + z * z).toDouble())
    }
}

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
 * - Scale: the border's width in pixels, divided by its width in mm (measured on the full-card
 *   video). The colour profile across the border is averaged along the edge, so holo sparkle
 *   averages out. Single readings still go wrong (glare, print inside the border), but the phone
 *   barely moves during a close-up, so one scale is used for all its frames: the median of every
 *   plausible reading of both edges over all frames ([scale]).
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

    /** A frame's corner and its border width readings, as px per mm at 4K (NaN when not found). */
    data class Measured(val located: Located, val pxPerMmAcross: Double, val pxPerMmDown: Double, val frameLongSide: Double = 3840.0)

    /**
     * Finds the corner and reads the scale from both borders. [borderAcrossMm]: width of the
     * border beside the vertical (left/right) edge; [borderDownMm]: beside the horizontal
     * (top/bottom) edge. Null when the corner can't be found.
     */
    fun measure(frame: Mat, corner: CardCorner, borderAcrossMm: Double, borderDownMm: Double): Measured? {
        val loc = locate(frame, corner) ?: return null
        // a card's corner is square; held near parallel, it still looks within a few degrees of it
        if (abs(loc.alongTop.x * loc.alongSide.x + loc.alongTop.y * loc.alongSide.y) > MAX_SKEW) return null
        val k = frame.longSide() / 3840.0
        val lab = Mat()
        Imgproc.cvtColor(frame, lab, Imgproc.COLOR_BGR2Lab)
        val across = borderPx(lab, loc.corner, loc.alongSide, loc.alongTop, k) / k / borderAcrossMm
        val down = borderPx(lab, loc.corner, loc.alongTop, loc.alongSide, k) / k / borderDownMm
        lab.release()
        return Measured(loc, across, down, frame.longSide())
    }

    /**
     * The phone barely moves during a close-up, so a frame whose corner or angle is far from the
     * close-up's median was lined up wrongly (a scratch or crease mistaken for the edge): it
     * becomes null.
     */
    fun agreeing(measured: List<Measured?>): List<Measured?> {
        val found = measured.filterNotNull()
        if (found.size < 3) return measured
        fun median(v: List<Double>) = v.sorted()[v.size / 2]
        val cx = median(found.map { it.located.corner.x / it.frameLongSide })
        val cy = median(found.map { it.located.corner.y / it.frameLongSide })
        val angle = median(found.map { angleOf(it.located.alongTop) })
        return measured.map { m ->
            if (m == null) return@map null
            val dx = m.located.corner.x / m.frameLongSide - cx
            val dy = m.located.corner.y / m.frameLongSide - cy
            val turn = abs(angleOf(m.located.alongTop) - angle).let { if (it > 180) 360 - it else it }
            if (sqrt(dx * dx + dy * dy) > MAX_DRIFT || turn > MAX_TURN_DEGREES) null else m
        }
    }

    private fun angleOf(p: Point) = Math.toDegrees(kotlin.math.atan2(p.y, p.x))

    /**
     * One scale (px per mm at 4K) for a whole close-up: the median of all readings in the range
     * 2× zoom from the usual distance can give. Null with too few readings.
     */
    fun scale(measured: List<Measured>): Double? {
        val readings = measured.flatMap { listOf(it.pxPerMmAcross, it.pxPerMmDown) }
            .filter { !it.isNaN() && it in MIN_SCALE..MAX_SCALE }
            .sorted()
        return if (readings.size < MIN_READINGS) null else readings[readings.size / 2]
    }

    /** Flattens [frame] to the standard view, given its corner and the close-up's [scale] (px per mm at 4K). */
    fun flatten(frame: Mat, located: Located, scale: Double): Mat {
        val px = scale * frame.longSide() / 3840.0
        val u = located.alongTop
        val w = located.alongSide
        val s = PX_PER_MM
        val ox = located.corner.x - (u.x + w.x) * px * CORNER_MM
        val oy = located.corner.y - (u.y + w.y) * px * CORNER_MM
        val m = Mat(2, 3, CvType.CV_64F)
        m.put(0, 0, u.x * px / s, w.x * px / s, ox, u.y * px / s, w.y * px / s, oy)
        val out = Mat()
        Imgproc.warpAffine(frame, out, m, Size(VIEW_W_MM * s, VIEW_H_MM * s), Imgproc.INTER_LINEAR + Imgproc.WARP_INVERSE_MAP)
        m.release()
        return out
    }

    /** Both passes for frames already in memory (tests, small inputs). */
    fun lineUp(frames: List<Mat>, corner: CardCorner, borderAcrossMm: Double, borderDownMm: Double): List<Mat> {
        val measured = agreeing(frames.map { measure(it, corner, borderAcrossMm, borderDownMm) })
        val scale = scale(measured.filterNotNull()) ?: return emptyList()
        return frames.indices.mapNotNull { i -> measured[i]?.let { flatten(frames[i], it.located, scale) } }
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
        val side = dominantLine(sidePts.filter { if (top) it.y > h * 0.35 else it.y < h * 0.65 }, vertical = true) ?: return null
        val across = dominantLine(topPts.filter { if (left) it.x > w * 0.35 else it.x < w * 0.65 }, vertical = false) ?: return null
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

    /**
     * The straight line most hits agree on, then refined on those hits. Wood grain running along
     * an edge trips some scans early, but those hits are scattered; the card's edge lines up.
     * Tries angles within [MAX_LINE_TILT] degrees of upright ([vertical]) or level, counting hits
     * within [LINE_BAND] px of each candidate. Returns (vx, vy, x0, y0), or null without a clear line.
     */
    private fun dominantLine(pts: List<Point>, vertical: Boolean): DoubleArray? {
        if (pts.size < 10) return null
        var bestCount = 0
        var bestAngle = 0.0
        var bestOffset = 0.0
        var a = -MAX_LINE_TILT
        while (a <= MAX_LINE_TILT) {
            val t = Math.toRadians(a)
            // normal of the candidate line: for an upright line, mostly x
            val nx = if (vertical) kotlin.math.cos(t) else -kotlin.math.sin(t)
            val ny = if (vertical) kotlin.math.sin(t) else kotlin.math.cos(t)
            val bins = HashMap<Int, Int>()
            for (p in pts) {
                val b = Math.floorDiv((p.x * nx + p.y * ny).toInt(), LINE_BAND)
                bins[b] = (bins[b] ?: 0) + 1
            }
            for ((b, c) in bins) {
                val count = c + (bins[b - 1] ?: 0) / 2 + (bins[b + 1] ?: 0) / 2
                if (count > bestCount) {
                    bestCount = count
                    bestAngle = t
                    bestOffset = (b + 0.5) * LINE_BAND
                }
            }
            a += 0.5
        }
        if (bestCount < max(10, pts.size / 5)) return null
        val nx = if (vertical) kotlin.math.cos(bestAngle) else -kotlin.math.sin(bestAngle)
        val ny = if (vertical) kotlin.math.sin(bestAngle) else kotlin.math.cos(bestAngle)
        val inliers = pts.filter { abs(it.x * nx + it.y * ny - bestOffset) <= 2.0 * LINE_BAND }
        return robustFit(inliers)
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

    /**
     * Border width in px: from the edge (at [c]) inward along [dir]. The colour profile across the
     * border is averaged over many lines along the edge ([along]), so holo sparkle and glare
     * average out while the straight border/art boundary stays sharp; the border ends at the first
     * strong step in that averaged profile.
     */
    private fun borderPx(lab: Mat, c: Point, along: Point, dir: Point, k: Double): Double {
        val maxD = (400 * k).toInt()
        val sum = Array(maxD + 1) { DoubleArray(3) }
        val count = IntArray(maxD + 1)
        val px = ByteArray(3)
        for (i in 0 until SAMPLES) {
            // 300..1300 px (at 4K) along the edge, away from the rounded corner
            val s = (300.0 + i * 1000.0 / SAMPLES) * k
            val bx = c.x + along.x * s
            val by = c.y + along.y * s
            for (d in 0..maxD) {
                val x = (bx + dir.x * d).toInt()
                val y = (by + dir.y * d).toInt()
                if (x !in 0 until lab.width() || y !in 0 until lab.height()) break
                lab.get(y, x, px)
                for (j in 0..2) sum[d][j] += px[j].toInt() and 0xff
                count[d]++
            }
        }
        val valid = (0..maxD).takeWhile { count[it] >= SAMPLES / 4 }.size
        if (valid < (60 * k).toInt()) return Double.NaN
        val profile = Array(valid) { d -> DoubleArray(3) { j -> sum[d][j] / count[d] } }
        val w = max(3, (6 * k).toInt())
        fun mean(from: Int, to: Int) = DoubleArray(3) { j -> (from until to).sumOf { profile[it][j] } / (to - from) }
        val first = (40 * k).toInt()
        val step = DoubleArray(valid)
        for (d in first until valid - w) {
            val a = mean(d - w, d)
            val b = mean(d, d + w)
            step[d] = sqrt((0..2).sumOf { (a[it] - b[it]) * (a[it] - b[it]) })
        }
        val strongest = step.maxOrNull() ?: return Double.NaN
        if (strongest < MIN_STEP) return Double.NaN
        for (d in first + 1 until valid - w - 1) {
            if (step[d] >= strongest * 0.5 && step[d] >= MIN_STEP && step[d] >= step[d - 1] && step[d] >= step[d + 1]) return d.toDouble()
        }
        return Double.NaN
    }

    private const val SAMPLES = 60
    /** Plausible close-up scales at 4K: a quarter of the card fills between ~60 and ~20 mm of the frame's width. */
    private const val MIN_SCALE = 35.0
    private const val MAX_SCALE = 110.0
    private const val MIN_READINGS = 4
    /** |cos| of the angle between the two edges: 0.05 ≈ 3° from square. */
    private const val MAX_SKEW = 0.05
    private const val MAX_LINE_TILT = 25.0
    /** Width of the position bins (px at half 4K) when looking for the line most hits agree on. */
    private const val LINE_BAND = 4
    /** How far a frame's corner may be from the close-up's median, as a share of the frame's long side. */
    private const val MAX_DRIFT = 0.04
    private const val MAX_TURN_DEGREES = 2.0
    /** Smallest averaged colour step (Lab, 8-bit scale) that counts as the border's end. */
    private const val MIN_STEP = 12.0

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

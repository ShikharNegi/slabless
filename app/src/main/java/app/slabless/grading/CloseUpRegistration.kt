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
 * Feature matching alone (ORB against the full card) was tried first and was unreliable; SIFT
 * against the saved full-card picture, scored by how well the whole close-up then matches
 * ([CloseUpMatcher]), says where the card is (~0.1–0.2 mm) and is used as a hint: of the edge pairs
 * below, the one nearest the print's corner is the card's (a blanket stripe or table edge outside
 * the card passed every other test), and with none near it the print's placement is used. Without
 * a hint (no picture, or the print didn't match), the card's outline against the table decides:
 * - From the table side, scan lines walk toward the card and note each place the colour changes
 *   for good (each line takes its own reference: lens shading darkens the picture toward its
 *   corners; averaging across the scan direction ignores wood grain): the table's own edge when
 *   the card lies near it, the card's edge, the border's inner end.
 * - The lines most of those hits agree on are candidates for each edge; the corner is where the
 *   outermost pair that fits a card crosses: square (within 5°), where the guide puts it, a clear
 *   change across each edge, and the same table outside both (beyond the table's own edge is the
 *   floor, which ruled out the table's edge being taken for the card's). Known gap: a table edge
 *   running parallel to the card with a floor beyond it close to the table's colour can still be
 *   taken for the card's edge (checking for card just inside the corner failed on yellow cards on
 *   wood and on silver foil, which reflects the table).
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

    /**
     * Where the card's corner is in a frame and which way its edges run into the card. [fromPrint]:
     * placed by the print match alone ([CloseUpMatcher]), no edge found near it.
     */
    data class Located(
        val corner: Point,
        val alongTop: Point,
        val alongSide: Point,
        val fromPrint: Boolean = false,
        /** With a print hint: how far the edge-found corner was from the print's (mm); NaN otherwise. */
        val hintGapMm: Double = Double.NaN,
    ) {
        /** Placed by the card's print: edges found next to the print's corner, or the print's own placement. */
        val byPrint: Boolean get() = fromPrint || !hintGapMm.isNaN()
    }

    /**
     * A frame's corner and its border width readings, as px per mm at 4K (NaN when not found), plus the scale
     * the print match gave ([printPxPerMm], NaN without one).
     */
    data class Measured(
        val located: Located,
        val pxPerMmAcross: Double,
        val pxPerMmDown: Double,
        val frameLongSide: Double = 3840.0,
        val printPxPerMm: Double = Double.NaN,
    )

    /**
     * Finds the corner and reads the scale from both borders. [borderAcrossMm]: width of the
     * border beside the vertical (left/right) edge; [borderDownMm]: beside the horizontal
     * (top/bottom) edge. Null when the corner can't be found.
     */
    fun measure(
        frame: Mat, corner: CardCorner, borderAcrossMm: Double, borderDownMm: Double,
        /** Where the print match puts the corner, and its scale (frame px per mm); see [locate]. */
        hint: Pair<Located, Double>? = null,
    ): Measured? {
        val loc = locate(frame, corner, hint) ?: return null
        // a card's corner is square; held near parallel, it still looks within a few degrees of it
        if (abs(loc.alongTop.x * loc.alongSide.x + loc.alongTop.y * loc.alongSide.y) > MAX_SKEW) return null
        val k = frame.longSide() / 3840.0
        val lab = Mat()
        Imgproc.cvtColor(frame, lab, Imgproc.COLOR_BGR2Lab)
        val across = borderPx(lab, loc.corner, loc.alongSide, loc.alongTop, k) / k / borderAcrossMm
        val down = borderPx(lab, loc.corner, loc.alongTop, loc.alongSide, k) / k / borderDownMm
        lab.release()
        return Measured(loc, across, down, frame.longSide(), hint?.second?.div(k) ?: Double.NaN)
    }

    /**
     * Which frames are lined up right. Frames placed by the card's print ([Located.byPrint]) are checked
     * already (edges next to where the print puts the corner), wherever the corner sits in the frame: the
     * close-up tilt guide has the phone rock a few degrees each way, and at 2× zoom that moves the corner
     * across up to a fifth of the frame (video1: all 4 corners of a side dropped when only frames close
     * together counted). With at least 3 such frames, the others (no print match: edges alone) are left out.
     *
     * Without the print (no saved picture, or it didn't match), frames whose corner and angle agree are the
     * ones lined up right: the largest group within [MAX_DRIFT] and [MAX_TURN_DEGREES] of one frame is kept,
     * the rest become null (a scratch or crease taken for the edge, or the phone still moving at the start or
     * end). A group, not the distance from the median: extra frames from those moments pulled the median off
     * and good frames were dropped.
     */
    fun agreeing(measured: List<Measured?>): List<Measured?> {
        val found = measured.filterNotNull()
        if (found.count { it.located.byPrint } >= 3) return measured.map { m -> m?.takeIf { it.located.byPrint } }
        if (found.size < 3) return measured
        fun close(a: Measured, b: Measured): Boolean {
            val dx = a.located.corner.x / a.frameLongSide - b.located.corner.x / b.frameLongSide
            val dy = a.located.corner.y / a.frameLongSide - b.located.corner.y / b.frameLongSide
            val turn = abs(angleOf(a.located.alongTop) - angleOf(b.located.alongTop)).let { if (it > 180) 360 - it else it }
            return sqrt(dx * dx + dy * dy) <= MAX_DRIFT && turn <= MAX_TURN_DEGREES
        }
        val centre = found.maxBy { f -> found.count { close(f, it) } }
        return measured.map { m -> m?.takeIf { close(centre, it) } }
    }

    private fun angleOf(p: Point) = Math.toDegrees(kotlin.math.atan2(p.y, p.x))

    /**
     * One scale (px per mm at 4K) for a whole close-up: the median of all border readings in the range
     * 2× zoom from the usual distance can give. With too few of those (a silver border read in few frames),
     * the median of the print match's scales (it agrees with the borders within ~5%). Null with neither.
     */
    fun scale(measured: List<Measured>): Double? {
        fun median(values: List<Double>) = values.filter { !it.isNaN() && it in MIN_SCALE..MAX_SCALE }.sorted()
            .takeIf { it.size >= MIN_READINGS }?.let { it[it.size / 2] }
        return median(measured.flatMap { listOf(it.pxPerMmAcross, it.pxPerMmDown) })
            ?: median(measured.map { it.printPxPerMm })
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

    /**
     * Finds the card's corner from its edges. With a [hint] from the print match (where the corner
     * is, frame px per mm), the edge pair nearest it is taken instead of the outermost one (a stripe
     * in a blanket or a table edge outside the card can pass every other test), and when no edge pair
     * lies near it, the hint itself is used: the print says where the card is, the edges say it more
     * precisely.
     */
    fun locate(frame: Mat, corner: CardCorner, hint: Pair<Located, Double>? = null): Located? {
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

        // The table's colour variation: the median over small patches along the frame's two outer
        // sides (always table, or what lies beyond it). One patch in the corner was thrown off when
        // the table's own edge ran through it, and then nothing counted as a change.
        val patch = 60
        fun patchSpread(px: Int, py: Int): Double {
            val mean = FloatArray(3)
            for (y in py until py + patch) for (x in px until px + patch) for (c in 0..2) mean[c] += buf[(y * w + x) * 3 + c]
            for (c in 0..2) mean[c] /= patch * patch
            var sum = 0.0
            for (y in py until py + patch) for (x in px until px + patch) sum += dist(buf, (y * w + x) * 3, mean)
            return sum / (patch * patch)
        }
        val spreads = ArrayList<Double>()
        for (k in 0..5) {
            spreads += patchSpread(if (left) 0 else w - patch, (h - patch) * k / 5)
            spreads += patchSpread((w - patch) * k / 5, if (top) 0 else h - patch)
        }
        val spread = spreads.sorted()[spreads.size / 2]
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

        // Each scan line walks in from the frame's outer side and records up to [MAX_CHANGES]
        // places where the colour changes for good: the table's own edge (when the card lies near
        // it), the card's edge, the border's inner end. Which of these is the card's edge is decided
        // below, from both edges together.
        val ref = FloatArray(3)
        val cur = FloatArray(3)
        fun scan(positions: List<Int>, rowScan: Boolean, fixed: Int): List<Int> {
            val hits = ArrayList<Int>(MAX_CHANGES)
            var k = 0
            while (hits.size < MAX_CHANGES && k + 15 < positions.size) {
                ref.fill(0f)
                for (r in k until k + 15) {
                    val p = positions[r]
                    if (rowScan) average(p, fixed, true, cur) else average(fixed, p, false, cur)
                    for (j in 0..2) ref[j] += cur[j] / 15
                }
                var run = 0
                var found = -1
                for (r in k + 15 until positions.size) {
                    val p = positions[r]
                    if (rowScan) average(p, fixed, true, cur) else average(fixed, p, false, cur)
                    if (dist(cur, ref) > threshold) {
                        run++
                        if (run >= 30) { found = r - 29; break }
                    } else run = 0
                }
                if (found < 0) break
                hits += positions[found]
                k = found + 6 // past the blurred step: the next reference is the new region's colour
            }
            return hits
        }

        val rows = if (left) (0 until w).toList() else (w - 1 downTo 0).toList()
        val cols = if (top) (0 until h).toList() else (h - 1 downTo 0).toList()
        val sidePts = ArrayList<Point>()
        val topPts = ArrayList<Point>()
        for (y in 0 until h step 6) scan(rows, true, y).forEach { sidePts += Point(it.toDouble(), y.toDouble()) }
        for (x in 0 until w step 6) scan(cols, false, x).forEach { topPts += Point(x.toDouble(), it.toDouble()) }
        // only the half of each edge away from the corner: the rounded corner bends the hits
        val sideFar = sidePts.filter { if (top) it.y > h * 0.35 else it.y < h * 0.65 }
        val topFar = topPts.filter { if (left) it.x > w * 0.35 else it.x < w * 0.65 }
        val sideLines = candidateLines(sideFar, vertical = true, w, h)
        val topLines = candidateLines(topFar, vertical = false, w, h)
        if (sideLines.isEmpty() || topLines.isEmpty()) return hint?.first

        // Mean colour in a strip just inside (toward the card) or just outside a line, along the
        // part of it away from the corner.
        val inX = if (left) 1 else -1
        val inY = if (top) 1 else -1
        fun strip(line: DoubleArray, vertical: Boolean, inside: Boolean): FloatArray? {
            val sum = FloatArray(3)
            var n = 0
            val sign = if (inside) 1 else -1
            if (vertical) {
                if (abs(line[1]) < 1e-6) return null
                val ys = if (top) (h * 0.4).toInt() until h - 10 else 10 until (h * 0.6).toInt()
                for (y in ys step 4) {
                    val xl = line[2] + (y - line[3]) * line[0] / line[1]
                    for (o in STRIP_FROM..STRIP_TO step 3) {
                        val x = (xl + sign * inX * o).toInt()
                        if (x in 0 until w) { val i = (y * w + x) * 3; for (j in 0..2) sum[j] += buf[i + j]; n++ }
                    }
                }
            } else {
                if (abs(line[0]) < 1e-6) return null
                val xs = if (left) (w * 0.4).toInt() until w - 10 else 10 until (w * 0.6).toInt()
                for (x in xs step 4) {
                    val yl = line[3] + (x - line[2]) * line[1] / line[0]
                    for (o in STRIP_FROM..STRIP_TO step 3) {
                        val y = (yl + sign * inY * o).toInt()
                        if (y in 0 until h) { val i = (y * w + x) * 3; for (j in 0..2) sum[j] += buf[i + j]; n++ }
                    }
                }
            }
            if (n < 20) return null
            for (j in 0..2) sum[j] /= n
            return sum
        }

        // The card's corner: two edges that cross square, with the same colour just inside both (the
        // border runs all around the card) and a clear change across each. The table's own edge
        // fails this (table inside it, card border inside the other edge). Of the pairs that pass,
        // the outermost: further in, the border's inner end can pass too.
        val outerX = if (left) 0.0 else w.toDouble()
        val outerY = if (top) 0.0 else h.toDouble()
        var best: Pair<DoubleArray, DoubleArray>? = null
        var bestCorner: Point? = null
        var bestDist = Double.MAX_VALUE
        val hintCorner = hint?.let { Point(it.first.corner.x * factor, it.first.corner.y * factor) }
        val hintPxPerMm = hint?.let { it.second * factor } ?: 1.0
        for (sd in sideLines) for (ac in topLines) {
            if (pairProblem(sd, ac, w, h, left, top, ::strip) != null) continue
            val c = crossing(sd, ac) ?: continue
            val d = if (hint != null && hintCorner != null) {
                // nearest the print's corner, running the same way as the print's edges
                val gap = kotlin.math.hypot(c.x - hintCorner.x, c.y - hintCorner.y) / hintPxPerMm
                val turn = max(turnDegrees(sd, hint.first.alongSide), turnDegrees(ac, hint.first.alongTop))
                if (gap > HINT_MM || turn > HINT_DEGREES) continue
                gap
            } else {
                abs(c.x - outerX) + abs(c.y - outerY)
            }
            if (d < bestDist) {
                bestDist = d
                best = sd to ac
                bestCorner = c
            }
        }
        val (side, across) = best ?: return hint?.first
        val c = bestCorner!!
        var u = Point(across[0], across[1])
        if ((u.x > 0) != left) u = Point(-u.x, -u.y)
        var v = Point(side[0], side[1])
        if ((v.y > 0) != top) v = Point(-v.x, -v.y)
        return Located(Point(c.x / factor, c.y / factor), u, v, hintGapMm = if (hint != null) bestDist else Double.NaN)
    }

    /** Angle (degrees, 0–90) between a line (vx, vy, …) and a direction, ignoring which way either points. */
    private fun turnDegrees(line: DoubleArray, dir: Point): Double {
        val n = kotlin.math.hypot(line[0], line[1]) * kotlin.math.hypot(dir.x, dir.y)
        if (n < 1e-9) return 90.0
        return Math.toDegrees(kotlin.math.acos((abs(line[0] * dir.x + line[1] * dir.y) / n).coerceAtMost(1.0)))
    }

    private fun crossing(sd: DoubleArray, ac: DoubleArray): Point? {
        val det = sd[0] * ac[1] - sd[1] * ac[0]
        if (abs(det) < 0.5) return null
        val tt = ((ac[2] - sd[2]) * ac[1] - (ac[3] - sd[3]) * ac[0]) / det
        return Point(sd[2] + tt * sd[0], sd[3] + tt * sd[1])
    }

    /**
     * Why a side line and a top/bottom line can't be the card's two edges at its corner, or null if
     * they can. [strip] gives the mean colour just inside or outside a line.
     */
    private fun pairProblem(
        sd: DoubleArray, ac: DoubleArray, w: Int, h: Int, left: Boolean, top: Boolean,
        strip: (DoubleArray, Boolean, Boolean) -> FloatArray?,
    ): String? {
        val skew = abs(sd[0] * ac[0] + sd[1] * ac[1])
        if (skew > MAX_SKEW) return "skew %.3f".format(skew)
        val c = crossing(sd, ac) ?: return "parallel"
        // The guide puts the corner about 15–30% in from the frame's side and 20–30% in from its top
        // or bottom: not in the other half, and not hugging the frame's edge (a line in the table near
        // the table's own edge).
        val fx = if (left) c.x / w else 1 - c.x / w
        val fy = if (top) c.y / h else 1 - c.y / h
        if (fx !in CORNER_MIN_IN..CORNER_MAX_IN || fy !in CORNER_MIN_IN..CORNER_MAX_IN) return "corner at %.2f,%.2f".format(fx, fy)
        val inSide = strip(sd, true, true) ?: return "no strip"
        val outSide = strip(sd, true, false) ?: return "no strip"
        val inTop = strip(ac, false, true) ?: return "no strip"
        val outTop = strip(ac, false, false) ?: return "no strip"
        // (The border just inside the two edges is often not one colour: glare across one edge, holo
        // foil, full-art borders. It isn't compared.)
        // the table lies around the card on both sides (beyond the table's own edge is the floor)
        val outSame = dist(outSide, outTop)
        if (outSame > SAME_OUTSIDE) return "outside differs %.0f".format(outSame)
        val cs = dist(inSide, outSide)
        val ct = dist(inTop, outTop)
        if (cs < CLEAR_CHANGE || ct < CLEAR_CHANGE) return "weak change %.0f/%.0f".format(cs, ct)
        return null
    }

    /**
     * The straight lines most hits agree on, best first (at most [MAX_CANDIDATES]), each refined
     * on its own hits. Wood grain running along an edge trips some scans, but those hits are
     * scattered; the card's edge, the table's edge and the border's inner end line up. Tries angles
     * within [MAX_LINE_TILT] degrees of upright ([vertical]) or level, counting hits within
     * [LINE_BAND] px of each candidate. Each line is (vx, vy, x0, y0).
     */
    private fun candidateLines(pts: List<Point>, vertical: Boolean, w: Int, h: Int): List<DoubleArray> {
        if (pts.size < 10) return emptyList()
        data class Cand(val count: Int, val angle: Double, val offset: Double)
        val all = ArrayList<Cand>()
        var a = -MAX_LINE_TILT
        while (a <= MAX_LINE_TILT) {
            val t = Math.toRadians(a)
            val nx = if (vertical) kotlin.math.cos(t) else -kotlin.math.sin(t)
            val ny = if (vertical) kotlin.math.sin(t) else kotlin.math.cos(t)
            val bins = HashMap<Int, Int>()
            for (p in pts) {
                val b = Math.floorDiv((p.x * nx + p.y * ny).toInt(), LINE_BAND)
                bins[b] = (bins[b] ?: 0) + 1
            }
            for ((b, c) in bins) {
                val count = c + (bins[b - 1] ?: 0) / 2 + (bins[b + 1] ?: 0) / 2
                if (count >= 10) all += Cand(count, t, (b + 0.5) * LINE_BAND)
            }
            a += 0.5
        }
        all.sortByDescending { it.count }
        val top = all.firstOrNull()?.count ?: return emptyList()
        // where a line crosses the middle of the frame, and its direction: two candidates that agree
        // on both are the same line found at neighbouring angles
        fun mid(l: DoubleArray) = if (vertical) l[2] + (h / 2.0 - l[3]) * l[0] / l[1] else l[3] + (w / 2.0 - l[2]) * l[1] / l[0]
        fun tilt(l: DoubleArray) = if (vertical) kotlin.math.atan2(l[0], l[1]) else kotlin.math.atan2(l[1], l[0])
        val picked = ArrayList<DoubleArray>()
        for (c in all) {
            if (c.count < max(10, top / 4)) break
            val nx = if (vertical) kotlin.math.cos(c.angle) else -kotlin.math.sin(c.angle)
            val ny = if (vertical) kotlin.math.sin(c.angle) else kotlin.math.cos(c.angle)
            val line = robustFit(pts.filter { abs(it.x * nx + it.y * ny - c.offset) <= 2.0 * LINE_BAND }) ?: continue
            if ((vertical && abs(line[1]) < 1e-6) || (!vertical && abs(line[0]) < 1e-6)) continue
            val dup = picked.any { p ->
                val dt = abs(tilt(p) - tilt(line)).let { minOf(it, Math.PI - it) }
                abs(mid(p) - mid(line)) < SAME_LINE_PX && dt < Math.toRadians(3.0)
            }
            if (dup) continue
            picked += line
            if (picked.size == MAX_CANDIDATES) break
        }
        return picked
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
    /**
     * Plausible close-up scales at 4K: between ~85 and ~20 mm of card across the frame's short side. Was 35: the
     * owner's video1 close-ups (S26, Nov 30) were filmed a little further away, at 29–38 by both borders and print,
     * and the front's whole scale was thrown out. Below the flattened view's 30 px/mm it is enlarged a little.
     */
    private const val MIN_SCALE = 25.0
    private const val MAX_SCALE = 110.0
    private const val MIN_READINGS = 4
    /**
     * |cos| of the angle between the two edges: 0.09 ≈ 5° from square. A tilted phone at 2× zoom
     * shows a square corner up to ~4° off; frames that disagree with the rest are dropped later.
     */
    private const val MAX_SKEW = 0.09
    private const val MAX_LINE_TILT = 25.0
    /** Colour changes recorded per scan line, and candidate lines kept per edge. */
    private const val MAX_CHANGES = 3
    private const val MAX_CANDIDATES = 5
    /** Where the corner may be: this share of the frame in from its sides (the guide aims for ~0.15–0.3). */
    private const val CORNER_MIN_IN = 0.05
    private const val CORNER_MAX_IN = 0.45
    /** Candidate lines closer than this (px at half 4K) across the middle of the frame are the same line. */
    private const val SAME_LINE_PX = 8.0
    /** Strips beside a line (px at half 4K) whose colours are compared. */
    private const val STRIP_FROM = 6
    private const val STRIP_TO = 15
    /** Lab (8-bit) distance: the card just inside each edge differs clearly from what is outside it... */
    private const val CLEAR_CHANGE = 15.0
    /** ...which is the same table on both sides (wood under the torch varies up to ~55; table edge to floor 68–154). */
    private const val SAME_OUTSIDE = 65.0
    /** Width of the position bins (px at half 4K) when looking for the line most hits agree on. */
    private const val LINE_BAND = 4
    /** An edge-found corner this close to the print's (and its edges within [HINT_DEGREES]) is the card's. */
    private const val HINT_MM = 1.5
    private const val HINT_DEGREES = 4.0
    /** Without the print: how far a frame's corner may be from the group's, as a share of the frame's long side. */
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

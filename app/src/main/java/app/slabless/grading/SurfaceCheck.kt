package app.slabless.grading

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import org.opencv.core.Core
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.MatOfPoint2f
import org.opencv.core.Point
import org.opencv.core.Rect
import org.opencv.core.Scalar
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc

/** A line that caught the torch's light at the same place in several frames: a possible scratch, dent or crease. */
data class SurfaceMark(
    /** Centre on the card, mm from its top-left corner. */
    val xMm: Double,
    val yMm: Double,
    val lengthMm: Double,
    /** Direction of the line in degrees, 0–180 (0 = across the card, 90 = down it). */
    val angleDeg: Double,
    /** How strongly it repeated, per 30 frames (see [SurfaceCheck]). */
    val score: Double,
    /** Frames it showed in, of [SurfaceResult.framesChecked]. */
    val frames: Int,
)

class SurfaceResult(
    /** Strongest first, at most [SurfaceCheck.Tuning.maxMarks]. */
    val marks: List<SurfaceMark>,
    val framesChecked: Int,
    /**
     * Card-sized grid of 1 mm cells (63 × 88, row by row): true where the surface wasn't checked
     * (border, strong printed lines and their surroundings, holo or other surfaces that sparkle in most frames).
     */
    val unchecked: BooleanArray,
    /**
     * Per mark, crops of the frames it showed best in (strongest first, BGR, centred on it, each
     * [SurfaceCheck.CROP_MM] mm square at [SurfaceCheck.CROP_PX] px). Caller releases them.
     */
    val crops: List<List<Mat>>,
) {
    fun release() = crops.forEach { list -> list.forEach { it.release() } }

    companion object {
        const val GRID_W = 63
        const val GRID_H = 88
    }
}

/**
 * Finds lines on the card's surface that catch the torch's light: scratches, dents and creases. A
 * shallow mark is invisible in most frames and shows only where the torch's bright spot passes right
 * next to it (its tilted walls reflect differently from the flat card), so the stacked pictures used
 * elsewhere average it away. The print, on the other hand, looks the same in every frame. So:
 *
 * 1. Each frame's fine detail (blurred copy subtracted) minus the typical frame's fine detail (per-pixel
 *    median over all frames): print cancels, whatever changes with the light stays.
 * 2. What the print itself can explain is taken out by a local least-squares fit (1 mm window): glare
 *    washes print out (its detail × a factor), fast movement blurs it (its detail minus a blurred copy),
 *    and frames are lined up only to about a pixel (its x/y slopes). A mark beside the print isn't
 *    made of the print's detail, so it stays.
 * 3. Each frame's remainder is divided by its noise (the larger of the typical frame's and its own
 *    surroundings': the glare's shoulder shows the paper's texture) and run through a 2 mm line filter at
 *    12 angles (the response along a line minus across it, so a speck answers at no particular angle).
 * 4. Per angle, every frame adds what its response beats [Tuning.tau] by: a real mark repeats at one place
 *    and angle; noise peaks at random places and angles.
 *
 * Not checked: the border and outer edge (the close-ups' job), strong printed edges and a little around them
 * ([Tuning.strongPrintGradient]), and surfaces that sparkle in most frames (holo foil). Within
 * [Tuning.nearPrintMm] of weaker printed edges, lines running along the edge are ignored (foil frame lines
 * and washed-out print change with the light like a mark does; alignment residue); lines crossing it count. On the test recordings the clear lines stand out; shallow dents often
 * score no higher than noise, which is why possible marks are confirmed by the user.
 *
 * Input: framed views (card + [CardGeometry.MARGIN_PX]) at 10 px/mm, already lined up with the first.
 */
object SurfaceCheck {
    data class Tuning(
        val insetMm: Double = 4.5,
        val nearPrintMm: Double = 0.8,
        val printGradient: Double = 60.0,
        val tau: Double = 1.0,
        val cap: Double = 3.0,
        /**
         * Score (per 30 frames) a mark must reach. On the test recordings: real scratches 4.7–14, clean
         * fronts' plain areas at most 2.1; card backs have a few design spots around 4–5.
         */
        val threshold: Double = 4.0,
        val minLengthMm: Double = 1.5,
        val minFrames: Int = 3,
        val maxMarks: Int = 4,
        /** Typical-frame noise this many times the card's usual: a surface that sparkles (holo), not checked. */
        val busyRatio: Double = 2.5,
        /**
         * Printed edges this strong (outlines, lettering) aren't checked at all, nor [strongNearMm] around them.
         * Around weaker ones (within [nearPrintMm] of [printGradient]) only lines running along the edge are
         * ignored: the back's mottled background is full of them, and they took ~75% of the back (Dec 2026).
         */
        val strongPrintGradient: Double = 200.0,
        val strongNearMm: Double = 0.3,
        /** Angle steps (15° each) either side of a printed edge's direction counted as "along" it. */
        val alongSteps: Int = 1,
        /**
         * Lines parallel to the card's edge in this first stretch of the checked area are ignored: the border's
         * inner edge (3–4 mm in on a card back) leaves a line beside it as the light moves (Dec 8, S24 backs).
         */
        val edgeParallelMm: Double = 1.5,
    )

    const val CROP_MM = 14.0
    const val CROP_PX = 140
    const val MAX_CROPS = 6
    /** Fewer frames than this: not enough to tell a mark from a moment's noise. */
    const val MIN_FRAMES = 8

    private const val PX = CardGeometry.PX_PER_MM
    private const val HP_SIGMA = 3.0
    private const val FIT_SIGMA = 10.0
    private const val NOISE_SIGMA = 10.0
    private const val BLUR_BASIS = 0.8
    private const val LAMBDA = 4.0
    private const val LINE_PX = 20
    private const val SATURATED = 245.0
    private const val STRIP = 40
    /** Residuals are kept as 16-bit numbers in 1/[STORE] grey levels. */
    private const val STORE = 8.0
    /** A mark's fainter ends: down to this share of the threshold. */
    private const val LOW_SHARE = 0.4
    /** Wide, smooth maps (local fits, noise levels) are worked out at 1/[SMOOTH] of the size. */
    private const val SMOOTH = 4.0
    private val ANGLES = DoubleArray(12) { it * 15.0 }

    /** For the debug note: the last call's score at its strongest checked spot (per 30 frames). */
    @Volatile var lastPeak = 0.0

    /** For the debug note: milliseconds per step of the last call. */
    @Volatile var lastTimes = ""

    /** Tuning aid (tests only): receives the score map (checked area only) before it is released. */
    @Volatile internal var onScore: ((Mat) -> Unit)? = null

    /** Tuning aid (tests only): receives each mask by name (card-sized, 8-bit) before it is released. */
    @Volatile internal var onMasks: ((Map<String, Mat>) -> Unit)? = null

    /** Tuning aid (tests only): receives the inputs of each call (frame count, frame source, picture). */
    @Volatile internal var onInput: ((Int, (Int) -> Mat, Mat) -> Unit)? = null

    fun check(frames: List<Mat>, picture: Mat, tuning: Tuning = Tuning()): SurfaceResult? =
        check(frames.size, { frames[it].clone() }, picture, tuning)

    /**
     * [frame] (index 0 until [count], index 0 being the reference) hands over one lined-up framed view at a
     * time, as a new Mat the check releases; it is called from several threads at once and again for the
     * crops of any marks found. [picture] is the glare-free picture (for where the print is).
     */
    fun check(count: Int, frame: (Int) -> Mat, picture: Mat, tuning: Tuning = Tuning(), workers: Int = Parallel.threads): SurfaceResult? {
        if (count < MIN_FRAMES) return null
        onInput?.invoke(count, frame, picture)
        val m = CardGeometry.MARGIN_PX
        val w = CardGeometry.WIDTH_PX
        val h = CardGeometry.HEIGHT_PX
        val area = Rect(m, m, w, h)
        val n = count
        val owned = ArrayList<Mat>()
        fun keep(x: Mat) = x.also { synchronized(owned) { owned += it } }
        val times = StringBuilder()
        var t0 = System.currentTimeMillis()
        fun lap(name: String) { val t = System.currentTimeMillis(); times.append("$name ${t - t0} "); t0 = t }
        // Per frame, its fine detail (later what's left of it), kept as 16-bit numbers (×[STORE]) to halve the memory.
        val details = arrayOfNulls<Mat>(n)
        val sats = arrayOfNulls<Mat>(n)
        try {
            // 1. fine detail per frame, and the typical frame's
            Parallel.forEach(n, workers) { i ->
                val f = frame(i)
                try {
                    val card = f.submat(area)
                    val d = detail(gray(card))
                    val stored = Mat()
                    d.convertTo(stored, CvType.CV_16S, STORE)
                    d.release()
                    details[i] = stored
                    sats[i] = saturated(card)
                } finally {
                    f.release()
                }
            }
            val medDetail = keep(Mat(h, w, CvType.CV_32F))
            perPixelMedian(details.map { it!! }, medDetail, 1 / STORE, workers)
            lap("detail")

            // printed edges, from the glare-free picture (glare washes print out in single frames)
            val printed = keep(printedEdges(picture.submat(area), tuning.printGradient))
            // residuals are kept a little beyond the scored area, so the cut-off itself isn't a line
            val face = keep(inner(w, h, tuning.insetMm - 1.5))
            val scored = keep(inner(w, h, tuning.insetMm))

            // 2. what the print explains, per frame
            val basis = listOf(
                medDetail,
                keep(Mat()).also { Imgproc.GaussianBlur(medDetail, it, Size(0.0, 0.0), BLUR_BASIS); Core.subtract(it, medDetail, it) },
                keep(Mat()).also { Imgproc.Sobel(medDetail, it, CvType.CV_32F, 1, 0, 3, 1.0 / 8, 0.0) },
                keep(Mat()).also { Imgproc.Sobel(medDetail, it, CvType.CV_32F, 0, 1, 3, 1.0 / 8, 0.0) },
            )
            val faceF = keep(Mat()).also { face.convertTo(it, CvType.CV_32F, 1.0 / 255) }
            val strong = keep(printedEdges(picture.submat(area), tuning.strongPrintGradient))
            val printedOrOut = keep(Mat()).also { Core.bitwise_not(face, it); Core.bitwise_or(it, strong, it) }
            Parallel.forEach(n, workers) { i ->
                val r = toFloat(details[i]!!)
                Core.subtract(r, medDetail, r)
                val sat = sats[i]!!
                val ok = Mat()
                Core.bitwise_not(sat, ok)
                ok.convertTo(ok, CvType.CV_32F, 1.0 / 255)
                Core.multiply(ok, faceF, ok)
                explainAway(r, basis, ok)
                ok.release()
                r.setTo(Scalar(0.0), printedOrOut)
                r.setTo(Scalar(0.0), sat)
                r.convertTo(details[i], CvType.CV_16S, STORE)
                r.release()
                sat.release()
                sats[i] = null
            }
            lap("fit")

            // 3. noise: the typical frame's local level (a smooth map, worked out at a quarter of the size),
            // floored at the card's usual level
            val noise = keep(Mat(h, w, CvType.CV_32F))
            run {
                val energy = arrayOfNulls<Mat>(n)
                Parallel.forEach(n, workers) { i ->
                    val r = toFloat(details[i]!!)
                    Core.multiply(r, r, r)
                    val s = shrink(r)
                    r.release()
                    Imgproc.GaussianBlur(s, s, Size(0.0, 0.0), NOISE_SIGMA / SMOOTH)
                    energy[i] = s
                }
                val small = Mat(energy[0]!!.size(), CvType.CV_32F)
                perPixelMedian(energy.map { it!! }, small, 1.0, 1)
                energy.forEach { it?.release() }
                Core.sqrt(small, small)
                Imgproc.resize(small, noise, Size(w.toDouble(), h.toDouble()), 0.0, 0.0, Imgproc.INTER_LINEAR)
                small.release()
            }
            // the card's usual noise level is taken away from all print, as before
            val quiet = keep(Mat()).also { val near = dilate(printed, tuning.nearPrintMm); Core.bitwise_not(near, it); near.release(); Core.bitwise_and(it, scored, it) }
            val plain = keep(Mat()).also { val near = dilate(strong, tuning.strongNearMm); Core.bitwise_not(near, it); near.release(); Core.bitwise_and(it, scored, it) }
            // near weaker print, per angle: where a line would run along it (left out of that angle's sum)
            val along = alongPrint(picture.submat(area), printed, tuning).onEach { keep(it) }
            // near the checked area's outer edge: lines parallel to the card's edge
            if (tuning.edgeParallelMm > 0) {
                val a0 = (tuning.insetMm * PX).roundToInt(); val a1 = ((tuning.insetMm + tuning.edgeParallelMm) * PX).roundToInt()
                for (a in ANGLES.indices) {
                    val deg = ANGLES[a]
                    if (minOf(deg, 180 - deg) <= 15.0) { // across the card: top and bottom stretches
                        Imgproc.rectangle(along[a], Point(0.0, (a0 - 3).toDouble()), Point((w - 1).toDouble(), a1.toDouble()), Scalar(255.0), -1)
                        Imgproc.rectangle(along[a], Point(0.0, (h - 1 - a1).toDouble()), Point((w - 1).toDouble(), (h - 1 - a0 + 3).toDouble()), Scalar(255.0), -1)
                    }
                    if (abs(deg - 90.0) <= 15.0) {
                        Imgproc.rectangle(along[a], Point((a0 - 3).toDouble(), 0.0), Point(a1.toDouble(), (h - 1).toDouble()), Scalar(255.0), -1)
                        Imgproc.rectangle(along[a], Point((w - 1 - a1).toDouble(), 0.0), Point((w - 1 - a0 + 3).toDouble(), (h - 1).toDouble()), Scalar(255.0), -1)
                    }
                }
            }
            val floor = median(noise, quiet).coerceAtLeast(0.5)
            val busy = keep(Mat()).also { val nb = smooth(noise, 2 * PX); Imgproc.threshold(nb, it, tuning.busyRatio * floor, 255.0, Imgproc.THRESH_BINARY); nb.release(); it.convertTo(it, CvType.CV_8U) }
            Core.max(noise, Scalar(floor), noise)
            Core.add(noise, Scalar(0.3), noise)

            // Only away from strong print and outside busy parts; slivers narrower than 1.5 mm can't hold a mark either.
            val checkable = keep(Mat()).also {
                Core.bitwise_not(busy, it)
                Core.bitwise_and(it, plain, it)
                Imgproc.morphologyEx(it, it, Imgproc.MORPH_OPEN, Imgproc.getStructuringElement(Imgproc.MORPH_RECT, Size(15.0, 15.0)))
            }
            onMasks?.invoke(mapOf("printed" to printed, "scored" to scored, "plain" to plain, "busy" to busy, "checkable" to checkable))
            val score = keep(Mat.zeros(h, w, CvType.CV_32F))
            val angleOf = keep(Mat.zeros(h, w, CvType.CV_8U))
            val roi = paddedBounds(checkable, LINE_PX + 4)
            lap("noise")
            if (roi != null) {
                // 4. line responses, summed per angle over frames
                val kernels = ANGLES.map { keep(lineKernel(it)) }
                val acc = ANGLES.map { keep(Mat.zeros(roi.height, roi.width, CvType.CV_32F)) }
                val noiseRoi = noise.submat(roi)
                val alongRoi = along.map { it.submat(roi) }
                class Work { val z = Mat(); val responses = ANGLES.map { Mat() }; val tmp = Mat(); val r = Mat() }
                Parallel.forEach(n, workers, resource = { Work() }, release = { wk -> (wk.responses + listOf(wk.z, wk.tmp, wk.r)).forEach { it.release() } }) { wk, i ->
                    details[i]!!.submat(roi).convertTo(wk.r, CvType.CV_32F, 1 / STORE)
                    normalised(wk.r, noiseRoi, wk.z)
                    for (a in ANGLES.indices) {
                        Imgproc.filter2D(wk.z, wk.responses[a], CvType.CV_32F, kernels[a])
                        Core.absdiff(wk.responses[a], Scalar(0.0), wk.responses[a])
                    }
                    for (a in ANGLES.indices) {
                        Core.subtract(wk.responses[a], wk.responses[(a + ANGLES.size / 2) % ANGLES.size], wk.tmp)
                        Core.subtract(wk.tmp, Scalar(tuning.tau), wk.tmp)
                        Imgproc.threshold(wk.tmp, wk.tmp, 0.0, 0.0, Imgproc.THRESH_TOZERO)
                        Core.min(wk.tmp, Scalar(tuning.cap), wk.tmp)
                        wk.tmp.setTo(Scalar(0.0), alongRoi[a]) // along a printed edge: wash-out and line-up residue
                        synchronized(acc[a]) { Core.add(acc[a], wk.tmp, acc[a]) }
                    }
                }
                lap("lines")

                // a curved mark spreads over neighbouring angles
                val best = score.submat(roi)
                val bestAngle = angleOf.submat(roi)
                val sm = Mat()
                val better = Mat()
                for (a in ANGLES.indices) {
                    Core.addWeighted(acc[(a + 1) % ANGLES.size], 0.5, acc[(a + ANGLES.size - 1) % ANGLES.size], 0.5, 0.0, sm)
                    Core.add(sm, acc[a], sm)
                    Core.compare(sm, best, better, Core.CMP_GT)
                    sm.copyTo(best, better)
                    bestAngle.setTo(Scalar(a.toDouble()), better)
                }
                sm.release(); better.release()
                Core.multiply(score, Scalar(30.0 / n), score)
            }
            score.setTo(Scalar(0.0), keep(Mat()).also { Core.bitwise_not(checkable, it) })
            lastPeak = Core.minMaxLoc(score).maxVal
            onScore?.invoke(score)

            val marks = findMarks(score, angleOf, details.map { it!! }, noise, tuning)
            val crops = marks.map { (mark, best) -> cropsOf(frame, mark, best) }
            lap("marks")
            lastTimes = times.toString()
            return SurfaceResult(marks.map { it.first }, n, uncheckedGrid(checkable), crops)
        } finally {
            owned.forEach { it.release() }
            details.forEach { it?.release() }
            sats.forEach { it?.release() }
        }
    }

    private fun toFloat(stored: Mat): Mat = Mat().also { stored.convertTo(it, CvType.CV_32F, 1 / STORE) }

    private fun gray(m: Mat): Mat {
        val g = Mat()
        Imgproc.cvtColor(m, g, Imgproc.COLOR_BGR2GRAY)
        g.convertTo(g, CvType.CV_32F)
        return g
    }

    /** The image minus a blurred copy (in place on a new Mat; [g] is consumed). */
    private fun detail(g: Mat): Mat {
        val b = Mat()
        Imgproc.GaussianBlur(g, b, Size(0.0, 0.0), HP_SIGMA)
        Core.subtract(g, b, g)
        b.release()
        return g
    }

    private fun saturated(m: Mat): Mat {
        val g = Mat()
        Imgproc.cvtColor(m, g, Imgproc.COLOR_BGR2GRAY)
        Imgproc.threshold(g, g, SATURATED, 255.0, Imgproc.THRESH_BINARY)
        Imgproc.dilate(g, g, Imgproc.getStructuringElement(Imgproc.MORPH_RECT, Size(7.0, 7.0)))
        return g
    }

    private fun printedEdges(m: Mat, threshold: Double): Mat {
        val g = gray(m)
        Imgproc.GaussianBlur(g, g, Size(0.0, 0.0), 0.7)
        val gx = Mat()
        val gy = Mat()
        Imgproc.Sobel(g, gx, CvType.CV_32F, 1, 0)
        Imgproc.Sobel(g, gy, CvType.CV_32F, 0, 1)
        Core.magnitude(gx, gy, g)
        val out = Mat()
        Imgproc.threshold(g, out, threshold, 255.0, Imgproc.THRESH_BINARY)
        out.convertTo(out, CvType.CV_8U)
        Imgproc.dilate(out, out, Imgproc.getStructuringElement(Imgproc.MORPH_RECT, Size(3.0, 3.0)))
        listOf(g, gx, gy).forEach { it.release() }
        return out
    }

    /**
     * Per line angle, where a line at that angle would run along a printed edge (within [Tuning.nearPrintMm]
     * of [printed]; the edge's direction from the picture's structure tensor, ±[Tuning.alongSteps] angle steps).
     * A scratch crossing the print still counts; one running exactly along a printed edge is missed.
     */
    private fun alongPrint(m: Mat, printed: Mat, tuning: Tuning): List<Mat> {
        val g = gray(m)
        Imgproc.GaussianBlur(g, g, Size(0.0, 0.0), 0.7)
        val gx = Mat(); val gy = Mat()
        Imgproc.Sobel(g, gx, CvType.CV_32F, 1, 0)
        Imgproc.Sobel(g, gy, CvType.CV_32F, 0, 1)
        val xx = Mat(); val yy = Mat(); val xy = Mat()
        Core.multiply(gx, gx, xx); Core.multiply(gy, gy, yy); Core.multiply(gx, gy, xy)
        for (t in listOf(xx, yy, xy)) Imgproc.GaussianBlur(t, t, Size(0.0, 0.0), 2.0)
        Core.subtract(xx, yy, xx)
        Core.multiply(xy, Scalar(2.0), xy)
        val phase = Mat()
        Core.phase(xx, xy, phase, true)
        val near = dilate(printed, tuning.nearPrintMm)
        val w = m.cols(); val h = m.rows()
        val ph = FloatArray(w * h).also { phase.get(0, 0, it) }
        val nr = ByteArray(w * h).also { near.get(0, 0, it) }
        listOf(g, gx, gy, xx, yy, xy, phase, near).forEach { it.release() }
        val n = ANGLES.size
        val out = List(n) { ByteArray(w * h) }
        for (i in ph.indices) {
            if (nr[i].toInt() == 0) continue
            val edge = ((ph[i] / 2 + 90) % 180)
            val idx = ((edge / 15).roundToInt()) % n
            for (d in -tuning.alongSteps..tuning.alongSteps) out[(idx + d + n) % n][i] = -1
        }
        return out.map { b -> Mat(h, w, CvType.CV_8U).apply { put(0, 0, b) } }
    }

    private fun dilate(mask: Mat, mm: Double): Mat {
        val k = (2 * (mm * PX).roundToInt() + 1).toDouble()
        val out = Mat()
        Imgproc.dilate(mask, out, Imgproc.getStructuringElement(Imgproc.MORPH_RECT, Size(k, k)))
        return out
    }

    /**
     * Takes out of [r] what the print can explain locally: least squares of [r] on [basis] over a
     * Gaussian window, per pixel, weighted by [ok] (glare and the outside left out), slightly damped.
     */
    private fun explainAway(r: Mat, basis: List<Mat>, ok: Mat) {
        val nb = basis.size
        val h = r.rows()
        val w = r.cols()
        // The window is wide (1 mm), so its sums change slowly: work them out on a quarter-size copy,
        // solve there and bring the fitted factors back up to full size.
        fun windowed(a: Mat, b: Mat): Mat {
            val p = Mat()
            Core.multiply(a, b, p)
            val s = shrink(p)
            p.release()
            Imgproc.GaussianBlur(s, s, Size(0.0, 0.0), FIT_SIGMA / SMOOTH)
            return s
        }
        val weighted = basis.map { b -> Mat().also { Core.multiply(b, ok, it) } }
        val c = weighted.map { wb -> windowed(r, wb) }
        val pairs = ArrayList<IntArray>()
        for (j in 0 until nb) for (k in j until nb) pairs += intArrayOf(j, k)
        val a = pairs.map { jk -> windowed(weighted[jk[0]], basis[jk[1]]) }
        weighted.forEach { it.release() }
        val sw = c[0].cols()
        val sh = c[0].rows()
        val len = sw * sh
        val cs = Array(nb) { FloatArray(len).also { a2 -> c[it].get(0, 0, a2) } }
        val avs = Array(pairs.size) { FloatArray(len).also { a2 -> a[it].get(0, 0, a2) } }
        (c + a).forEach { it.release() }
        val coef = Array(nb) { FloatArray(len) }
        val mat = Array(nb) { DoubleArray(nb) }
        val vec = DoubleArray(nb)
        for (i in 0 until len) {
            for (p in pairs.indices) {
                val j = pairs[p][0]
                val k = pairs[p][1]
                val v = avs[p][i].toDouble()
                mat[j][k] = v
                mat[k][j] = v
            }
            for (j in 0 until nb) { mat[j][j] += LAMBDA; vec[j] = cs[j][i].toDouble() }
            if (!solve(mat, vec, nb)) continue
            for (j in 0 until nb) coef[j][i] = vec[j].toFloat()
        }
        val small = Mat(sh, sw, CvType.CV_32F)
        val big = Mat()
        val term = Mat()
        for (j in 0 until nb) {
            small.put(0, 0, coef[j])
            Imgproc.resize(small, big, Size(w.toDouble(), h.toDouble()), 0.0, 0.0, Imgproc.INTER_LINEAR)
            Core.multiply(big, basis[j], term)
            Core.subtract(r, term, r)
        }
        listOf(small, big, term).forEach { it.release() }
    }

    /** A quarter-size copy (area average). */
    private fun shrink(m: Mat): Mat {
        val s = Mat()
        Imgproc.resize(m, s, Size(m.cols() / SMOOTH, m.rows() / SMOOTH), 0.0, 0.0, Imgproc.INTER_AREA)
        return s
    }

    /** A wide Gaussian blur, done on a quarter-size copy and brought back up (a new Mat). */
    private fun smooth(m: Mat, sigma: Double): Mat {
        val s = shrink(m)
        Imgproc.GaussianBlur(s, s, Size(0.0, 0.0), sigma / SMOOTH)
        val out = Mat()
        Imgproc.resize(s, out, m.size(), 0.0, 0.0, Imgproc.INTER_LINEAR)
        s.release()
        return out
    }

    /** Solves mat · x = vec in place (x into vec) for a symmetric positive-definite [mat]. */
    private fun solve(mat: Array<DoubleArray>, vec: DoubleArray, n: Int): Boolean {
        for (col in 0 until n) {
            val p = mat[col][col]
            if (abs(p) < 1e-9) return false
            for (row in col + 1 until n) {
                val f = mat[row][col] / p
                if (f == 0.0) continue
                for (k in col until n) mat[row][k] -= f * mat[col][k]
                vec[row] -= f * vec[col]
            }
        }
        for (row in n - 1 downTo 0) {
            var s = vec[row]
            for (k in row + 1 until n) s -= mat[row][k] * vec[k]
            vec[row] = s / mat[row][row]
        }
        return true
    }

    /** z = r / max(noise, r's own local level), clipped to ±4. */
    private fun normalised(r: Mat, noise: Mat, z: Mat) {
        val sq = Mat()
        Core.multiply(r, r, sq)
        val local = smooth(sq, NOISE_SIGMA)
        sq.release()
        Core.sqrt(local, local)
        Core.max(local, noise, local)
        Core.divide(r, local, z)
        Core.min(z, Scalar(4.0), z)
        Core.max(z, Scalar(-4.0), z)
        local.release()
    }

    /**
     * Per pixel, the median over [stack] (all the same size, CV_16S or CV_32F) times [scale], into [out]
     * (CV_32F). Works in strips, a few at a time, to keep memory low.
     */
    private fun perPixelMedian(stack: List<Mat>, out: Mat, scale: Double, workers: Int) {
        val h = out.rows()
        val w = out.cols()
        val n = stack.size
        val shorts = stack[0].type() == CvType.CV_16S
        val strips = (h + STRIP - 1) / STRIP
        class Buf {
            val s = if (shorts) Array(n) { ShortArray(STRIP * w) } else null
            val f = if (shorts) null else Array(n) { FloatArray(STRIP * w) }
            val res = FloatArray(STRIP * w)
            val v = FloatArray(n)
        }
        Parallel.forEach(strips, workers, resource = { Buf() }) { b, k ->
            val y0 = k * STRIP
            val ny = min(STRIP, h - y0)
            val len = ny * w
            for (f in 0 until n) if (shorts) stack[f].get(y0, 0, b.s!![f]) else stack[f].get(y0, 0, b.f!![f])
            for (i in 0 until len) {
                for (f in 0 until n) b.v[f] = if (shorts) b.s!![f][i].toFloat() else b.f!![f][i]
                b.v.sort()
                val med = if (n % 2 == 1) b.v[n / 2] else (b.v[n / 2 - 1] + b.v[n / 2]) / 2
                b.res[i] = (med * scale).toFloat()
            }
            synchronized(out) { out.put(y0, 0, if (len == b.res.size) b.res else b.res.copyOf(len)) }
        }
    }

    private fun median(m: Mat, mask: Mat): Double {
        val values = FloatArray(m.rows() * m.cols()).also { m.get(0, 0, it) }
        val keep = ByteArray(mask.rows() * mask.cols()).also { mask.get(0, 0, it) }
        val chosen = ArrayList<Float>()
        var i = 0
        while (i < values.size) { if (keep[i].toInt() != 0) chosen += values[i]; i += 3 }
        if (chosen.isEmpty()) return 0.0
        chosen.sort()
        return chosen[chosen.size / 2].toDouble()
    }

    /**
     * A thin line [LINE_PX] long at [degrees]: +1/3 on its 3 px core, −1/4 on bands 3–4 px either side,
     * scaled so a line of height 1 answers 1.
     */
    private fun lineKernel(degrees: Double): Mat {
        val n = LINE_PX or 1
        val size = n + 12
        val k = FloatArray(size * size)
        val c0 = size / 2
        val t = degrees * PI / 180
        val dx = cos(t)
        val dy = sin(t)
        val steps = n * 2
        for (s in 0 until steps) {
            val along = -n / 2.0 + s * n.toDouble() / (steps - 1)
            for ((o, wt) in listOf(0 to 1 / 3.0, -1 to 1 / 3.0, 1 to 1 / 3.0, -3 to -0.25, -4 to -0.25, 3 to -0.25, 4 to -0.25)) {
                val x = (c0 + along * dx - o * dy).roundToInt()
                val y = (c0 + along * dy + o * dx).roundToInt()
                k[y * size + x] += wt.toFloat()
            }
        }
        val total = k.sumOf { abs(it).toDouble() } / 2
        for (i in k.indices) k[i] = (k[i] / total).toFloat()
        return Mat(size, size, CvType.CV_32F).apply { put(0, 0, k) }
    }

    private fun findMarks(score: Mat, angleOf: Mat, residuals: List<Mat>, noise: Mat, tuning: Tuning): List<Pair<SurfaceMark, List<Int>>> {
        // A mark is a stretch above [Tuning.threshold], followed outward while it stays above 40% of that
        // (its fainter ends count for its length); pieces of one curved mark a little apart belong together.
        val low = Mat()
        Imgproc.threshold(score, low, tuning.threshold * LOW_SHARE, 255.0, Imgproc.THRESH_BINARY)
        low.convertTo(low, CvType.CV_8U)
        val joined = Mat()
        Imgproc.dilate(low, joined, Imgproc.getStructuringElement(Imgproc.MORPH_ELLIPSE, Size(7.0, 7.0)))
        val labels = Mat()
        val count = Imgproc.connectedComponents(joined, labels, 8, CvType.CV_32S)
        val w = score.cols()
        val h = score.rows()
        val lab = IntArray(w * h).also { labels.get(0, 0, it) }
        val on = ByteArray(w * h).also { low.get(0, 0, it) }
        val sc = FloatArray(w * h).also { score.get(0, 0, it) }
        val ang = ByteArray(w * h).also { angleOf.get(0, 0, it) }
        listOf(low, joined, labels).forEach { it.release() }
        val pts = Array(count) { ArrayList<Int>() }
        for (i in 0 until w * h) if (on[i].toInt() != 0 && lab[i] > 0) pts[lab[i]] += i
        val found = ArrayList<Pair<SurfaceMark, List<Int>>>()
        for (l in 1 until count) {
            val p = pts[l]
            if (p.size < 6) continue
            val peakAt = p.maxBy { sc[it] }
            if (sc[peakAt] < tuning.threshold) continue
            val m2 = MatOfPoint2f(*p.map { Point((it % w).toDouble(), (it / w).toDouble()) }.toTypedArray())
            val rect = Imgproc.minAreaRect(m2)
            m2.release()
            val length = max(rect.size.width, rect.size.height) / PX
            if (length < tuning.minLengthMm) continue
            val angleIndex = ang[peakAt].toInt()
            val (frames, best) = framesShowing(p, w, angleIndex, residuals, noise, tuning.tau)
            if (frames < tuning.minFrames) continue
            val mark = SurfaceMark(
                xMm = rect.center.x / PX,
                yMm = rect.center.y / PX,
                lengthMm = length,
                angleDeg = ANGLES[angleIndex],
                score = sc[peakAt].toDouble(),
                frames = frames,
            )
            found += mark to best
        }
        return found.sortedByDescending { it.first.score }.take(tuning.maxMarks)
    }

    /** In how many frames the mark's pixels answered along its angle by more than [tau], and the best few frames. */
    private fun framesShowing(points: List<Int>, w: Int, angleIndex: Int, residuals: List<Mat>, noise: Mat, tau: Double): Pair<Int, List<Int>> {
        val xs = points.map { it % w }
        val ys = points.map { it / w }
        val pad = LINE_PX + 3 * NOISE_SIGMA.toInt()
        val h = noise.rows()
        val x0 = max(0, xs.min() - pad)
        val y0 = max(0, ys.min() - pad)
        val x1 = min(w, xs.max() + pad + 1)
        val y1 = min(h, ys.max() + pad + 1)
        val roi = Rect(x0, y0, x1 - x0, y1 - y0)
        val along = lineKernel(ANGLES[angleIndex])
        val across = lineKernel(ANGLES[(angleIndex + ANGLES.size / 2) % ANGLES.size])
        val z = Mat()
        val ra = Mat()
        val rc = Mat()
        val strengths = DoubleArray(residuals.size)
        val buf = FloatArray(roi.width * roi.height)
        val buf2 = FloatArray(roi.width * roi.height)
        val rr = Mat()
        val nn = noise.submat(roi)
        for ((f, r) in residuals.withIndex()) {
            r.submat(roi).convertTo(rr, CvType.CV_32F, 1 / STORE)
            normalised(rr, nn, z)
            Imgproc.filter2D(z, ra, CvType.CV_32F, along)
            Imgproc.filter2D(z, rc, CvType.CV_32F, across)
            ra.get(0, 0, buf); rc.get(0, 0, buf2)
            var sum = 0.0
            for (k in points.indices) {
                val i = (ys[k] - y0) * roi.width + (xs[k] - x0)
                sum += abs(buf[i]) - abs(buf2[i])
            }
            strengths[f] = sum / points.size
        }
        listOf(z, ra, rc, rr, along, across).forEach { it.release() }
        val order = strengths.indices.sortedByDescending { strengths[it] }
        val showing = order.filter { strengths[it] > tau }
        return showing.size to showing.take(MAX_CROPS)
    }

    private fun cropsOf(frame: (Int) -> Mat, mark: SurfaceMark, best: List<Int>): List<Mat> {
        val m = CardGeometry.MARGIN_PX
        val half = (CROP_MM * PX / 2).roundToInt()
        val cx = (m + mark.xMm * PX).roundToInt()
        val cy = (m + mark.yMm * PX).roundToInt()
        return best.map { i ->
            val f = frame(i)
            try {
                val x0 = (cx - half).coerceIn(0, f.cols() - 2 * half)
                val y0 = (cy - half).coerceIn(0, f.rows() - 2 * half)
                val crop = Mat()
                Imgproc.resize(f.submat(Rect(x0, y0, 2 * half, 2 * half)), crop, Size(CROP_PX.toDouble(), CROP_PX.toDouble()), 0.0, 0.0, Imgproc.INTER_AREA)
                crop
            } finally {
                f.release()
            }
        }
    }

    /** 1 mm cells: unchecked when less than half the cell could be checked. */
    private fun uncheckedGrid(checkable: Mat): BooleanArray {
        val small = Mat()
        val f = Mat()
        checkable.convertTo(f, CvType.CV_32F, 1.0 / 255)
        Imgproc.resize(f, small, Size(SurfaceResult.GRID_W.toDouble(), SurfaceResult.GRID_H.toDouble()), 0.0, 0.0, Imgproc.INTER_AREA)
        val v = FloatArray(SurfaceResult.GRID_W * SurfaceResult.GRID_H).also { small.get(0, 0, it) }
        small.release(); f.release()
        return BooleanArray(v.size) { v[it] < 0.5f }
    }

    /** Where each mark is, for drawing: its two ends in mm on the card. */
    fun ends(mark: SurfaceMark): Pair<Point, Point> {
        val t = mark.angleDeg * PI / 180
        val dx = cos(t) * mark.lengthMm / 2
        val dy = sin(t) * mark.lengthMm / 2
        return Point(mark.xMm - dx, mark.yMm - dy) to Point(mark.xMm + dx, mark.yMm + dy)
    }

    /** The bounding box of [mask]'s set pixels grown by [pad] (kept inside the image), or null if none is set. */
    private fun paddedBounds(mask: Mat, pad: Int): Rect? {
        val nz = Mat()
        Core.findNonZero(mask, nz)
        if (nz.empty()) { nz.release(); return null }
        val r = Imgproc.boundingRect(nz)
        nz.release()
        val x0 = max(0, r.x - pad)
        val y0 = max(0, r.y - pad)
        val x1 = min(mask.cols(), r.x + r.width + pad)
        val y1 = min(mask.rows(), r.y + r.height + pad)
        return Rect(x0, y0, x1 - x0, y1 - y0)
    }

    /** The card less [insetMm] all round, as a mask. */
    private fun inner(w: Int, h: Int, insetMm: Double): Mat {
        val m = Mat.zeros(h, w, CvType.CV_8U)
        val inset = (insetMm * PX).roundToInt().coerceAtLeast(0)
        Imgproc.rectangle(m, Point(inset.toDouble(), inset.toDouble()), Point((w - inset - 1).toDouble(), (h - inset - 1).toDouble()), Scalar(255.0), -1)
        return m
    }
}

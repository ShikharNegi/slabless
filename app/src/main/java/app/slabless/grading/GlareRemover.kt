package app.slabless.grading

import org.opencv.core.Core
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.Size
import org.opencv.core.TermCriteria
import org.opencv.imgproc.Imgproc
import org.opencv.video.Video

/**
 * Removes the torch's glare from the saved picture of a side. The phone tilts while recording,
 * so the glare moves across the card while the card stays put: where the sharpest frame
 * ([reference]) has glare, the other frames, lined up with it, show what's underneath.
 *
 * The reference is kept as it is everywhere else (a median of many frames softens fine print,
 * since frames line up only to about a pixel). How much of each spot is replaced grows smoothly
 * with how much brighter it is than usual ("usual" = the brightness only a quarter of the frames
 * go below), from nothing at [SOFT_RATIO] to all of it at [GLARE_RATIO]: glare is a smooth glow,
 * and a hard cut-off left a sharp-edged patch around its core. The fill is the other frames
 * weighted by how little glare each has there (so where the glare sat in the same place in every
 * frame, the least glared ones still win, and the fill has no seams where the best frame changes);
 * each frame's exposure is matched to the reference first, since the camera darkens the whole
 * picture when the glare is strong.
 */
object GlareRemover {
    /** For the debug note: pixels replaced and frames used by the last call. */
    @Volatile var lastReplaced = 0
    @Volatile var lastFrames = 0

    /** Lining-up and glare checks run on a copy this many times smaller. */
    private const val SMALL = 2.0
    /** A spot this much brighter than it usually is is fully replaced. */
    private const val GLARE_RATIO = 1.25
    private const val GLARE_ADD = 15.0
    private const val BLUR_PX = 15.0
    /** Fewer frames lined up than this (the chosen one included): too few to tell glare from the card, no fill. */
    private const val MIN_FRAMES = 6
    /** Fine alignment that matches worse than this is a wrong turn: the print's fit is used instead. */
    private const val MIN_CORRELATION = 0.8
    private const val USUAL_SHARE = 0.25
    /** Largest move of a picture corner (px; 10 px = 1 mm) accepted when lining up a frame. */
    private const val MAX_SHIFT_PX = 20.0

    /** Below this much brighter than usual a spot is left alone; the blend then ramps up to [GLARE_RATIO]/[GLARE_ADD]. */
    private const val SOFT_RATIO = 1.05
    private const val SOFT_ADD = 4.0
    private const val ALPHA_BLUR_PX = 3.0
    /** How quickly a frame's say in the fill drops as it gets brighter than the darkest one there. */
    private const val FILL_SOFTNESS = 0.06
    private const val FILL_SOFTNESS_MIN = 4.0

    /** For the debug note and tests: the fine-alignment correlation of each frame tried by the last call. */
    @Volatile var lastCorrelations: List<Double> = emptyList()

    /** Returns a new picture (caller releases it); [reference] and [others] are not changed. */
    fun remove(reference: Mat, others: List<Mat>): Mat {
        val aligned = align(reference, others)
        try {
            return fill(reference, aligned)
        } finally {
            aligned.forEach { it.release() }
        }
    }

    /**
     * Copies of [others] lined up with [reference] (caller releases them); frames that can't be lined
     * up are left out, and with fewer than [MIN_FRAMES] − 1 to start from none are tried.
     */
    fun align(reference: Mat, others: List<Mat>): List<Mat> {
        if (others.size < MIN_FRAMES - 1) return emptyList()
        val correlations = ArrayList<Double>()
        Aligner(reference).use { aligner ->
            val with = PrintAlign.Matcher()
            val out = others.mapNotNull { m -> aligner.fit(m, with, correlations)?.let { k -> warp(m, k).also { k.release() } } }
            lastCorrelations = correlations
            return out
        }
    }

    /** [m] moved onto the reference by a fit from [Aligner.fit] (a new Mat). */
    fun warp(m: Mat, fit: Mat): Mat {
        val out = Mat()
        Imgproc.warpPerspective(m, out, fit, m.size(), Imgproc.INTER_LINEAR + Imgproc.WARP_INVERSE_MAP)
        return out
    }

    /**
     * Lines frames up with one [reference] view. [fit] may be called from several threads at once, each
     * with its own [PrintAlign.Matcher].
     */
    class Aligner(private val reference: Mat) : AutoCloseable {
        private val w = reference.width()
        private val h = reference.height()
        private val refSmall = smallGray(reference)
        // print matching needs the standard framed layout (card + margin) to know where the card is
        private val refPrint = if (w == CardGeometry.FRAMED_WIDTH_PX && h == CardGeometry.FRAMED_HEIGHT_PX) {
            PrintAlign.Matcher().let { PrintAlign.describe(reference, it) }
        } else {
            null
        }

        /**
         * How [m] maps onto the reference (3×3, for [warp]; caller releases), or null if it can't be lined
         * up: a start from the card's print ([PrintAlign]: outlines differ by tenths of a mm between views,
         * and on holo foil the moving glare steered fine alignment started from "no movement" into wrong
         * fits), then fine alignment (ECC, perspective), kept only if it then matches well; otherwise the
         * print's own fit. Each fine-alignment correlation is added to [correlations].
         */
        internal fun fit(m: Mat, with: PrintAlign.Matcher, correlations: MutableList<Double>? = null): Mat? {
            if (m.width() != w || m.height() != h) return null
            val start = refPrint?.let { ref ->
                val print = PrintAlign.describe(m, with)
                try { PrintAlign.homography(ref, print, with) } finally { print.release() }
            }
            val warp = Mat.eye(3, 3, CvType.CV_32F)
            start?.let { (k, _) -> warp.put(0, 0, FloatArray(9) { k[it].toFloat() }) }
            val small = smallGray(m)
            val correlation = try {
                Video.findTransformECC(refSmall, small, warp, Video.MOTION_HOMOGRAPHY, TermCriteria(TermCriteria.COUNT + TermCriteria.EPS, 50, 1e-5), Mat(), 5)
            } catch (e: Exception) {
                // OpenCV throws when the images don't converge (too different)
                Double.NaN
            } finally {
                small.release()
            }
            correlations?.let { synchronized(it) { it += correlation } }
            if (start != null && (correlation.isNaN() || correlation < MIN_CORRELATION)) {
                // fine alignment wandered off (or failed): the print's own fit
                warp.put(0, 0, FloatArray(9) { start.first[it].toFloat() })
            } else if (correlation.isNaN()) {
                warp.release()
                return null
            }
            // Frames are already flattened to the card's corners, so a right answer barely moves them;
            // one that moves a corner of the picture far would paint colours from the wrong place.
            val corners = listOf(0.0 to 0.0, w / SMALL to 0.0, 0.0 to h / SMALL, w / SMALL to h / SMALL)
            val k = FloatArray(9).also { warp.get(0, 0, it) }
            for ((x, y) in corners) {
                val z = k[6] * x + k[7] * y + k[8]
                val dx = (k[0] * x + k[1] * y + k[2]) / z - x
                val dy = (k[3] * x + k[4] * y + k[5]) / z - y
                if (kotlin.math.hypot(dx, dy) * SMALL > MAX_SHIFT_PX) {
                    warp.release()
                    return null
                }
            }
            // the transform was found on half-size copies: scale it to full size
            val up = Mat.eye(3, 3, CvType.CV_32F).apply { put(0, 0, SMALL); put(1, 1, SMALL) }
            val down = Mat.eye(3, 3, CvType.CV_32F).apply { put(0, 0, 1 / SMALL); put(1, 1, 1 / SMALL) }
            val full = Mat()
            Core.gemm(up, warp, 1.0, Mat(), 0.0, full)
            Core.gemm(full, down, 1.0, Mat(), 0.0, full)
            listOf(warp, up, down).forEach { it.release() }
            return full
        }

        override fun close() {
            refSmall.release()
            refPrint?.release()
        }
    }

    /** [reference] with its glare filled in from [aligned] (lined up by [align]); a new Mat. */
    fun fill(reference: Mat, aligned: List<Mat>): Mat {
        val out = reference.clone()
        val w = reference.width()
        val h = reference.height()
        run {
            if (aligned.size < MIN_FRAMES - 1) return out
            val frames = listOf(reference) + aligned
            val n = frames.size
            val bright = frames.map { f ->
                val g = Mat()
                Imgproc.cvtColor(f, g, Imgproc.COLOR_BGR2GRAY)
                Imgproc.GaussianBlur(g, g, Size(0.0, 0.0), BLUR_PX)
                ByteArray(w * h).also { g.get(0, 0, it); g.release() }
            }
            val colours = frames.map { f -> ByteArray(w * h * 3).also { f.get(0, 0, it) } }
            fun covered(f: Int, i: Int) = colours[f][i * 3].toInt() != 0 || colours[f][i * 3 + 1].toInt() != 0 || colours[f][i * 3 + 2].toInt() != 0
            fun b(f: Int, i: Int) = bright[f][i].toInt() and 0xff

            // Exposure follows the glare, so frames differ in brightness: match each to the reference
            // (one gain per frame, from spots neither has glare on) before borrowing its colours.
            val usualOf = IntArray(w * h)
            val sorted = IntArray(n)
            for (i in 0 until w * h) {
                for (f in 0 until n) sorted[f] = b(f, i)
                sorted.sort()
                usualOf[i] = sorted[(n * USUAL_SHARE).toInt()]
            }
            val gain = DoubleArray(n) { 1.0 }
            for (f in 1 until n) {
                val ratios = ArrayList<Double>()
                var i = 0
                while (i < w * h) {
                    val u = usualOf[i]
                    if (u > 20 && covered(f, i) && b(0, i) <= u * SOFT_RATIO + SOFT_ADD && b(f, i) <= u * SOFT_RATIO + SOFT_ADD && b(f, i) > 20) {
                        ratios += b(0, i).toDouble() / b(f, i)
                    }
                    i += 7
                }
                if (ratios.size > 200) gain[f] = ratios.sorted()[ratios.size / 2].coerceIn(0.7, 1.4)
            }

            val alpha = FloatArray(w * h)
            val replacement = ByteArray(w * h * 3)
            val fill = IntArray(n)
            for (i in 0 until w * h) {
                val u = usualOf[i]
                val lo = u * SOFT_RATIO + SOFT_ADD
                val hi = u * GLARE_RATIO + GLARE_ADD
                val a = ((b(0, i) - lo) / (hi - lo)).coerceIn(0.0, 1.0)
                if (a <= 0.0) continue
                // Fill: the other frames weighted by how close they are here to the brightness of their
                // darker quarter: glare (brighter) counts little, and so does a frame much darker than
                // that (a frame lined up slightly off puts the dark border over the face; the darkest
                // frame used to win and painted those patches, card-videos18's holo border). Weights
                // change smoothly from pixel to pixel, so the fill has no seams where the best frame
                // changes; where the glare sat in the same place in most frames, the least glared win.
                var k = 0
                for (f in 1 until n) if (covered(f, i)) fill[k++] = b(f, i)
                if (k == 0) continue
                fill.sort(0, k)
                val target = fill[(k - 1) / 4]
                if (target >= b(0, i)) continue
                val t = maxOf(FILL_SOFTNESS_MIN, u * FILL_SOFTNESS)
                var wSum = 0.0
                val acc = DoubleArray(3)
                for (f in 1 until n) {
                    if (!covered(f, i)) continue
                    val wt = Math.exp(-kotlin.math.abs(b(f, i) - target) / t)
                    if (wt < 0.01) continue
                    wSum += wt
                    for (c in 0..2) acc[c] += wt * (colours[f][i * 3 + c].toInt() and 0xff) * gain[f]
                }
                for (c in 0..2) replacement[i * 3 + c] = (acc[c] / wSum).toInt().coerceIn(1, 255).toByte()
                alpha[i] = a.toFloat()
            }
            // a light blur so the blend has no pixel-level speckle (weight only where a fill exists)
            val am = Mat(h, w, CvType.CV_32F).apply { put(0, 0, alpha) }
            Imgproc.GaussianBlur(am, am, Size(0.0, 0.0), ALPHA_BLUR_PX)
            am.get(0, 0, alpha)
            am.release()
            val result = colours[0].copyOf()
            var replaced = 0
            for (i in 0 until w * h) {
                val a = alpha[i]
                if (a <= 0.01f) continue
                if (replacement[i * 3].toInt() == 0 && replacement[i * 3 + 1].toInt() == 0 && replacement[i * 3 + 2].toInt() == 0) continue
                if (a > 0.5f) replaced++
                for (c in 0..2) {
                    val r = colours[0][i * 3 + c].toInt() and 0xff
                    val g = replacement[i * 3 + c].toInt() and 0xff
                    result[i * 3 + c] = (r * (1 - a) + g * a).toInt().coerceIn(0, 255).toByte()
                }
            }
            out.put(0, 0, result)
            lastReplaced = replaced
            lastFrames = n
            return out
        }
    }

    private fun smallGray(m: Mat): Mat {
        val g = Mat()
        Imgproc.cvtColor(m, g, Imgproc.COLOR_BGR2GRAY)
        val s = Mat()
        Imgproc.resize(g, s, Size(m.width() / SMALL, m.height() / SMALL), 0.0, 0.0, Imgproc.INTER_AREA)
        g.release()
        val f = Mat()
        s.convertTo(f, CvType.CV_32F)
        s.release()
        Imgproc.GaussianBlur(f, f, Size(5.0, 5.0), 0.0)
        return f
    }
}

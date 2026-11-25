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
    private const val MIN_FRAMES = 4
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

    /** Returns a new picture (caller releases it); [reference] and [others] are not changed. */
    fun remove(reference: Mat, others: List<Mat>): Mat {
        val out = reference.clone()
        if (others.size < MIN_FRAMES - 1) return out
        val w = reference.width()
        val h = reference.height()
        val refSmall = smallGray(reference)
        val aligned = ArrayList<Mat>()
        try {
            for (m in others) {
                if (m.width() != w || m.height() != h) continue
                lineUp(refSmall, m, w, h)?.let { aligned += it }
            }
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
            for (i in 0 until w * h) {
                val u = usualOf[i]
                val lo = u * SOFT_RATIO + SOFT_ADD
                val hi = u * GLARE_RATIO + GLARE_ADD
                val a = ((b(0, i) - lo) / (hi - lo)).coerceIn(0.0, 1.0)
                if (a <= 0.0) continue
                // Fill: the other frames weighted by how little glare they have here (each counts
                // less the brighter it is than the darkest one). Weights change smoothly from pixel to
                // pixel, so the fill has no seams where the best frame changes; where the glare sat in
                // the same place in every frame, the least glared ones still win.
                var darkestB = Int.MAX_VALUE
                for (f in 1 until n) if (covered(f, i)) darkestB = minOf(darkestB, b(f, i))
                if (darkestB == Int.MAX_VALUE || darkestB >= b(0, i)) continue
                val t = maxOf(FILL_SOFTNESS_MIN, u * FILL_SOFTNESS)
                var wSum = 0.0
                val acc = DoubleArray(3)
                for (f in 1 until n) {
                    if (!covered(f, i)) continue
                    val wt = Math.exp(-(b(f, i) - darkestB) / t)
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
        } finally {
            refSmall.release()
            aligned.forEach { it.release() }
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

    /** [m] warped onto the reference (ECC, perspective), or null if it can't be lined up. */
    private fun lineUp(refSmall: Mat, m: Mat, w: Int, h: Int): Mat? {
        val small = smallGray(m)
        val warp = Mat.eye(3, 3, CvType.CV_32F)
        try {
            Video.findTransformECC(refSmall, small, warp, Video.MOTION_HOMOGRAPHY, TermCriteria(TermCriteria.COUNT + TermCriteria.EPS, 50, 1e-5), Mat(), 5)
        } catch (e: Exception) {
            // OpenCV throws when the images don't converge (too different): skip this frame
            return null
        } finally {
            small.release()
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
        val out = Mat()
        Imgproc.warpPerspective(m, out, full, Size(w.toDouble(), h.toDouble()), Imgproc.INTER_LINEAR + Imgproc.WARP_INVERSE_MAP)
        listOf(warp, up, down, full).forEach { it.release() }
        return out
    }
}

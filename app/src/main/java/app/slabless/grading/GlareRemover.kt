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
 * since frames line up only to about a pixel). Its glare spots, found by comparing each spot's
 * brightness with how bright that spot usually is across the frames, are replaced by the median
 * of the frames without glare there, blended in softly. "Usual" is the brightness only a quarter
 * of the frames go below: the sharpest frames are often taken at similar tilts, so glare can sit
 * in the same place in most of them.
 */
object GlareRemover {
    /** For the debug note: pixels replaced and frames used by the last call. */
    @Volatile var lastReplaced = 0
    @Volatile var lastFrames = 0

    /** Lining-up and glare checks run on a copy this many times smaller. */
    private const val SMALL = 2.0
    /** A spot counts as glare when it's this much brighter than it usually is. */
    private const val GLARE_RATIO = 1.25
    private const val GLARE_ADD = 15.0
    private const val BLUR_PX = 15.0
    private const val FEATHER_PX = 9.0
    private const val MIN_FRAMES = 4
    private const val USUAL_SHARE = 0.25
    /** Largest move of a picture corner (px; 10 px = 1 mm) accepted when lining up a frame. */
    private const val MAX_SHIFT_PX = 20.0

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
            val result = colours[0].copyOf()
            val weight = FloatArray(w * h)
            val b = IntArray(n)
            val sorted = IntArray(n)
            val keep = IntArray(n)
            val vals = IntArray(n)
            val replacement = ByteArray(w * h * 3)
            for (i in 0 until w * h) {
                for (f in 0 until n) b[f] = bright[f][i].toInt() and 0xff
                b.copyInto(sorted)
                sorted.sort()
                // what this spot looks like without glare: glare may sit in the same place in most
                // of the sharpest frames (taken at similar tilts), so not the middle value
                val usual = sorted[(n * USUAL_SHARE).toInt()]
                val limit = usual * GLARE_RATIO + GLARE_ADD
                if (b[0] <= limit) continue
                var k = 0
                // frames lined up by warping have black corners where they had no picture
                fun covered(f: Int) = colours[f][i * 3].toInt() != 0 || colours[f][i * 3 + 1].toInt() != 0 || colours[f][i * 3 + 2].toInt() != 0
                for (f in 1 until n) if (b[f] <= limit && covered(f)) keep[k++] = f
                if (k < 2) continue // glare in nearly every frame here: nothing better to show
                for (c in 0..2) {
                    for (j in 0 until k) vals[j] = colours[keep[j]][i * 3 + c].toInt() and 0xff
                    java.util.Arrays.sort(vals, 0, k)
                    replacement[i * 3 + c] = vals[k / 2].toByte()
                }
                weight[i] = 1f
            }
            // soften the mask's edge so no seam shows
            val wm = Mat(h, w, CvType.CV_32F).apply { put(0, 0, weight) }
            Imgproc.dilate(wm, wm, Imgproc.getStructuringElement(Imgproc.MORPH_ELLIPSE, Size(FEATHER_PX, FEATHER_PX)))
            Imgproc.GaussianBlur(wm, wm, Size(0.0, 0.0), FEATHER_PX / 2)
            wm.get(0, 0, weight)
            wm.release()
            for (i in 0 until w * h) {
                val a = weight[i]
                if (a <= 0.01f) continue
                // where the mask was grown past the glare, fall back to the reference's own colour
                val has = replacement[i * 3].toInt() != 0 || replacement[i * 3 + 1].toInt() != 0 || replacement[i * 3 + 2].toInt() != 0
                if (!has) continue
                for (c in 0..2) {
                    val r = colours[0][i * 3 + c].toInt() and 0xff
                    val g = replacement[i * 3 + c].toInt() and 0xff
                    result[i * 3 + c] = (r * (1 - a) + g * a).toInt().coerceIn(0, 255).toByte()
                }
            }
            out.put(0, 0, result)
            lastReplaced = weight.count { it > 0.5f }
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

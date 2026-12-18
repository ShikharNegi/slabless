package app.slabless.scan

import org.opencv.calib3d.Calib3d
import org.opencv.core.Core
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.MatOfDMatch
import org.opencv.core.MatOfKeyPoint
import org.opencv.core.MatOfPoint2f
import org.opencv.core.Point
import org.opencv.core.Size
import org.opencv.features2d.BFMatcher
import org.opencv.features2d.SIFT
import org.opencv.imgproc.Imgproc

/**
 * A camera frame's brightness (the Y plane), row by row: all the picture match needs (SIFT works on grey). [u] and
 * [v]: its colour at half size each way (the camera's chroma planes), for the anniversary stamp's yellow
 * ([StampCheck]); null when not copied.
 */
class GrayFrame(
    val width: Int,
    val height: Int,
    val bytes: ByteArray,
    val u: ByteArray? = null,
    val v: ByteArray? = null,
    /** How far to turn the frame (clockwise) to see it upright, as CameraX reports it. */
    val rotationDegrees: Int = 0,
) {
    fun toMat(): Mat = Mat(height, width, CvType.CV_8UC1).also { it.put(0, 0, bytes) }

    /** The frame in colour (BGR), or null without its chroma planes. */
    fun toBgr(): Mat? {
        if (u == null || v == null) return null
        val cw = (width + 1) / 2
        val ch = (height + 1) / 2
        val y = toMat()
        fun plane(b: ByteArray): Mat {
            val half = Mat(ch, cw, CvType.CV_8UC1).also { it.put(0, 0, b) }
            return Mat().also { Imgproc.resize(half, it, Size(width.toDouble(), height.toDouble()), 0.0, 0.0, Imgproc.INTER_LINEAR); half.release() }
        }
        val cr = plane(v)
        val cb = plane(u)
        val ycrcb = Mat().also { Core.merge(listOf(y, cr, cb), it) }
        y.release(); cr.release(); cb.release()
        // the camera's YUV is full-range BT.601, as JPEG's YCbCr
        return Mat().also { Imgproc.cvtColor(ycrcb, it, Imgproc.COLOR_YCrCb2BGR); ycrcb.release() }
    }
}

/**
 * Which candidate the camera is looking at, by its picture: SIFT features of the whole frame matched to each
 * candidate's TCGdex picture (ratio test 0.75), then the matches a RANSAC homography keeps (5 px). The printing's
 * art gives hundreds of them, another illustration a few dozen (docs/ideas/ml-card-finder.md sections 11 and 14:
 * scan frames 147–380 for the right card, ≤46 for the next). Same settings as that test, so its numbers hold.
 */
object PictureMatch {
    class Features internal constructor(internal val keypoints: MatOfKeyPoint, internal val descriptors: Mat) {
        fun release() { keypoints.release(); descriptors.release() }
    }

    fun features(gray: Mat): Features {
        val kp = MatOfKeyPoint()
        val d = Mat()
        SIFT.create().detectAndCompute(gray, Mat(), kp, d)
        return Features(kp, d)
    }

    /** How many matched points a single homography explains (0 when there's too little to go on). */
    fun inliers(frame: Features, picture: Features): Int {
        if (frame.descriptors.rows() < MIN || picture.descriptors.rows() < MIN) return 0
        val knn = mutableListOf<MatOfDMatch>()
        BFMatcher.create().knnMatch(frame.descriptors, picture.descriptors, knn, 2)
        val good = knn.mapNotNull { m -> m.toArray().takeIf { it.size == 2 && it[0].distance < RATIO * it[1].distance }?.get(0) }
        knn.forEach { it.release() }
        if (good.size < MIN) return 0
        val fk = frame.keypoints.toArray()
        val pk = picture.keypoints.toArray()
        val a = MatOfPoint2f(*good.map { fk[it.queryIdx].pt }.toTypedArray())
        val b = MatOfPoint2f(*good.map { pk[it.trainIdx].pt }.toTypedArray())
        val mask = Mat()
        val h = Calib3d.findHomography(a, b, Calib3d.RANSAC, 5.0, mask)
        val n = if (h.empty()) 0 else Core.countNonZero(mask)
        a.release(); b.release(); mask.release(); h.release()
        return n
    }

    /**
     * What the picture scores say about a lookup's candidates [ids] ([scores]: matched points, null = no TCGdex
     * picture to compare). [closest]: the first this many fit a clue besides the name; each group is sorted on its own.
     * [reprintOf]: anniversary reprints among [ids] and the original whose art they share (no picture of their own),
     * [stamped]: the reprints whose stamp [StampCheck] found in the frame (lined up on their original's picture).
     */
    fun decide(
        ids: List<String>,
        scores: Map<String, Int?>,
        closest: Int? = null,
        reprintOf: Map<String, String> = emptyMap(),
        stamped: Set<String> = emptySet(),
    ): PictureVerdict {
        val pictured = ids.filter { scores[it] != null }
        if (pictured.isEmpty()) return PictureVerdict(ids, picked = null, doubtful = false)
        val ranked = pictured.sortedByDescending { scores[it]!! }
        val best = scores[ranked[0]]!!
        // a reprint whose original has a picture shares that picture's art: it's judged with it
        val coupled = reprintOf.filter { (r, o) -> r in ids && scores[r] == null && scores[o] != null }
        val reprintsOfBest = coupled.filterValues { it == ranked[0] }.keys
        val second = ranked.getOrNull(1)?.let { scores[it] } ?: 0
        // a card without a picture can't be ruled out (a promo TCGdex has none of): so only when every candidate
        // has its own picture or is a reprint judged with its original
        val allPictured = ids.all { scores[it] != null || it in coupled }
        val clear = ids.size > 1 && allPictured && best >= PICK_MIN && best >= PICK_RATIO * second
        val picked = when {
            !clear -> null
            reprintsOfBest.isEmpty() -> ranked[0]
            // the art is the original's: the anniversary stamp says it's the reprint (one reprint only). No stamp
            // seen doesn't make it the original (glare, or the stamp beside a yellow border): Pick version as before
            reprintsOfBest.size == 1 && reprintsOfBest.first() in stamped -> reprintsOfBest.first()
            else -> null
        }
        val doubtful = allPictured && best < DOUBTFUL_BELOW
        fun sorted(group: List<String>): List<String> {
            val withPicture = group.filter { scores[it] != null }.sortedByDescending { scores[it]!! }
            // the best picture's own reprints before other cards without a picture (a two-half card's other half)
            val without = group.filter { scores[it] == null }.sortedByDescending { it in reprintsOfBest }
            return withPicture.take(1) + without + withPicture.drop(1)
        }
        val order = if (closest != null && closest in 1 until ids.size) sorted(ids.take(closest)) + sorted(ids.drop(closest)) else sorted(ids)
        // a reprint the stamp picked goes just before its original
        val shown = coupled[picked]?.let { original -> (order - picked!!).flatMap { if (it == original) listOf(picked, it) else listOf(it) } } ?: order
        return PictureVerdict(shown, picked, doubtful)
    }

    private const val RATIO = 0.75f
    private const val MIN = 8
    /** Auto-pick: at least this many points and [PICK_RATIO]× the next (right cards scored 147–380, the next ≤46). */
    const val PICK_MIN = 100
    const val PICK_RATIO = 3.0
    /** Below this the frame shows none of the candidates (misread name 11–76, another card 7; blurry right card 71). */
    const val DOUBTFUL_BELOW = 30
}

/**
 * [order]: candidates, best picture match first (cards without a picture right after it). [picked]: the one the
 * picture clearly shows, if any. [doubtful]: every candidate has a picture and none looks like the frame.
 */
data class PictureVerdict(val order: List<String>, val picked: String?, val doubtful: Boolean)

package app.slabless.scan

import org.opencv.calib3d.Calib3d
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.MatOfDMatch
import org.opencv.core.MatOfKeyPoint
import org.opencv.core.MatOfPoint2f
import org.opencv.core.Point
import org.opencv.features2d.BFMatcher
import org.opencv.features2d.SIFT

/** A camera frame's brightness (the Y plane), row by row: all the picture match needs (SIFT works on grey). */
class GrayFrame(val width: Int, val height: Int, val bytes: ByteArray) {
    fun toMat(): Mat = Mat(height, width, CvType.CV_8UC1).also { it.put(0, 0, bytes) }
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
        val n = if (h.empty()) 0 else org.opencv.core.Core.countNonZero(mask)
        a.release(); b.release(); mask.release(); h.release()
        return n
    }

    /**
     * What the picture scores say about a lookup's candidates [ids] ([scores]: matched points, null = no TCGdex
     * picture to compare). [closest]: the first this many fit a clue besides the name; each group is sorted on its own.
     */
    fun decide(ids: List<String>, scores: Map<String, Int?>, closest: Int? = null): PictureVerdict {
        val pictured = ids.filter { scores[it] != null }
        if (pictured.isEmpty()) return PictureVerdict(ids, picked = null, doubtful = false)
        val ranked = pictured.sortedByDescending { scores[it]!! }
        val best = scores[ranked[0]]!!
        val second = ranked.getOrNull(1)?.let { scores[it] } ?: 0
        // a card without a picture can't be ruled out, and a reprint's stand-in shares its original's art: so only
        // when every candidate has its own picture
        val allPictured = pictured.size == ids.size
        val picked = ranked[0].takeIf { ids.size > 1 && allPictured && best >= PICK_MIN && best >= PICK_RATIO * second }
        val doubtful = allPictured && best < DOUBTFUL_BELOW
        fun sorted(group: List<String>): List<String> {
            val withPicture = group.filter { scores[it] != null }.sortedByDescending { scores[it]!! }
            val without = group.filter { scores[it] == null }
            return withPicture.take(1) + without + withPicture.drop(1)
        }
        val order = if (closest != null && closest in 1 until ids.size) sorted(ids.take(closest)) + sorted(ids.drop(closest)) else sorted(ids)
        return PictureVerdict(order, picked, doubtful)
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

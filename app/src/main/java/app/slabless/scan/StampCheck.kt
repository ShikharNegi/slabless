package app.slabless.scan

import org.opencv.calib3d.Calib3d
import org.opencv.core.Core
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.MatOfDMatch
import org.opencv.core.MatOfPoint2f
import org.opencv.core.Scalar
import org.opencv.core.Size
import org.opencv.features2d.BFMatcher
import org.opencv.imgproc.Imgproc

/**
 * Does the card in the frame carry the anniversary stamp its [original] lacks, i.e. is it a Classic Collection reprint?
 * The reprint has the original's art plus a small round yellow stamp, and TCGdex has no picture of it, so the frame
 * is lined up on the ORIGINAL's picture (SIFT + homography) and searched for a solid patch of saturated yellow, about
 * the stamp's size, where the picture isn't yellow. No logo picture is stored (asset rule): only the original's own
 * picture is used. Camera colours as they are: matching them to the picture made it worse (a holo card's foil
 * turned yellow, a blurry stamp faded). docs/ideas/ml-card-finder.md section 15 (the PC test this ports).
 *
 * One way only: a frame without a stamp may still be a reprint (the stamp under glare, or beside the original's own
 * yellow border, where it can't be told from it), so "no stamp" never means "the original".
 */
object StampCheck {
    /**
     * [inliers]: points lining the frame up on the picture. The largest new yellow patch: [areaMm2], its box
     * [widthMm] × [heightMm] centred at ([xMm], [yMm]) from the card's top-left (zeros when there's none).
     */
    data class Result(
        val inliers: Int,
        val areaMm2: Double,
        val widthMm: Double,
        val heightMm: Double,
        val xMm: Double,
        val yMm: Double,
    ) {
        /** A stamp-sized solid yellow patch (the stamp is ~7–9 mm across; a blurry frame spreads it to ~14). */
        val stamp: Boolean
            get() = inliers >= MIN_INLIERS && areaMm2 >= MIN_AREA_MM2 &&
                widthMm in SIDE_MM && heightMm in SIDE_MM

        override fun toString() = "%d points, yellow %.1f mm² %.1f×%.1f at %.0f,%.0f mm".format(inliers, areaMm2, widthMm, heightMm, xMm, yMm)
    }

    /**
     * [frame]: the camera frame in colour (BGR), [frameFeatures]: its SIFT features ([PictureMatch.features] of the
     * same frame in grey), [original]: the original printing's picture (BGR; TCGdex's small one is enough). Null when
     * the frame doesn't line up on the picture.
     */
    fun check(frame: Mat, frameFeatures: PictureMatch.Features, original: Mat): Result? {
        val size = Size(W.toDouble(), H.toDouble())
        val ref = Mat().also { Imgproc.resize(original, it, size, 0.0, 0.0, Imgproc.INTER_CUBIC) }
        val refGray = Mat().also { Imgproc.cvtColor(ref, it, Imgproc.COLOR_BGR2GRAY) }
        val refFeatures = PictureMatch.features(refGray)
        refGray.release()
        try {
            val (homography, inliers) = lineUp(frameFeatures, refFeatures) ?: return null
            val warped = Mat().also { Imgproc.warpPerspective(frame, it, homography, size) }
            val ones = Mat(frame.rows(), frame.cols(), CvType.CV_8UC1, Scalar(255.0))
            val valid = Mat().also { Imgproc.warpPerspective(ones, it, homography, size) }
            ones.release(); homography.release()
            Imgproc.threshold(valid, valid, 0.0, 255.0, Imgproc.THRESH_BINARY)
            val patch = newYellow(warped, ref, valid)
            warped.release(); valid.release()
            return Result(inliers, patch[0], patch[1], patch[2], patch[3], patch[4])
        } finally {
            ref.release(); refFeatures.release()
        }
    }

    private fun lineUp(frame: PictureMatch.Features, ref: PictureMatch.Features): Pair<Mat, Int>? {
        if (frame.descriptors.rows() < MIN_MATCHES || ref.descriptors.rows() < MIN_MATCHES) return null
        val knn = mutableListOf<MatOfDMatch>()
        BFMatcher.create().knnMatch(frame.descriptors, ref.descriptors, knn, 2)
        val good = knn.mapNotNull { m -> m.toArray().takeIf { it.size == 2 && it[0].distance < 0.75f * it[1].distance }?.get(0) }
        knn.forEach { it.release() }
        if (good.size < MIN_MATCHES) return null
        val fk = frame.keypoints.toArray()
        val rk = ref.keypoints.toArray()
        val a = MatOfPoint2f(*good.map { fk[it.queryIdx].pt }.toTypedArray())
        val b = MatOfPoint2f(*good.map { rk[it.trainIdx].pt }.toTypedArray())
        val mask = Mat()
        val h = Calib3d.findHomography(a, b, Calib3d.RANSAC, 3.0, mask)
        val inliers = if (h.empty()) 0 else Core.countNonZero(mask)
        a.release(); b.release(); mask.release()
        if (inliers < MIN_MATCHES) { h.release(); return null }
        return h to inliers
    }

    /**
     * [seen] (the frame lined up) and [ref] in BGR at 5 px/mm, [valid]: where the frame covers the card. The largest
     * patch of saturated yellow in [seen] at least 1 mm from any yellow in [ref]: area, width, height, x, y in mm.
     */
    internal fun newYellow(seen: Mat, ref: Mat, valid: Mat): DoubleArray {
        val fy = yellow(seen, FRAME_B)
        Core.bitwise_and(fy, valid, fy)
        val ry = yellow(ref, PICTURE_B)
        val near = Imgproc.getStructuringElement(Imgproc.MORPH_ELLIPSE, Size(NEAR_PX.toDouble(), NEAR_PX.toDouble()))
        Imgproc.dilate(ry, ry, near)
        near.release()
        val notRef = Mat().also { Core.bitwise_not(ry, it) }
        val fresh = Mat().also { Core.bitwise_and(fy, notRef, it) }
        fy.release(); ry.release(); notRef.release()
        // the cut edge wobbles with the line-up
        fresh.rowRange(0, EDGE_PX).setTo(Scalar(0.0)); fresh.rowRange(H - EDGE_PX, H).setTo(Scalar(0.0))
        fresh.colRange(0, EDGE_PX).setTo(Scalar(0.0)); fresh.colRange(W - EDGE_PX, W).setTo(Scalar(0.0))
        // holo sparkle and thin print lines are opened away
        val kernel = Imgproc.getStructuringElement(Imgproc.MORPH_ELLIPSE, Size(OPEN_PX.toDouble(), OPEN_PX.toDouble()))
        Imgproc.morphologyEx(fresh, fresh, Imgproc.MORPH_OPEN, kernel)
        kernel.release()
        val labels = Mat(); val stats = Mat(); val centroids = Mat()
        val n = Imgproc.connectedComponentsWithStats(fresh, labels, stats, centroids)
        fresh.release(); labels.release(); centroids.release()
        var best = DoubleArray(5)
        for (i in 1 until n) {
            val area = stats.get(i, Imgproc.CC_STAT_AREA)[0] / (PX_PER_MM * PX_PER_MM)
            if (area <= best[0]) continue
            val x = stats.get(i, Imgproc.CC_STAT_LEFT)[0]
            val y = stats.get(i, Imgproc.CC_STAT_TOP)[0]
            val w = stats.get(i, Imgproc.CC_STAT_WIDTH)[0]
            val h = stats.get(i, Imgproc.CC_STAT_HEIGHT)[0]
            best = doubleArrayOf(area, w / PX_PER_MM, h / PX_PER_MM, (x + w / 2) / PX_PER_MM, (y + h / 2) / PX_PER_MM)
        }
        stats.release()
        return best
    }

    /** Saturated yellow (8-bit Lab: 128 = neutral): b* at least [minB] above neutral, a* near neutral, not dark. */
    private fun yellow(bgr: Mat, minB: Int): Mat {
        val blurred = Mat().also { Imgproc.GaussianBlur(bgr, it, Size(0.0, 0.0), 1.0) }
        val lab = Mat().also { Imgproc.cvtColor(blurred, it, Imgproc.COLOR_BGR2Lab) }
        blurred.release()
        return Mat().also {
            Core.inRange(lab, Scalar(MIN_L, 128.0 - MAX_A_OFF, 128.0 + minB), Scalar(255.0, 128.0 + MAX_A_OFF, 255.0), it)
            lab.release()
        }
    }

    /** The picture is scaled to 5 px/mm (63 × 88 mm). */
    private const val PX_PER_MM = 5.0
    private const val W = 315
    private const val H = 440
    private const val MIN_MATCHES = 30
    /** Fewer points than this and the line-up may be off (a wrong fit read 36; every real line-up ≥ 178). */
    const val MIN_INLIERS = 100
    private const val FRAME_B = 40
    /** The picture's yellow, a little looser so its edges aren't taken as new. */
    private const val PICTURE_B = 25
    private const val MAX_A_OFF = 30.0
    private const val MIN_L = 110.0
    /** Yellow in the picture within 1 mm (11 px across) doesn't count as new: the line-up is a pixel or two off. */
    private const val NEAR_PX = 11
    private const val EDGE_PX = 10
    /** Patches narrower than 1.5 mm are opened away. */
    private const val OPEN_PX = 8
    /** Scan frames (section 15): stamps 26–94 mm², other cards' largest new yellow ≤ 15 mm² (3.8 × 5.8 mm). */
    const val MIN_AREA_MM2 = 20.0
    val SIDE_MM = 6.0..16.0
}

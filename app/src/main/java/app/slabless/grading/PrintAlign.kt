package app.slabless.grading

import org.opencv.calib3d.Calib3d
import org.opencv.core.Core
import org.opencv.core.CvType
import org.opencv.core.DMatch
import org.opencv.core.Mat
import org.opencv.core.MatOfDMatch
import org.opencv.core.MatOfKeyPoint
import org.opencv.core.MatOfPoint2f
import org.opencv.core.Point
import org.opencv.core.Rect
import org.opencv.core.Scalar
import org.opencv.core.Size
import org.opencv.features2d.DescriptorMatcher
import org.opencv.features2d.SIFT
import org.opencv.imgproc.Imgproc

/**
 * Lines up two flattened views of the same card by its print: SIFT features inside the card (1 mm in
 * from the edge, rounded corners left out, so the outline itself has no say), matched with the ratio
 * test, a homography through them (RANSAC). Works on half-size copies (5 px per mm): plenty of print,
 * a quarter of the work. Used by [OutlineAgreement] and [GlareRemover].
 */
internal object PrintAlign {
    const val SCALE = 0.5
    private const val INSET_MM = 1.0
    /** Rounded corners: a square this big at each corner is left out (it holds table, not card). */
    private const val CORNER_MM = 3.5
    private const val FEATURES = 1500
    private const val RATIO = 0.75
    const val MIN_INLIERS = 25
    private const val RANSAC_PX = 1.5

    class Features(val points: List<Point>, val descriptors: Mat) {
        fun release() = descriptors.release()
    }

    class Matcher {
        val sift: SIFT = SIFT.create(FEATURES)
        val matcher: DescriptorMatcher = DescriptorMatcher.create(DescriptorMatcher.BRUTEFORCE)
    }

    /** Features of a framed view (card + [margin] px of table), in half-size pixels. */
    fun describe(view: Mat, with: Matcher, margin: Int = CardGeometry.MARGIN_PX): Features {
        val pxPerMm = CardGeometry.PX_PER_MM * SCALE
        val m = margin * SCALE
        val cw = CardGeometry.WIDTH_PX * SCALE
        val ch = CardGeometry.HEIGHT_PX * SCALE
        val gray = Mat()
        val small = Mat()
        val mask = Mat()
        val keypoints = MatOfKeyPoint()
        val descriptors = Mat()
        try {
            Imgproc.cvtColor(view, gray, Imgproc.COLOR_BGR2GRAY)
            Imgproc.resize(gray, small, Size(view.width() * SCALE, view.height() * SCALE), 0.0, 0.0, Imgproc.INTER_AREA)
            mask.create(small.size(), CvType.CV_8U)
            mask.setTo(Scalar(0.0))
            val inset = INSET_MM * pxPerMm
            val x0 = (m + inset).toInt()
            val y0 = (m + inset).toInt()
            val x1 = (m + cw - inset).toInt()
            val y1 = (m + ch - inset).toInt()
            Imgproc.rectangle(mask, Point(x0.toDouble(), y0.toDouble()), Point(x1.toDouble(), y1.toDouble()), Scalar(255.0), -1)
            val c = (CORNER_MM * pxPerMm).toInt()
            for ((cx, cy) in listOf(x0 to y0, x1 - c to y0, x0 to y1 - c, x1 - c to y1 - c)) {
                mask.submat(Rect(cx, cy, c, c)).setTo(Scalar(0.0))
            }
            with.sift.detectAndCompute(small, mask, keypoints, descriptors)
            return Features(keypoints.toList().map { it.pt }, descriptors)
        } finally {
            gray.release(); small.release(); mask.release(); keypoints.release()
        }
    }

    /**
     * Homography (half-size px, row-major) taking [a]'s print onto [b]'s and its inlier count, or null
     * if too little of it matches.
     */
    fun homography(a: Features, b: Features, with: Matcher): Pair<DoubleArray, Int>? {
        if (a.points.size < MIN_INLIERS || b.points.size < MIN_INLIERS) return null
        val knn = ArrayList<MatOfDMatch>()
        with.matcher.knnMatch(a.descriptors, b.descriptors, knn, 2)
        val good = ArrayList<DMatch>()
        for (pair in knn) {
            val two = pair.toArray()
            if (two.size == 2 && two[0].distance < RATIO * two[1].distance) good += two[0]
            pair.release()
        }
        if (good.size < MIN_INLIERS) return null
        val src = MatOfPoint2f(*good.map { a.points[it.queryIdx] }.toTypedArray())
        val dst = MatOfPoint2f(*good.map { b.points[it.trainIdx] }.toTypedArray())
        val inliers = Mat()
        try {
            val h = Calib3d.findHomography(src, dst, Calib3d.RANSAC, RANSAC_PX, inliers)
            if (h.empty()) return null
            val count = Core.countNonZero(inliers)
            val k = DoubleArray(9).also { h.get(0, 0, it) }
            h.release()
            return if (count >= MIN_INLIERS) k to count else null
        } finally {
            src.release(); dst.release(); inliers.release()
        }
    }

    fun project(k: DoubleArray, x: Double, y: Double): Point {
        val z = k[6] * x + k[7] * y + k[8]
        return Point((k[0] * x + k[1] * y + k[2]) / z, (k[3] * x + k[4] * y + k[5]) / z)
    }
}

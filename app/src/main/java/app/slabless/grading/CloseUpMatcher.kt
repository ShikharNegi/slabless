package app.slabless.grading

import kotlin.math.hypot
import kotlin.math.max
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
 * Finds where a close-up frame sits on the card by its print: SIFT features of the frame matched
 * against the side's full-card picture (the saved, glare-free one, 10 px per mm), a homography
 * through the matches (RANSAC), scored by how well the whole close-up then matches the picture
 * (correlation over the card). Precise enough (~0.1–0.2 mm) to say which lines in the close-up are
 * the card's edges ([CloseUpRegistration] then finds those precisely); fine alignment (ECC) on top
 * cost ~2 s per frame and isn't needed for that. A repeated design (a logo printed
 * twice) can give a wrong fit many points agree with, so only the part of the card the quarter's
 * close-up can show is searched, and a poor score means no answer rather than a wrong one.
 *
 * The close-up is matched at 960 px long side (its detail at 4K is 3–11× the picture's), and at
 * 480 px if that fails. Tried on 72 recorded close-ups as a prototype: 68 matched, lined up within
 * 0.02–0.07 mm of each other; the 4 misses were holo fronts against a soft 720p full-card picture.
 */
object CloseUpMatcher {
    /** Long side (px) the close-up is matched at. */
    private val SIZES = intArrayOf(960, 480)
    private const val FEATURES = 4000
    private const val RATIO = 0.75
    private const val MIN_INLIERS = 25
    /** RANSAC tolerance in picture px (0.3 mm). */
    private const val RANSAC_PX = 3.0
    /** Below this correlation the match is not trusted. */
    const val MIN_SCORE = 0.45
    private const val MIN_COVERED_PX = 1000

    /** The part of the card (mm: left, top, right, bottom) each quarter's close-up can show. */
    private fun region(q: CardCorner): DoubleArray = when (q) {
        CardCorner.TOP_LEFT -> doubleArrayOf(0.0, 0.0, 46.0, 58.0)
        CardCorner.TOP_RIGHT -> doubleArrayOf(17.0, 0.0, 63.0, 58.0)
        CardCorner.BOTTOM_LEFT -> doubleArrayOf(0.0, 30.0, 46.0, 88.0)
        CardCorner.BOTTOM_RIGHT -> doubleArrayOf(17.0, 30.0, 63.0, 88.0)
    }

    /**
     * The full-card picture prepared for matching (a framed warp: card + [margin] px of table, at
     * 10 px per mm). Owns its copies; [release] when done. Safe to share between threads once built.
     */
    class Reference(picture: Mat, val margin: Int = CardGeometry.MARGIN_PX) {
        internal val gray = Mat()
        internal val smooth = Mat()
        internal val cardMask = Mat()
        private val points: List<Point>
        private val descriptors = Mat()
        private val byQuarter = HashMap<CardCorner, Pair<List<Point>, Mat>>()

        init {
            Imgproc.cvtColor(picture, gray, Imgproc.COLOR_BGR2GRAY)
            gray.convertTo(smooth, CvType.CV_32F)
            Imgproc.GaussianBlur(smooth, smooth, Size(0.0, 0.0), 1.5)
            cardMask.create(gray.size(), CvType.CV_8U)
            cardMask.setTo(Scalar(0.0))
            cardMask.submat(Rect(margin, margin, CardGeometry.WIDTH_PX, CardGeometry.HEIGHT_PX)).setTo(Scalar(255.0))
            val keypoints = MatOfKeyPoint()
            SIFT.create(FEATURES).detectAndCompute(gray, cardMask, keypoints, descriptors)
            points = keypoints.toList().map { it.pt }
            keypoints.release()
        }

        /** Features within the part of the card [q]'s close-up can show. */
        @Synchronized
        internal fun features(q: CardCorner): Pair<List<Point>, Mat> = byQuarter.getOrPut(q) {
            val r = region(q)
            val px = CardGeometry.PX_PER_MM
            val keep = points.indices.filter { i ->
                val x = points[i].x / px - margin / px
                val y = points[i].y / px - margin / px
                x >= r[0] && x <= r[2] && y >= r[1] && y <= r[3]
            }
            val sub = Mat(keep.size, max(descriptors.cols(), 1), CvType.CV_32F)
            keep.forEachIndexed { row, i -> descriptors.row(i).copyTo(sub.row(row)) }
            keep.map { points[it] } to sub
        }

        fun release() {
            listOf(gray, smooth, cardMask, descriptors).forEach { it.release() }
            byQuarter.values.forEach { it.second.release() }
        }
    }

    /**
     * Where a frame sits on the card: [toCardMm] maps the frame's own pixels to mm on the card (from
     * its top left corner), row-major 3×3. [score]: correlation with the picture over the card.
     */
    class Placement(val toCardMm: DoubleArray, val score: Double, val inliers: Int) {
        private val fromCardMm: DoubleArray = invert(toCardMm)

        fun frameAt(xMm: Double, yMm: Double): Point = apply(fromCardMm, xMm, yMm)

        /**
         * The card's corner for [q] as [CloseUpRegistration] uses it: where it is in the frame, which
         * way the two edges run into the card, and the scale there (frame px per mm).
         */
        fun located(q: CardCorner): Pair<CloseUpRegistration.Located, Double> {
            val left = q == CardCorner.TOP_LEFT || q == CardCorner.BOTTOM_LEFT
            val top = q == CardCorner.TOP_LEFT || q == CardCorner.TOP_RIGHT
            val cx = if (left) 0.0 else CardGeometry.WIDTH_MM
            val cy = if (top) 0.0 else CardGeometry.HEIGHT_MM
            val step = 10.0
            val c = frameAt(cx, cy)
            val a = frameAt(cx + if (left) step else -step, cy)
            val s = frameAt(cx, cy + if (top) step else -step)
            val la = hypot(a.x - c.x, a.y - c.y)
            val ls = hypot(s.x - c.x, s.y - c.y)
            val located = CloseUpRegistration.Located(
                c, Point((a.x - c.x) / la, (a.y - c.y) / la), Point((s.x - c.x) / ls, (s.y - c.y) / ls), fromPrint = true,
            )
            return located to (la + ls) / (2 * step)
        }
    }

    /** Where [frame] (BGR, any size) sits on the card, or null if its print doesn't match well enough. */
    fun match(reference: Reference, frame: Mat, quarter: CardCorner): Placement? {
        val (refPoints, refDescriptors) = reference.features(quarter)
        if (refPoints.size < MIN_INLIERS) return null
        val gray = Mat()
        Imgproc.cvtColor(frame, gray, Imgproc.COLOR_BGR2GRAY)
        try {
            // the larger size first (most detail); the smaller one only if that doesn't match
            for (size in SIZES) {
                val f = size.toDouble() / max(frame.width(), frame.height())
                val small = Mat()
                Imgproc.resize(gray, small, Size(frame.width() * f, frame.height() * f), 0.0, 0.0, Imgproc.INTER_AREA)
                try {
                    val h = homography(small, refPoints, refDescriptors) ?: continue
                    val score = score(reference, small, h.first)
                    if (score < MIN_SCORE) continue
                    // frame px -> small px -> picture px -> card mm
                    val m = reference.margin.toDouble()
                    val px = CardGeometry.PX_PER_MM
                    val toMm = doubleArrayOf(1 / px, 0.0, -m / px, 0.0, 1 / px, -m / px, 0.0, 0.0, 1.0)
                    val down = doubleArrayOf(f, 0.0, 0.0, 0.0, f, 0.0, 0.0, 0.0, 1.0)
                    return Placement(multiply(toMm, multiply(h.first, down)), score, h.second)
                } finally {
                    small.release()
                }
            }
            return null
        } finally {
            gray.release()
        }
    }

    /** Homography (row-major) from [small]'s px to picture px, and its inlier count; null if too few agree. */
    private fun homography(small: Mat, refPoints: List<Point>, refDescriptors: Mat): Pair<DoubleArray, Int>? {
        val keypoints = MatOfKeyPoint()
        val descriptors = Mat()
        val knn = ArrayList<MatOfDMatch>()
        try {
            SIFT.create(FEATURES).detectAndCompute(small, Mat(), keypoints, descriptors)
            val points = keypoints.toList().map { it.pt }
            if (points.size < MIN_INLIERS) return null
            DescriptorMatcher.create(DescriptorMatcher.BRUTEFORCE).knnMatch(descriptors, refDescriptors, knn, 2)
            val good = ArrayList<DMatch>()
            for (pair in knn) {
                val two = pair.toArray()
                if (two.size == 2 && two[0].distance < RATIO * two[1].distance) good += two[0]
            }
            if (good.size < MIN_INLIERS) return null
            val src = MatOfPoint2f(*good.map { points[it.queryIdx] }.toTypedArray())
            val dst = MatOfPoint2f(*good.map { refPoints[it.trainIdx] }.toTypedArray())
            val inliers = Mat()
            try {
                val h = Calib3d.findHomography(src, dst, Calib3d.RANSAC, RANSAC_PX, inliers)
                if (h.empty()) return null
                val count = Core.countNonZero(inliers)
                val out = DoubleArray(9).also { h.get(0, 0, it) }
                h.release()
                return if (count >= MIN_INLIERS) out to count else null
            } finally {
                src.release(); dst.release(); inliers.release()
            }
        } finally {
            keypoints.release(); descriptors.release(); knn.forEach { it.release() }
        }
    }

    /**
     * Scores [h]: correlation of the close-up, put in the picture's place, with the picture over the
     * card where the close-up covers it (-1 when it covers too little). A wrong fit that many points
     * agree with (a repeated design) scores low.
     */
    private fun score(reference: Reference, small: Mat, h: DoubleArray): Double {
        val size = reference.gray.size()
        val smallF = Mat()
        val hm = Mat(3, 3, CvType.CV_64F).apply { put(0, 0, *h) }
        val warped = Mat()
        val covered = Mat()
        val ones = Mat(small.size(), CvType.CV_8U, Scalar(255.0))
        try {
            Imgproc.warpPerspective(ones, covered, hm, size, Imgproc.INTER_NEAREST)
            Core.bitwise_and(covered, reference.cardMask, covered)
            Imgproc.erode(covered, covered, Imgproc.getStructuringElement(Imgproc.MORPH_RECT, Size(15.0, 15.0)))
            if (Core.countNonZero(covered) < MIN_COVERED_PX) return -1.0
            small.convertTo(smallF, CvType.CV_32F)
            Imgproc.warpPerspective(smallF, warped, hm, size, Imgproc.INTER_AREA)
            Imgproc.GaussianBlur(warped, warped, Size(0.0, 0.0), 1.5)
            return correlation(warped, reference.smooth, covered)
        } finally {
            smallF.release(); hm.release(); warped.release(); covered.release(); ones.release()
        }
    }

    /** Pearson correlation of [a] and [b] where [mask] is set. */
    private fun correlation(a: Mat, b: Mat, mask: Mat): Double {
        val ma = org.opencv.core.MatOfDouble()
        val sa = org.opencv.core.MatOfDouble()
        val mb = org.opencv.core.MatOfDouble()
        val sb = org.opencv.core.MatOfDouble()
        val prod = Mat()
        try {
            Core.meanStdDev(a, ma, sa, mask)
            Core.meanStdDev(b, mb, sb, mask)
            val ca = Mat()
            val cb = Mat()
            Core.subtract(a, Scalar(ma.toArray()[0]), ca)
            Core.subtract(b, Scalar(mb.toArray()[0]), cb)
            Core.multiply(ca, cb, prod)
            ca.release(); cb.release()
            val cov = Core.mean(prod, mask).`val`[0]
            return cov / (sa.toArray()[0] * sb.toArray()[0] + 1e-6)
        } finally {
            listOf(ma, sa, mb, sb, prod).forEach { it.release() }
        }
    }

    private fun apply(m: DoubleArray, x: Double, y: Double): Point {
        val z = m[6] * x + m[7] * y + m[8]
        return Point((m[0] * x + m[1] * y + m[2]) / z, (m[3] * x + m[4] * y + m[5]) / z)
    }

    private fun multiply(a: DoubleArray, b: DoubleArray) = DoubleArray(9) { i ->
        val r = i / 3
        val c = i % 3
        a[r * 3] * b[c] + a[r * 3 + 1] * b[3 + c] + a[r * 3 + 2] * b[6 + c]
    }

    private fun invert(m: DoubleArray): DoubleArray {
        val det = m[0] * (m[4] * m[8] - m[5] * m[7]) - m[1] * (m[3] * m[8] - m[5] * m[6]) + m[2] * (m[3] * m[7] - m[4] * m[6])
        return doubleArrayOf(
            (m[4] * m[8] - m[5] * m[7]) / det, (m[2] * m[7] - m[1] * m[8]) / det, (m[1] * m[5] - m[2] * m[4]) / det,
            (m[5] * m[6] - m[3] * m[8]) / det, (m[0] * m[8] - m[2] * m[6]) / det, (m[2] * m[3] - m[0] * m[5]) / det,
            (m[3] * m[7] - m[4] * m[6]) / det, (m[1] * m[6] - m[0] * m[7]) / det, (m[0] * m[4] - m[1] * m[3]) / det,
        )
    }
}

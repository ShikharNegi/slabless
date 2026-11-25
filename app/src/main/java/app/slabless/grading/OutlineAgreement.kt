package app.slabless.grading

import kotlin.math.abs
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

/** How consistently the card's outline was found across the views centering was read from. */
data class OutlineCheck(
    /** Views whose print could be lined up with the others (the first view included). */
    val compared: Int,
    /** The largest group of those whose outlines agree within [OutlineAgreement.AGREE_MM]. */
    val agreeing: Int,
    /**
     * Per view given: how far its outline is from the group's (worst corner, mm), or null if its
     * print couldn't be lined up (then nothing is known about it).
     */
    val offsetsMm: List<Double?> = emptyList(),
) {
    val share: Double get() = if (compared == 0) 1.0 else agreeing.toDouble() / compared

    /** Views whose outline is clearly not the group's: their border readings are left out. */
    fun isOutlier(index: Int): Boolean = (offsetsMm.getOrNull(index) ?: 0.0) > OutlineAgreement.AGREE_MM

    /**
     * No clear majority of the views agree, so even the agreeing group may be the wrong one: the
     * surface has lines that look like a card edge. Too few views lined up to tell is not "unreliable".
     */
    val unreliable: Boolean get() = compared >= OutlineAgreement.MIN_COMPARED && share < OutlineAgreement.MIN_SHARE
}

/**
 * Checks whether the card's outline was found in the same place in every view. Each view is
 * flattened by its own outline, so if every outline were right the print would sit in exactly the
 * same place in all of them. Lining each view up with the first by its print (SIFT features matched
 * inside the card, 1 mm in from the edge, so the edge itself has no say) shows how far apart their
 * outlines were. On a plain surface outlines agree to a few tenths of a millimetre. On a wooden
 * table, the grain lines next to the card are taken for its edge in some frames and not in others,
 * so outlines jump by 3–7 mm and only a minority agree (card-videos12's back).
 *
 * Runs on half-size copies (5 px per mm): plenty of print detail, a quarter of the work.
 */
object OutlineAgreement {
    /** Outlines this close (worst corner) count as the same outline. Typical spread on a plain surface is 0.2–0.5 mm. */
    const val AGREE_MM = 1.0
    /** Fewer views lined up than this: can't tell (holo foil can look different in every frame). */
    const val MIN_COMPARED = 6
    /**
     * Below this share agreeing, the centering isn't trusted. On the wooden-table recordings the
     * worst holo fronts had 25–50% agreeing (half the frames on a grain line 3–9 mm out); plain
     * surfaces 92–100%; the back with a few grain-line frames 67%, cleaned up by leaving those out.
     */
    const val MIN_SHARE = 0.6

    private const val SCALE = 0.5
    private const val INSET_MM = 1.0
    /** Rounded corners: a square this big at each corner is left out (it holds table, not card). */
    private const val CORNER_MM = 3.5
    private const val FEATURES = 1500
    private const val RATIO = 0.75
    private const val MIN_INLIERS = 25
    private const val RANSAC_PX = 1.5
    /** An answer that moves the card further than this is a wrong match, not an outline error. */
    private const val MAX_OFFSET_MM = 20.0

    fun check(views: List<Mat>, margin: Int = CardGeometry.MARGIN_PX): OutlineCheck {
        if (views.size < 2) return OutlineCheck(views.size, views.size, List(views.size) { 0.0 })
        val pxPerMm = CardGeometry.PX_PER_MM * SCALE
        val m = margin * SCALE
        val cw = CardGeometry.WIDTH_PX * SCALE
        val ch = CardGeometry.HEIGHT_PX * SCALE
        val sift = SIFT.create(FEATURES)
        val matcher = DescriptorMatcher.create(DescriptorMatcher.BRUTEFORCE)
        val features = views.map { describe(it, sift, m, cw, ch, pxPerMm) }
        try {
            val ref = features[0]
            // Where the first view's card corners land in each other view, relative to that view's own
            // outline (all views share one layout): the gap between the two outlines.
            val corners = doubleArrayOf(m, m, m + cw, m, m + cw, m + ch, m, m + ch)
            val offsets = arrayOfNulls<DoubleArray>(views.size)
            offsets[0] = DoubleArray(8)
            for (i in 1 until features.size) {
                val h = homography(ref, features[i], matcher) ?: continue
                val d = project(h, corners).let { p -> DoubleArray(8) { (p[it] - corners[it]) / pxPerMm } }
                h.release()
                if (d.any { abs(it) > MAX_OFFSET_MM }) continue
                offsets[i] = d
            }
            fun gap(a: DoubleArray, b: DoubleArray) =
                (0 until 4).maxOf { k -> kotlin.math.hypot(a[2 * k] - b[2 * k], a[2 * k + 1] - b[2 * k + 1]) }
            val matched = offsets.filterNotNull()
            // The group: the view with most others within reach, ties going to the better-ranked
            // views (views come best first: sharpest, most clearly found outline).
            val groups = matched.map { a -> matched.indices.filter { j -> gap(a, matched[j]) <= AGREE_MM } }
            val best = groups.indices.maxWith(compareBy<Int> { groups[it].size }.thenByDescending { groups[it].sum() })
            val centre = matched[best]
            return OutlineCheck(matched.size, groups[best].size, offsets.map { d -> d?.let { gap(centre, it) } })
        } finally {
            features.forEach { it.release() }
        }
    }

    private class Features(val points: List<Point>, val descriptors: Mat) {
        fun release() = descriptors.release()
    }

    private fun describe(view: Mat, sift: SIFT, m: Double, cw: Double, ch: Double, pxPerMm: Double): Features {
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
            sift.detectAndCompute(small, mask, keypoints, descriptors)
            return Features(keypoints.toList().map { it.pt }, descriptors)
        } finally {
            gray.release(); small.release(); mask.release(); keypoints.release()
        }
    }

    /** Homography taking [a]'s print onto [b]'s, or null if too little of it matches. */
    private fun homography(a: Features, b: Features, matcher: DescriptorMatcher): Mat? {
        if (a.points.size < MIN_INLIERS || b.points.size < MIN_INLIERS) return null
        val knn = ArrayList<MatOfDMatch>()
        matcher.knnMatch(a.descriptors, b.descriptors, knn, 2)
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
            if (h.empty() || Core.countNonZero(inliers) < MIN_INLIERS) {
                h.release()
                return null
            }
            return h
        } finally {
            src.release(); dst.release(); inliers.release()
        }
    }

    private fun project(h: Mat, xy: DoubleArray): DoubleArray {
        val k = DoubleArray(9).also { h.get(0, 0, it) }
        return DoubleArray(xy.size).also { out ->
            for (i in xy.indices step 2) {
                val x = xy[i]
                val y = xy[i + 1]
                val z = k[6] * x + k[7] * y + k[8]
                out[i] = (k[0] * x + k[1] * y + k[2]) / z
                out[i + 1] = (k[3] * x + k[4] * y + k[5]) / z
            }
        }
    }
}

package app.slabless.grading

import kotlin.math.abs
import org.opencv.core.Mat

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
 * same place in all of them. Lining each view up with the first by its print ([PrintAlign]: SIFT features
 * matched inside the card, 1 mm in from the edge, so the edge itself has no say) shows how far apart their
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

    /** An answer that moves the card further than this is a wrong match, not an outline error. */
    private const val MAX_OFFSET_MM = 20.0

    fun check(views: List<Mat>, margin: Int = CardGeometry.MARGIN_PX): OutlineCheck {
        if (views.size < 2) return OutlineCheck(views.size, views.size, List(views.size) { 0.0 })
        val scale = PrintAlign.SCALE
        val pxPerMm = CardGeometry.PX_PER_MM * scale
        val m = margin * scale
        val cw = CardGeometry.WIDTH_PX * scale
        val ch = CardGeometry.HEIGHT_PX * scale
        val with = PrintAlign.Matcher()
        val features = views.map { PrintAlign.describe(it, with, margin) }
        try {
            val ref = features[0]
            // Where the first view's card corners land in each other view, relative to that view's own
            // outline (all views share one layout): the gap between the two outlines.
            val corners = doubleArrayOf(m, m, m + cw, m, m + cw, m + ch, m, m + ch)
            val offsets = arrayOfNulls<DoubleArray>(views.size)
            offsets[0] = DoubleArray(8)
            for (i in 1 until features.size) {
                val (h, _) = PrintAlign.homography(ref, features[i], with) ?: continue
                val d = DoubleArray(8)
                for (k in 0 until 4) {
                    val p = PrintAlign.project(h, corners[2 * k], corners[2 * k + 1])
                    d[2 * k] = (p.x - corners[2 * k]) / pxPerMm
                    d[2 * k + 1] = (p.y - corners[2 * k + 1]) / pxPerMm
                }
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
}

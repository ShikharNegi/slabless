package app.slabless.grading

import com.google.common.truth.Truth.assertThat
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.opencv.core.Core
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.MatOfPoint2f
import org.opencv.core.Point
import org.opencv.core.Scalar
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc

class OutlineAgreementTest {
    private lateinit var card: Mat
    private val views = ArrayList<Mat>()

    @Before
    fun setUp() {
        OpenCvTestSupport.load()
        card = SyntheticCard.foil(SyntheticCard.Borders(3.0, 3.0, 3.0, 3.0))
    }

    @After
    fun tearDown() {
        card.release()
        views.forEach { it.release() }
    }

    /**
     * A framed view (card + margin of table) as the app makes it, when the outline's corners were
     * off by [errorMm] (dx, dy per corner: top left, top right, bottom right, bottom left): the card
     * then sits that much the other way in the view.
     */
    private fun view(vararg errorMm: Double, of: Mat = card): Mat {
        val e = if (errorMm.isEmpty()) DoubleArray(8) else errorMm
        val m = CardGeometry.MARGIN_PX.toDouble()
        val w = CardGeometry.WIDTH_PX.toDouble()
        val h = CardGeometry.HEIGHT_PX.toDouble()
        val target = listOf(Point(m, m), Point(m + w, m), Point(m + w, m + h), Point(m, m + h))
            .mapIndexed { i, p -> Point(p.x - e[2 * i] * 10, p.y - e[2 * i + 1] * 10) }
        val src = MatOfPoint2f(Point(0.0, 0.0), Point(w, 0.0), Point(w, h), Point(0.0, h))
        val dst = MatOfPoint2f(*target.toTypedArray())
        val t = Imgproc.getPerspectiveTransform(src, dst)
        val out = Mat(CardGeometry.FRAMED_HEIGHT_PX, CardGeometry.FRAMED_WIDTH_PX, CvType.CV_8UC3)
        Core.randu(out, 90.0, 120.0) // wood-ish table
        Imgproc.warpPerspective(of, out, t, Size(out.width().toDouble(), out.height().toDouble()), Imgproc.INTER_LINEAR, Core.BORDER_TRANSPARENT)
        listOf(src, dst, t).forEach { it.release() }
        return out.also { views += it }
    }

    /** Small, realistic disagreement between correct outlines (a few tenths of a mm). */
    private fun jitter(seed: Int) = java.util.Random(seed.toLong()).let { r -> DoubleArray(8) { (r.nextDouble() - 0.5) * 0.6 } }

    /** The outline on a grain line [mm] below the card's bottom edge. */
    private fun grainBelow(mm: Double) = doubleArrayOf(0.0, 0.0, 0.0, 0.0, 0.0, mm, 0.0, mm)

    @Test
    fun `outlines found on a plain surface agree`() {
        val check = OutlineAgreement.check(List(8) { view(*jitter(it)) })
        assertThat(check.compared).isEqualTo(8)
        assertThat(check.agreeing).isEqualTo(8)
        assertThat(check.unreliable).isFalse()
        assertThat((0 until 8).none { check.isOutlier(it) }).isTrue()
        assertThat(check.offsetsMm.filterNotNull().max()).isLessThan(OutlineAgreement.AGREE_MM)
    }

    @Test
    fun `a few outlines on a grain line are left out, the rest is trusted`() {
        val v = List(6) { view(*jitter(it)) } + view(*grainBelow(6.0)) + view(*grainBelow(9.0))
        val check = OutlineAgreement.check(v)
        assertThat(check.compared).isEqualTo(8)
        assertThat(check.agreeing).isEqualTo(6)
        assertThat(check.unreliable).isFalse()
        assertThat(check.isOutlier(6)).isTrue()
        assertThat(check.isOutlier(7)).isTrue()
        assertThat(check.offsetsMm[7]!!).isWithin(0.3).of(9.0)
    }

    @Test
    fun `when most outlines disagree the centering isn't trusted`() {
        val v = List(3) { view(*jitter(it)) } + listOf(
            view(*grainBelow(4.0)),
            view(*grainBelow(7.0)),
            view(3.0, 0.0, 0.0, 0.0, 0.0, 0.0, 3.0, 0.0), // a line left of the card
            view(0.0, -5.0, 0.0, -5.0, 0.0, 0.0, 0.0, 0.0), // one above it
            view(0.0, 0.0, 2.5, 0.0, 2.5, 0.0, 0.0, 0.0),
        )
        val check = OutlineAgreement.check(v)
        assertThat(check.compared).isEqualTo(8)
        assertThat(check.agreeing).isEqualTo(3)
        assertThat(check.unreliable).isTrue()
    }

    @Test
    fun `a tie goes to the better-ranked views`() {
        // views come best first; half sit on the same grain line 8 mm out
        val v = (0 until 6).map { if (it % 2 == 0) view(*jitter(it)) else view(*grainBelow(8.0)) }
        val check = OutlineAgreement.check(v)
        assertThat(check.agreeing).isEqualTo(3)
        assertThat(check.isOutlier(0)).isFalse()
        assertThat(check.isOutlier(1)).isTrue()
        assertThat(check.unreliable).isTrue() // half and half: can't tell which half is right
    }

    @Test
    fun `views whose print can't be lined up don't count either way`() {
        // a different card: the same kind of layout, but other artwork and no "text" in the same places
        val other = SyntheticCard.flat(SyntheticCard.Borders(3.0, 3.0, 3.0, 3.0))
        try {
            val v = List(6) { view(*jitter(it)) } + view(of = other)
            val check = OutlineAgreement.check(v)
            assertThat(check.compared).isEqualTo(6)
            assertThat(check.offsetsMm[6]).isNull()
            assertThat(check.isOutlier(6)).isFalse()
        } finally {
            other.release()
        }
    }

    @Test
    fun `too few views lined up to tell is not unreliable`() {
        val check = OutlineAgreement.check(listOf(view(), view(*grainBelow(6.0)), view(*grainBelow(9.0))))
        assertThat(check.share).isLessThan(OutlineAgreement.MIN_SHARE)
        assertThat(check.unreliable).isFalse()
    }
}

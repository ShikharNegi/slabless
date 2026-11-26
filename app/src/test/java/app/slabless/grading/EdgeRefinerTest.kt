package app.slabless.grading

import com.google.common.truth.Truth.assertThat
import org.junit.BeforeClass
import org.junit.Test
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.Point
import org.opencv.core.Scalar
import org.opencv.imgproc.Imgproc

class EdgeRefinerTest {
    companion object {
        @BeforeClass @JvmStatic fun loadOpenCv() = OpenCvTestSupport.load()
        private const val M = CardGeometry.MARGIN_PX
        private val W = CardGeometry.WIDTH_PX
        private val H = CardGeometry.HEIGHT_PX
    }

    /** A flattened view with the card's edges [top] px further in than expected (others where expected). */
    private fun view(top: Int = 0, border: Scalar = Scalar(120.0, 40.0, 25.0), art: Scalar = Scalar(215.0, 170.0, 130.0), grainAt: Int? = null): Mat {
        val m = Mat(H + 2 * M, W + 2 * M, CvType.CV_8UC3, Scalar(110.0, 160.0, 200.0)) // light wood
        grainAt?.let { Imgproc.line(m, Point(0.0, it.toDouble()), Point((W + 2 * M).toDouble(), it.toDouble()), Scalar(70.0, 110.0, 150.0), 3) }
        Imgproc.rectangle(m, Point(M.toDouble(), (M + top).toDouble()), Point((M + W - 1).toDouble(), (M + H - 1).toDouble()), border, -1)
        Imgproc.rectangle(m, Point(M + 30.0, M + top + 30.0), Point(M + W - 31.0, M + H - 31.0), art, -1)
        return m
    }

    @Test
    fun `a correct outline is left alone`() {
        assertThat(EdgeRefiner.shifts(view(), M).significant).isFalse()
    }

    @Test
    fun `a line in the table taken for the top edge is corrected`() {
        // the real top edge is 1.7 mm in; a grain line runs where the edge was expected
        val s = EdgeRefiner.shifts(view(top = 17, grainAt = M), M)
        assertThat(s.top).isWithin(2.0).of(17.0)
        assertThat(s.left).isWithin(2.0).of(0.0)
        assertThat(s.significant).isTrue()
    }

    @Test
    fun `a light border with darker art inside isn't mistaken for the edge`() {
        // silver-ish border barely different from the wood, strong change at the art
        val s = EdgeRefiner.shifts(view(border = Scalar(150.0, 180.0, 205.0), art = Scalar(60.0, 30.0, 140.0)), M)
        assertThat(s.significant).isFalse()
    }

    /**
     * A red playmat with a stitched seam and black beyond its edge (card-videos22): the right side was found on the
     * mat's edge, [gap] px outside the card's real edge.
     */
    private fun onMatEdge(gap: Int, border: Scalar = Scalar(185.0, 180.0, 175.0)): Mat {
        val m = Mat(H + 2 * M, W + 2 * M, CvType.CV_8UC3, Scalar(40.0, 35.0, 190.0)) // red mat (BGR)
        Imgproc.rectangle(m, Point((M + W).toDouble(), 0.0), Point((W + 2 * M).toDouble(), (H + 2 * M).toDouble()), Scalar(10.0, 10.0, 12.0), -1)
        val seam = (M + W - 1 - 25).toDouble()
        Imgproc.line(m, Point(seam, 0.0), Point(seam, (H + 2 * M).toDouble()), Scalar(230.0, 230.0, 235.0), 6)
        val right = M + W - 1 - gap
        Imgproc.rectangle(m, Point(M.toDouble(), M.toDouble()), Point(right.toDouble(), (M + H - 1).toDouble()), border, -1)
        Imgproc.rectangle(m, Point(M + 25.0, M + 25.0), Point(right - 25.0, M + H - 26.0), Scalar(60.0, 200.0, 150.0), -1)
        return m
    }

    @Test
    fun `a side found on the mat's edge, with a seam inside it, is moved in to the card`() {
        val s = EdgeRefiner.shifts(onMatEdge(gap = 90), M)
        assertThat(s.right).isWithin(3.0).of(90.0)
        assertThat(s.left).isWithin(2.0).of(0.0)
        assertThat(s.top).isWithin(2.0).of(0.0)
    }

    @Test
    fun `a border the colour of the mat is never taken for mat`() {
        // the card's border is the mat's red: the art edge 2.5 mm in must not be taken for the card's edge
        val s = EdgeRefiner.shifts(onMatEdge(gap = 0, border = Scalar(40.0, 35.0, 190.0)), M)
        assertThat(s.significant).isFalse()
    }

    @Test
    fun `the corrected outline maps back onto the frame`() {
        val quad = CardQuad(Point(100.0, 100.0), Point(730.0, 100.0), Point(730.0, 980.0), Point(100.0, 980.0))
        val q = EdgeRefiner.adjust(quad, EdgeRefiner.Shifts(0.0, 17.0, 0.0, 0.0), M)
        assertThat(q.tl.y).isWithin(0.01).of(117.0)
        assertThat(q.bl.y).isWithin(0.01).of(980.0)
    }
}

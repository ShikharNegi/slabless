package app.slabless.scan

import app.slabless.grading.OpenCvTestSupport
import app.slabless.grading.SyntheticCard
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.opencv.core.Mat
import org.opencv.core.Point
import org.opencv.core.Scalar
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc

/** Synthetic cards only (no card art in the repo): a "reprint" is the same card with a yellow disc on its art. */
class StampCheckTest {
    private val borders = SyntheticCard.Borders(3.0, 3.0, 3.0, 3.0)

    @Before
    fun load() = OpenCvTestSupport.load()

    @Test
    fun `a stamp-sized yellow disc the original lacks is a stamp`() {
        val original = card()
        val result = check(withDisc(original, radiusMm = 4.0), original)
        assertNotNull(result)
        assertTrue("$result", result!!.stamp)
        assertEquals(52.0, result.xMm, 1.5)
        assertEquals(38.0, result.yMm, 1.5)
    }

    @Test
    fun `the original itself shows no stamp`() {
        val original = card()
        val result = check(original, original)
        assertNotNull(result)
        assertFalse("$result", result!!.stamp)
    }

    @Test
    fun `yellow the original's picture has too is not new`() {
        val original = withDisc(card(), radiusMm = 4.0)
        assertFalse(check(original, original)!!.stamp)
    }

    @Test
    fun `a yellow speck smaller than the stamp is not one`() {
        val original = card()
        assertFalse(check(withDisc(original, radiusMm = 2.0), original)!!.stamp)
    }

    @Test
    fun `another card doesn't line up`() {
        val frameCard = card()
        val other = SyntheticCard.flat(borders)
        assertNull(check(withDisc(frameCard, radiusMm = 4.0), other)?.takeIf { it.inliers >= StampCheck.MIN_INLIERS })
    }

    @Test
    fun `the camera's chroma planes give the frame's colour back`() {
        // a yellow and a blue patch through YCrCb at half-size chroma, as the camera hands them over
        val bgr = Mat(40, 40, org.opencv.core.CvType.CV_8UC3, Scalar(30.0, 210.0, 240.0))
        bgr.submat(0, 40, 20, 40).setTo(Scalar(200.0, 60.0, 20.0))
        val ycrcb = Mat().also { Imgproc.cvtColor(bgr, it, Imgproc.COLOR_BGR2YCrCb) }
        val planes = ArrayList<Mat>().also { org.opencv.core.Core.split(ycrcb, it) }
        fun bytes(m: Mat) = ByteArray(m.rows() * m.cols()).also { m.get(0, 0, it) }
        fun half(m: Mat) = Mat().also { Imgproc.resize(m, it, Size(20.0, 20.0), 0.0, 0.0, Imgproc.INTER_AREA) }
        val frame = GrayFrame(40, 40, bytes(planes[0]), u = bytes(half(planes[2])), v = bytes(half(planes[1])))
        val back = frame.toBgr()!!
        val yellow = back.get(20, 5)
        val blue = back.get(20, 35)
        assertEquals(240.0, yellow[2], 6.0); assertEquals(210.0, yellow[1], 6.0); assertEquals(30.0, yellow[0], 8.0)
        assertEquals(200.0, blue[0], 8.0); assertEquals(20.0, blue[2], 8.0)
        assertNull(GrayFrame(1, 1, ByteArray(1)).toBgr())
    }

    /** The foil test card with grey art: its usual green art (each channel random) is partly yellow-green already. */
    private fun card(): Mat = SyntheticCard.foil(borders).also {
        val art = it.submat(110, 490, 55, 575)
        val grey = Mat().also { g -> Imgproc.cvtColor(art, g, Imgproc.COLOR_BGR2GRAY) }
        Imgproc.cvtColor(grey, art, Imgproc.COLOR_GRAY2BGR)
        grey.release()
    }

    private fun check(card: Mat, original: Mat): StampCheck.Result? {
        val frame = SyntheticCard.photo(card)
        val gray = Mat().also { Imgproc.cvtColor(frame, it, Imgproc.COLOR_BGR2GRAY) }
        val features = PictureMatch.features(gray)
        // TCGdex's small pictures are ~245 px wide
        val picture = Mat().also { Imgproc.resize(original, it, Size(245.0, 342.0), 0.0, 0.0, Imgproc.INTER_AREA) }
        return StampCheck.check(frame, features, picture).also { features.release() }
    }

    /** The card (10 px/mm) with a saturated yellow disc on its art, at 52 × 38 mm. */
    private fun withDisc(card: Mat, radiusMm: Double): Mat = card.clone().also {
        Imgproc.circle(it, Point(520.0, 380.0), (radiusMm * 10).toInt(), Scalar(30.0, 210.0, 240.0), -1)
    }
}

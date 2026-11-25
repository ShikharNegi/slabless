package app.slabless.grading

import com.google.common.truth.Truth.assertThat
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.opencv.core.Core
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.Rect
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc

class CloseUpMatcherTest {
    private lateinit var card: Mat
    private lateinit var reference: CloseUpMatcher.Reference
    private val mats = ArrayList<Mat>()

    @Before
    fun setUp() {
        OpenCvTestSupport.load()
        card = SyntheticCard.foil(SyntheticCard.Borders(3.0, 3.0, 3.0, 3.0))
        // the side's saved picture: the card with 8 mm of table around it, 10 px per mm
        val picture = table(CardGeometry.FRAMED_HEIGHT_PX, CardGeometry.FRAMED_WIDTH_PX)
        card.copyTo(picture.submat(Rect(CardGeometry.MARGIN_PX, CardGeometry.MARGIN_PX, CardGeometry.WIDTH_PX, CardGeometry.HEIGHT_PX)))
        reference = CloseUpMatcher.Reference(picture)
    }

    @After
    fun tearDown() {
        reference.release()
        card.release()
        mats.forEach { it.release() }
    }

    private fun table(h: Int, w: Int) = Mat(h, w, CvType.CV_8UC3).also { Core.randu(it, 90.0, 130.0); mats += it }

    /**
     * A half-4K portrait close-up of [of]'s top-left corner: [pxPerMm] px per mm, turned by [degrees],
     * the corner at ([cx], [cy]).
     */
    private fun closeUp(of: Mat = card, pxPerMm: Double = 20.0, degrees: Double = 3.0, cx: Double = 250.0, cy: Double = 420.0): Mat {
        val frame = table(1920, 1080)
        val a = Math.toRadians(degrees)
        val k = pxPerMm / CardGeometry.PX_PER_MM
        val m = Mat(2, 3, CvType.CV_64F).apply { put(0, 0, k * cos(a), -k * sin(a), cx, k * sin(a), k * cos(a), cy) }
        Imgproc.warpAffine(of, frame, m, Size(1080.0, 1920.0), Imgproc.INTER_CUBIC, Core.BORDER_TRANSPARENT)
        m.release()
        return frame
    }

    @Test
    fun `finds where the close-up's corner is and its scale, from the print`() {
        val placement = checkNotNull(CloseUpMatcher.match(reference, closeUp(), CardCorner.TOP_LEFT))
        assertThat(placement.score).isAtLeast(CloseUpMatcher.MIN_SCORE)
        val (located, pxPerMm) = placement.located(CardCorner.TOP_LEFT)
        assertThat(located.fromPrint).isTrue()
        // within 0.2 mm of the true corner, scale within 2%
        assertThat(hypot(located.corner.x - 250.0, located.corner.y - 420.0) / 20.0).isLessThan(0.2)
        assertThat(pxPerMm).isWithin(0.4).of(20.0)
        assertThat(Math.toDegrees(kotlin.math.atan2(located.alongTop.y, located.alongTop.x))).isWithin(0.5).of(3.0)
        // a point well inside the card lands where it should
        val p = placement.frameAt(30.0, 40.0)
        val a = Math.toRadians(3.0)
        assertThat(hypot(p.x - (250 + 20 * (30 * cos(a) - 40 * sin(a))), p.y - (420 + 20 * (30 * sin(a) + 40 * cos(a)))) / 20).isLessThan(0.3)
    }

    @Test
    fun `another card's close-up is not placed on this one`() {
        val other = SyntheticCard.foil(SyntheticCard.Borders(5.0, 2.0, 6.0, 2.0)).also { mats += it }
        Core.flip(other, other, 1) // same kind of layout, different print
        assertThat(CloseUpMatcher.match(reference, closeUp(of = other), CardCorner.TOP_LEFT)).isNull()
    }
}

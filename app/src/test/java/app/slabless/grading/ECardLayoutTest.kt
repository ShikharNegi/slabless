package app.slabless.grading

import com.google.common.truth.Truth.assertThat
import kotlin.math.roundToInt
import org.junit.BeforeClass
import org.junit.Test
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.Scalar

/** Flattened fronts drawn for the e-Card layout tests (BGR, 10 px/mm, [CardGeometry.MARGIN_PX] of table around). */
object ECardPictures {
    private fun px(mm: Double) = (mm * CardGeometry.PX_PER_MM).roundToInt()

    /**
     * A yellow-bordered front with blue art inside borders [left]/[right]/[top]/[bottom] mm; with [strip], rows of
     * short dark dashes 1 mm apart in the left border, like the e-Reader strip.
     */
    fun front(left: Double = 6.6, right: Double = 2.2, top: Double = 2.0, bottom: Double = 5.4, strip: Boolean = true): Mat {
        val mg = CardGeometry.MARGIN_PX
        val m = Mat(CardGeometry.FRAMED_HEIGHT_PX, CardGeometry.FRAMED_WIDTH_PX, CvType.CV_8UC3, Scalar(60.0, 60.0, 60.0))
        m.submat(mg, mg + CardGeometry.HEIGHT_PX, mg, mg + CardGeometry.WIDTH_PX).setTo(Scalar(40.0, 200.0, 230.0))
        m.submat(mg + px(top), mg + CardGeometry.HEIGHT_PX - px(bottom), mg + px(left), mg + CardGeometry.WIDTH_PX - px(right))
            .setTo(Scalar(200.0, 120.0, 60.0))
        if (strip) {
            var y = 8.0
            while (y < 80.0) {
                m.submat(mg + px(y), mg + px(y + 0.4), mg + px(1.5), mg + px(left - 1.5)).setTo(Scalar(30.0, 110.0, 150.0))
                y += 1.0
            }
        }
        return m
    }
}

class ECardLayoutTest {
    companion object {
        @BeforeClass @JvmStatic
        fun load() = OpenCvTestSupport.load()
    }

    @Test
    fun `the tester's card is worked out against the template`() {
        val g = ECardLayout.allowFor(Centering(7.3, 3.2, 3.1, 6.5, 1.0))
        assertThat(g.leftRightPercent.roundToInt()).isEqualTo(48)
        assertThat(g.topBottomPercent.roundToInt()).isEqualTo(50)
        assertThat(GradeEstimator.centeringGrade(g, CardFace.FRONT)).isEqualTo(10)
    }

    @Test
    fun `a bottom read narrow (the dot band taken for the border's end) is left as it is`() {
        val c = Centering(6.7, 2.2, 2.0, 2.3, 1.0)
        val g = ECardLayout.allowFor(c)
        assertThat(g.leftRightPercent.roundToInt()).isEqualTo(50)
        assertThat(g.topMm to g.bottomMm).isEqualTo(c.topMm to c.bottomMm)
    }

    @Test
    fun `only a left border clearly wider than the right leans like one`() {
        assertThat(ECardLayout.leansLikeOne(Centering(6.6, 2.2, 2.0, 5.4, 1.0))).isTrue()
        assertThat(ECardLayout.leansLikeOne(Centering(2.5, 2.4, 2.5, 2.3, 1.0))).isFalse()
        // trainer layouts of the era: right border as wide as the left
        assertThat(ECardLayout.leansLikeOne(Centering(6.0, 5.8, 2.0, 5.4, 1.0))).isFalse()
        // the right border wider: not this layout
        assertThat(ECardLayout.leansLikeOne(Centering(2.2, 6.6, 2.0, 5.4, 1.0))).isFalse()
    }

    @Test
    fun `the strip is found in the left border, and a plain border with the same lean isn't taken for one`() {
        val c = Centering(6.6, 2.2, 2.0, 5.4, 1.0)
        val withStrip = ECardPictures.front()
        val plain = ECardPictures.front(strip = false)
        assertThat(ECardLayout.stripScore(withStrip, c)).isAtLeast(ECardLayout.STRIP_MIN)
        assertThat(ECardLayout.detect(withStrip, c)).isTrue()
        assertThat(ECardLayout.stripScore(plain, c)).isLessThan(ECardLayout.STRIP_MIN)
        assertThat(ECardLayout.detect(plain, c)).isFalse()
        // a usual front, evenly cut: not looked at for a strip at all
        assertThat(ECardLayout.detect(ECardPictures.front(2.5, 2.5, 2.5, 2.5, strip = false), Centering(2.5, 2.5, 2.5, 2.5, 1.0))).isFalse()
        withStrip.release()
        plain.release()
    }

    @Test
    fun `a flat or repeating profile scores as expected`() {
        assertThat(ECardLayout.periodicity(DoubleArray(200) { 5.0 }, 4, 25, 30)).isEqualTo(0.0)
        val dashes = DoubleArray(400) { if (it % 10 < 4) 0.0 else 100.0 }
        assertThat(ECardLayout.periodicity(dashes, 4, 25, 30)).isGreaterThan(0.8)
    }
}

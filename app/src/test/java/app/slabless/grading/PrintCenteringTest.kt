package app.slabless.grading

import com.google.common.truth.Truth.assertThat
import org.junit.Before
import org.junit.Test
import org.opencv.core.Core
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.Scalar
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc

class PrintCenteringTest {
    @Before fun setUp() = OpenCvTestSupport.load()

    @Test
    fun `borders come from where the official picture's frame ends and where the card's edge is seen`() {
        val (official, view) = PrintPictures.make()
        val c = PrintCentering.measure(official, view, List(6) { { view.clone() } })!!.centering
        assertThat(c.leftMm).isWithin(0.15).of(2.9)
        assertThat(c.rightMm).isWithin(0.15).of(1.9)
        assertThat(c.topMm).isWithin(0.15).of(2.0)
        assertThat(c.bottomMm).isWithin(0.15).of(2.8)
        // too few views to be sure, and a card lying upside down
        assertThat(PrintCentering.measure(official, view, List(2) { { view.clone() } })).isNull()
        Core.rotate(view, view, Core.ROTATE_180)
        val turned = PrintCentering.measure(official, view, List(6) { { view.clone() } })!!
        assertThat(turned.centering.leftMm).isWithin(0.15).of(1.9)
        assertThat(turned.lines.outerLeft).isWithin(1.5).of(CardGeometry.MARGIN_PX.toDouble())
    }

    @Test
    fun `a picture without an even frame isn't used`() {
        val noise = Mat(825, 600, CvType.CV_8UC3)
        Core.randu(noise, 0.0, 255.0)
        assertThat(PrintCentering.frame(noise)).isNull()
    }
}

/** A card's official picture (an even 2.4 mm border) and a framed view of a copy cut 0.5 mm / 0.4 mm off. */
object PrintPictures {
    fun make(): Pair<Mat, Mat> {
        val border = Scalar(130.0, 130.0, 130.0)
        val foil = SyntheticCard.foil(SyntheticCard.Borders(0.0, 0.0, 0.0, 0.0))
        val face = foil.submat(0, CardGeometry.HEIGHT_PX - 48, 0, CardGeometry.WIDTH_PX - 48).clone()
        val print = Mat()
        Core.copyMakeBorder(face, print, 24, 24, 24, 24, Core.BORDER_CONSTANT, border)
        val card = Mat()
        Core.copyMakeBorder(face, card, 20, 28, 29, 19, Core.BORDER_CONSTANT, border)
        val view = Mat()
        val m = CardGeometry.MARGIN_PX
        Core.copyMakeBorder(card, view, m, m, m, m, Core.BORDER_CONSTANT, Scalar(40.0, 35.0, 30.0))
        val official = Mat()
        Imgproc.resize(print, official, Size(600.0, 838.0), 0.0, 0.0, Imgproc.INTER_AREA)
        return official to view
    }
}

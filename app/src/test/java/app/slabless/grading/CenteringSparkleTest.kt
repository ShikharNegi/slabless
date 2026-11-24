package app.slabless.grading

import com.google.common.truth.Truth.assertThat
import kotlin.random.Random
import org.junit.Before
import org.junit.Test
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.Point
import org.opencv.core.Rect
import org.opencv.core.Scalar
import org.opencv.imgproc.Imgproc

/** Holo "sparkle" borders: dark with bright specks up to ~1 mm, which once ended the border early. */
class CenteringSparkleTest {
    @Before fun load() = OpenCvTestSupport.load()

    private fun card(leftMm: Double, rightMm: Double, topMm: Double, bottomMm: Double, seed: Int): Mat {
        val w = CardGeometry.WIDTH_PX
        val h = CardGeometry.HEIGHT_PX
        val m = Mat(h, w, CvType.CV_8UC3, Scalar(70.0, 55.0, 50.0)) // dark bluish-grey border (BGR)
        val r = Random(seed)
        repeat(2500) {
            val c = r.nextInt(150, 255).toDouble()
            Imgproc.circle(m, Point(r.nextDouble() * w, r.nextDouble() * h), r.nextInt(2, 6), Scalar(c, c, c + 0.0), -1)
        }
        val px = CardGeometry.PX_PER_MM
        val face = Rect((leftMm * px).toInt(), (topMm * px).toInt(), (w - (leftMm + rightMm) * px).toInt(), (h - (topMm + bottomMm) * px).toInt())
        m.submat(face).setTo(Scalar(80.0, 185.0, 215.0)) // yellow face
        return m
    }

    @Test
    fun `a sparkly border is measured to the face, not to the first speck`() {
        for (seed in 1..3) {
            val m = card(3.0, 2.0, 2.0, 2.4, seed)
            val c = CenteringMeasurer.measure(m)
            m.release()
            assertThat(c.leftMm).isWithin(0.25).of(3.0)
            assertThat(c.rightMm).isWithin(0.25).of(2.0)
            assertThat(c.topMm).isWithin(0.25).of(2.0)
            assertThat(c.bottomMm).isWithin(0.25).of(2.4)
            assertThat(c.leftRightPercent).isWithin(3.0).of(60.0)
        }
    }
}

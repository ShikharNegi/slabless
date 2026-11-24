package app.slabless.grading

import com.google.common.truth.Truth.assertThat
import java.util.Random
import org.junit.BeforeClass
import org.junit.Test
import org.opencv.core.Core
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.Point
import org.opencv.core.Rect
import org.opencv.core.Scalar
import org.opencv.imgproc.Imgproc

class GlareRemoverTest {
    companion object {
        @BeforeClass @JvmStatic fun loadOpenCv() = OpenCvTestSupport.load()
        private const val W = 400
        private const val H = 560
    }

    /** A printed-looking card: coloured panels and rows of fine "text" lines, shifted by (dx, dy). */
    private fun card(dx: Double, dy: Double): Mat {
        val m = Mat(H, W, CvType.CV_8UC3, Scalar(60.0, 120.0, 200.0))
        Imgproc.rectangle(m, Point(30 + dx, 40 + dy), Point(370 + dx, 260 + dy), Scalar(180.0, 90.0, 40.0), -1)
        Imgproc.circle(m, Point(200 + dx, 150 + dy), 70, Scalar(40.0, 200.0, 230.0), -1)
        val rng = Random(1)
        for (row in 0 until 12) {
            val y = 300 + row * 18 + dy
            var x = 40.0 + dx
            while (x < 360) {
                val len = 8 + rng.nextInt(20)
                Imgproc.line(m, Point(x, y), Point(x + len, y), Scalar(20.0, 20.0, 20.0), 2)
                x += len + 6
            }
        }
        return m
    }

    private fun withGlare(m: Mat, cx: Int, cy: Int): Mat {
        val g = m.clone()
        val spot = Mat(H, W, CvType.CV_8UC3, Scalar(0.0, 0.0, 0.0))
        Imgproc.circle(spot, Point(cx.toDouble(), cy.toDouble()), 45, Scalar(200.0, 200.0, 200.0), -1)
        Imgproc.GaussianBlur(spot, spot, org.opencv.core.Size(0.0, 0.0), 12.0)
        Core.add(g, spot, g)
        spot.release()
        return g
    }

    private fun meanDiff(a: Mat, b: Mat, r: Rect): Double {
        val d = Mat()
        Core.absdiff(Mat(a, r), Mat(b, r), d)
        val s = Core.mean(d)
        d.release()
        return (s.`val`[0] + s.`val`[1] + s.`val`[2]) / 3
    }

    @Test
    fun `glare on the sharpest frame is filled in from the others, and the rest stays as it was`() {
        val clean = card(0.0, 0.0)
        val reference = withGlare(clean, 200, 330) // glare over the text rows
        val spots = listOf(80 to 120, 320 to 470, 90 to 460, 300 to 100, 200 to 520, 330 to 300)
        val shifts = listOf(1.5 to -1.0, -2.0 to 1.0, 0.5 to 2.0, -1.0 to -1.5, 2.0 to 0.5, -0.5 to 1.5)
        val others = spots.zip(shifts).map { (spot, shift) -> withGlare(card(shift.first, shift.second), spot.first, spot.second) }

        val out = GlareRemover.remove(reference, others)
        val glared = Rect(170, 300, 60, 60)
        assertThat(meanDiff(reference, clean, glared)).isGreaterThan(60.0) // there was glare
        assertThat(meanDiff(out, clean, glared)).isLessThan(15.0) // now it's gone
        // far from the glare: the reference's own (sharp) pixels, untouched
        val far = Rect(20, 20, 100, 80)
        assertThat(meanDiff(out, reference, far)).isLessThan(0.01)
    }

    @Test
    fun `too few frames leaves the picture as it is`() {
        val ref = withGlare(card(0.0, 0.0), 200, 330)
        val out = GlareRemover.remove(ref, listOf(card(1.0, 0.0)))
        assertThat(meanDiff(out, ref, Rect(0, 0, W, H))).isLessThan(0.01)
    }
}

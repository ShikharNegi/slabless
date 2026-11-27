package app.slabless.grading

import com.google.common.truth.Truth.assertThat
import java.util.Random
import org.junit.BeforeClass
import org.junit.Test
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.Point
import org.opencv.core.Scalar
import org.opencv.imgproc.Imgproc

/**
 * Synthetic flattened corner close-ups as in [FlawMapperTest] (30 px/mm, corner at 2 mm): table, a dark
 * 3 mm border, lighter art and per-frame grain, with a fold line or look-alikes drawn in.
 */
class CreaseFinderTest {
    companion object {
        @BeforeClass @JvmStatic fun loadOpenCv() = OpenCvTestSupport.load()
        private const val S = 30.0
        private const val SIZE = (24 * S).toInt()
    }

    private fun mm(v: Double) = (2 + v) * S

    private fun frames(count: Int = 12, draw: (Mat, Int, Random) -> Unit = { _, _, _ -> }): List<Mat> {
        val rng = Random(11)
        return List(count) { i ->
            val m = Mat(SIZE, SIZE, CvType.CV_8UC3, Scalar(70.0, 120.0, 160.0))
            Imgproc.rectangle(m, Point(mm(0.0), mm(0.0)), Point(SIZE.toDouble(), SIZE.toDouble()), Scalar(120.0, 40.0, 25.0), -1)
            Imgproc.rectangle(m, Point(mm(3.0), mm(3.0)), Point(SIZE.toDouble(), SIZE.toDouble()), Scalar(215.0, 170.0, 130.0), -1)
            draw(m, i, rng)
            val data = ByteArray(SIZE * SIZE * 3).also { m.get(0, 0, it) }
            for (p in 0 until SIZE * SIZE) {
                val noise = rng.nextInt(25) - 12
                for (c in 0..2) data[p * 3 + c] = ((data[p * 3 + c].toInt() and 0xff) + noise).coerceIn(0, 255).toByte()
            }
            m.put(0, 0, data)
            m
        }
    }

    /**
     * A fold from the top edge 9 mm along, running down and back toward the side edge, seen in every frame
     * (frames a pixel apart): thin and faint, like the real ones (a fold catches some light, it isn't drawn).
     */
    private fun fold(m: Mat, i: Int) {
        val dx = (i % 5) - 2.0
        val shade = 85.0 + 5 * (i % 4)
        Imgproc.line(m, Point(mm(9.0) + dx, mm(0.0)), Point(mm(9.0) - 8 * S + dx, mm(0.0) + 14 * S), Scalar(shade, shade, shade), 1)
    }

    @Test
    fun `a fold line crossing the border is found where it crosses`() {
        val marks = CreaseFinder.find(frames { m, i, _ -> fold(m, i) })
        val crease = marks.single()
        assertThat(crease.kind).isEqualTo(MarkKind.CREASE)
        assertThat(crease.xMm).isWithin(0.8).of(8.0)
        assertThat(crease.yMm).isWithin(0.1).of(0.3)
        assertThat(crease.contrast).isAtLeast(50.0)
    }

    @Test
    fun `the same fold crossing the side border is found there`() {
        val marks = CreaseFinder.find(frames { m, i, _ ->
            Imgproc.line(m, Point(mm(0.0), mm(12.0) + (i % 5) - 2), Point(mm(10.0), mm(4.0)), Scalar(90.0, 90.0, 90.0), 1)
        })
        val crease = marks.single()
        assertThat(crease.xMm).isWithin(0.1).of(0.3)
        assertThat(crease.yMm).isWithin(1.0).of(10.5)
    }

    @Test
    fun `a clean border has none`() {
        assertThat(CreaseFinder.find(frames())).isEmpty()
    }

    @Test
    fun `printing that starts inside the border isn't a fold`() {
        val marks = CreaseFinder.find(frames { m, _, _ ->
            Imgproc.line(m, Point(mm(12.0), mm(1.5)), Point(mm(10.0), mm(6.0)), Scalar(230.0, 230.0, 230.0), 3)
        })
        assertThat(marks).isEmpty()
    }

    @Test
    fun `a scratch seen in only a few frames isn't a fold`() {
        val marks = CreaseFinder.find(frames { m, i, _ -> if (i < 3) fold(m, i) })
        assertThat(marks).isEmpty()
    }

    @Test
    fun `a busy streaky texture gives random lines everywhere, not a fold`() {
        val marks = CreaseFinder.find(frames { m, _, rng ->
            repeat(500) {
                val x = mm(0.0) + rng.nextDouble() * (SIZE - mm(0.0))
                val y = mm(0.0) + rng.nextDouble() * 3 * S
                Imgproc.line(m, Point(x, y), Point(x - 0.7 * S, y + 0.8 * S), Scalar(200.0, 200.0, 220.0), 2)
            }
        })
        assertThat(marks).isEmpty()
    }

    @Test
    fun `the close-up flaw check reports the fold as a crease`() {
        val map = FlawMapper.map(frames { m, i, _ -> fold(m, i) })
        assertThat(map.marks.map { it.kind }).contains(MarkKind.CREASE)
    }
}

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
 * Synthetic flattened corner close-ups (30 px/mm, card corner at 2 mm, 24 × 24 mm view): table,
 * a dark 3 mm border and lighter art, with per-frame surface grain.
 */
class FlawMapperTest {
    companion object {
        @BeforeClass @JvmStatic fun loadOpenCv() = OpenCvTestSupport.load()
        private const val S = 30.0
        private const val SIZE = (24 * S).toInt()
    }

    private fun mm(v: Double) = (2 + v) * S

    private fun frame(rng: Random, draw: (Mat, Int) -> Unit = { _, _ -> }, index: Int = 0, glare: Boolean = false): Mat {
        val m = Mat(SIZE, SIZE, CvType.CV_8UC3, Scalar(70.0, 120.0, 160.0)) // table (BGR)
        Imgproc.rectangle(m, Point(mm(0.0), mm(0.0)), Point(SIZE.toDouble(), SIZE.toDouble()), Scalar(120.0, 40.0, 25.0), -1) // border
        Imgproc.rectangle(m, Point(mm(3.0), mm(3.0)), Point(SIZE.toDouble(), SIZE.toDouble()), Scalar(215.0, 170.0, 130.0), -1) // art
        if (glare) Imgproc.circle(m, Point(mm(1.5), mm(15.0)), (4 * S).toInt(), Scalar(225.0, 215.0, 210.0), -1)
        draw(m, index)
        // grain: small random speckles, stronger under the glare (where the torch lights the surface)
        val data = ByteArray(SIZE * SIZE * 3).also { m.get(0, 0, it) }
        for (y in 0 until SIZE) for (x in 0 until SIZE) {
            val i = (y * SIZE + x) * 3
            val bright = (data[i].toInt() and 0xff) > 200 && (data[i + 2].toInt() and 0xff) > 200
            val amp = if (bright) 40 else 6
            val noise = rng.nextInt(2 * amp + 1) - amp
            for (c in 0..2) data[i + c] = ((data[i + c].toInt() and 0xff) + noise).coerceIn(0, 255).toByte()
        }
        m.put(0, 0, data)
        return m
    }

    private fun frames(count: Int = 12, glare: Boolean = false, draw: (Mat, Int) -> Unit = { _, _ -> }): List<Mat> {
        val rng = Random(7)
        return List(count) { frame(rng, draw, it, glare) }
    }

    @Test
    fun `a clean border has no marks`() {
        val map = FlawMapper.map(frames())
        assertThat(map.marks).isEmpty()
        assertThat(map.uncheckedFraction).isWithin(0.01).of(0.0)
    }

    @Test
    fun `a chip at the corner shows in every frame`() {
        val map = FlawMapper.map(frames { m, _ ->
            Imgproc.rectangle(m, Point(mm(0.0), mm(0.0)), Point(mm(1.6), mm(1.4)), Scalar(235.0, 235.0, 235.0), -1)
        })
        val chip = map.marks.single()
        assertThat(chip.kind).isEqualTo(MarkKind.PERSISTENT)
        assertThat(chip.xMm).isLessThan(1.0)
        assertThat(chip.yMm).isLessThan(1.0)
    }

    @Test
    fun `a scratch that catches the light at some angles is an angle mark`() {
        val map = FlawMapper.map(frames { m, i ->
            if (i % 3 == 0) Imgproc.line(m, Point(mm(0.4), mm(10.0)), Point(mm(1.4), mm(14.5)), Scalar(200.0, 200.0, 200.0), 2)
        })
        val scratch = map.marks.single()
        assertThat(scratch.kind).isEqualTo(MarkKind.ANGLE)
        assertThat(scratch.yMm).isWithin(1.0).of(10.0)
        assertThat(scratch.lengthMm).isAtLeast(3.0)
    }

    @Test
    fun `a bright line along the cut edge is not damage`() {
        val map = FlawMapper.map(frames { m, _ ->
            Imgproc.line(m, Point(mm(0.4), mm(5.0)), Point(mm(0.4), mm(20.0)), Scalar(190.0, 190.0, 190.0), 3)
        })
        assertThat(map.marks).isEmpty()
    }

    @Test
    fun `glare is left out, not reported as marks`() {
        val map = FlawMapper.map(frames(glare = true))
        assertThat(map.marks.filter { it.yMm in 9.0..21.0 }).isEmpty()
        assertThat(map.uncheckedFraction).isGreaterThan(0.05)
    }

    @Test
    fun `a chip is still found next to glare`() {
        val map = FlawMapper.map(frames(glare = true) { m, _ ->
            Imgproc.rectangle(m, Point(mm(0.0), mm(0.0)), Point(mm(1.6), mm(1.4)), Scalar(235.0, 235.0, 235.0), -1)
        })
        assertThat(map.marks.map { it.xMm < 1.0 && it.yMm < 1.0 }).contains(true)
    }

    @Test
    fun `a printed line in the border is not damage, a scratch along it that catches the light is`() {
        val print = FlawMapper.map(frames { m, _ ->
            Imgproc.line(m, Point(mm(1.4), mm(8.0)), Point(mm(1.4), mm(14.0)), Scalar(200.0, 200.0, 200.0), 2)
        })
        assertThat(print.marks).isEmpty()
        val scratch = FlawMapper.map(frames { m, i ->
            if (i % 3 == 0) Imgproc.line(m, Point(mm(1.4), mm(8.0)), Point(mm(1.4), mm(14.0)), Scalar(200.0, 200.0, 200.0), 2)
        })
        assertThat(scratch.marks.single().kind).isEqualTo(MarkKind.ANGLE)
    }

    @Test
    fun `the rim of a clean rounded corner catching the light is not damage`() {
        val map = FlawMapper.map(frames { m, _ ->
            // rounded corner (3 mm): table outside the curve, a thin bright rim just inside it
            Imgproc.rectangle(m, Point(mm(0.0), mm(0.0)), Point(mm(3.0), mm(3.0)), Scalar(70.0, 120.0, 160.0), -1)
            Imgproc.circle(m, Point(mm(3.0), mm(3.0)), (3 * S).toInt(), Scalar(120.0, 40.0, 25.0), -1)
            Imgproc.ellipse(m, Point(mm(3.0), mm(3.0)), org.opencv.core.Size(2.8 * S, 2.8 * S), 0.0, 180.0, 270.0, Scalar(210.0, 210.0, 210.0), 3)
        })
        assertThat(map.marks).isEmpty()
    }
}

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

    private fun frame(rng: Random, draw: (Mat, Int) -> Unit = { _, _ -> }, index: Int = 0, glare: Boolean = false, soft: Boolean = false): Mat {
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
        // a flattened 4K frame is a little soft
        if (soft) Imgproc.GaussianBlur(m, m, org.opencv.core.Size(0.0, 0.0), 1.2)
        return m
    }

    private fun frames(count: Int = 12, glare: Boolean = false, soft: Boolean = false, draw: (Mat, Int) -> Unit = { _, _ -> }): List<Mat> {
        val rng = Random(7)
        return List(count) { frame(rng, draw, it, glare, soft) }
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
    fun `holo foil flashing colour as it turns is not a scratch`() {
        // the same light-catching streak, but lit up green like a holo pattern (card-videos12's border)
        val map = FlawMapper.map(frames { m, i ->
            if (i % 3 == 0) Imgproc.line(m, Point(mm(0.4), mm(10.0)), Point(mm(1.4), mm(14.5)), Scalar(60.0, 230.0, 90.0), 2)
        })
        assertThat(map.marks).isEmpty()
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
    fun `a line of text in a foil border that shines at some tilts is print, not a scratch`() {
        // the copyright line on a silver border (video3): the print always shows, and gets much brighter when the
        // torch catches the foil; the scratch in the test above (same place, same flash) doesn't show steadily
        val text = FlawMapper.map(frames { m, i ->
            val level = if (i % 3 == 0) 250.0 else 170.0
            Imgproc.line(m, Point(mm(1.4), mm(8.0)), Point(mm(1.4), mm(14.0)), Scalar(level, level, level), 2)
        })
        assertThat(text.marks).isEmpty()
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

    /** Rounds the card's corner off with a 3.5 mm radius: [table] shows outside the curve. */
    private fun roundCorner(m: Mat, table: Scalar, shift: Double = 0.0) {
        val r = 3.5
        val outside = Mat(m.size(), CvType.CV_8UC1, Scalar(0.0))
        Imgproc.rectangle(outside, Point(mm(shift), mm(shift)), Point(mm(r), mm(r)), Scalar(255.0), -1)
        Imgproc.circle(outside, Point(mm(r + shift), mm(r + shift)), (r * S).toInt(), Scalar(0.0), -1)
        m.setTo(table, outside)
        outside.release()
    }

    /** A red mat with a pebbled surface (dense small highlights, the same in every frame), rounded corner. */
    private fun redMat(m: Mat, i: Int) {
        val red = Scalar(40.0, 40.0, 200.0)
        // lined-up frames wobble by a few pixels: the corner isn't in exactly the same place
        val shift = ((i % 3) - 1) * 0.1
        Imgproc.rectangle(m, Point(0.0, 0.0), Point(SIZE.toDouble(), mm(shift)), red, -1)
        Imgproc.rectangle(m, Point(0.0, 0.0), Point(mm(shift), SIZE.toDouble()), red, -1)
        roundCorner(m, red, shift)
        val table = Mat()
        org.opencv.core.Core.inRange(m, red, red, table)
        val pebbles = Mat(m.size(), CvType.CV_8UC1, Scalar(0.0))
        val rng = Random(3)
        repeat(9000) { Imgproc.circle(pebbles, Point(rng.nextInt(SIZE).toDouble(), rng.nextInt(SIZE).toDouble()), 2, Scalar(255.0), -1) }
        org.opencv.core.Core.bitwise_and(pebbles, table, pebbles)
        m.setTo(Scalar(110.0, 120.0, 255.0), pebbles)
        listOf(table, pebbles).forEach { it.release() }
    }

    @Test
    fun `a table brighter than the border, showing at the rounded corner, is not a mark`() {
        // a pebbled red mat is brighter than a dark-blue border: the square band's corner holds some of it
        val map = FlawMapper.map(frames { m, i -> redMat(m, i) })
        assertThat(map.marks).isEmpty()
    }

    @Test
    fun `a fleck on the corner's curve beside glare is a corner mark, not grain`() {
        // card-videos16: a white fleck on the rounded corner, 2 mm along the bottom edge, with the
        // torch's glare on the border next to it; it used to be dropped as a small speck beside glare
        val map = FlawMapper.map(frames { m, _ ->
            roundCorner(m, Scalar(70.0, 120.0, 160.0))
            Imgproc.circle(m, Point(mm(6.5), mm(1.5)), (2.5 * S).toInt(), Scalar(225.0, 215.0, 210.0), -1)
            Imgproc.ellipse(m, Point(mm(2.9), mm(1.5)), org.opencv.core.Size(0.6 * S, 0.45 * S), 20.0, 0.0, 360.0, Scalar(235.0, 235.0, 235.0), -1)
        })
        val fleck = map.marks.single { it.xMm < 3.5 && it.yMm < 3.5 }
        assertThat(fleck.kind).isEqualTo(MarkKind.PERSISTENT)
        assertThat(fleck.xMm).isGreaterThan(1.5)
    }

    @Test
    fun `whitening on a worn corner past the ideal curve is still found`() {
        val map = FlawMapper.map(frames { m, i ->
            redMat(m, i)
            // a bent, whitened tip sticking out past the curve
            Imgproc.ellipse(m, Point(mm(1.1), mm(1.1)), org.opencv.core.Size(1.1 * S, 0.5 * S), -45.0, 0.0, 360.0, Scalar(235.0, 235.0, 235.0), -1)
        })
        val mark = map.marks.single()
        assertThat(mark.xMm).isLessThan(1.5)
        assertThat(mark.yMm).isLessThan(1.5)
    }

    private val lightTable = Scalar(190.0, 190.0, 190.0) // below 200: the frames add glare grain above that
    /** Whitening: an even light grey-white (below 200, so the frames add no glare grain to it). */
    private val worn = Scalar(198.0, 198.0, 198.0)

    @Test
    fun `a corner worn white is found whole, not just its rim`() {
        // A patch of whitening wider than the fine top-hat (0.5 mm) used to give only specks along its rim, and a
        // white corner on a real card read as clean. On a light table, where the table beside it is as light.
        val map = FlawMapper.map(frames(soft = true) { m, _ ->
            roundCorner(m, lightTable)
            Imgproc.ellipse(m, Point(mm(3.5), mm(3.5)), org.opencv.core.Size(3.3 * S, 3.3 * S), 0.0, 190.0, 260.0, worn, (0.9 * S).toInt())
        })
        val mark = map.marks.single()
        assertThat(mark.kind).isEqualTo(MarkKind.PERSISTENT)
        assertThat(mark.xMm).isLessThan(1.0)
        assertThat(mark.yMm).isLessThan(1.0)
        assertThat(mark.areaMm2).isGreaterThan(1.5)
    }

    @Test
    fun `a wide white chip on the edge is found whole`() {
        val map = FlawMapper.map(frames(soft = true) { m, _ ->
            roundCorner(m, lightTable)
            Imgproc.circle(m, Point(mm(0.6), mm(7.0)), S.toInt(), worn, -1)
        })
        val chip = map.marks.single()
        assertThat(chip.xMm).isLessThan(0.6)
        assertThat(chip.yMm).isWithin(0.5).of(6.0)
        assertThat(chip.areaMm2).isGreaterThan(2.0)
    }

    @Test
    fun `edge whitening 0_7 mm deep and 6 mm long is found whole`() {
        val map = FlawMapper.map(frames(soft = true) { m, _ ->
            roundCorner(m, lightTable)
            Imgproc.rectangle(m, Point(mm(5.0), mm(0.0)), Point(mm(11.0), mm(0.7)), worn, -1)
        })
        val strip = map.marks.single()
        assertThat(strip.yMm).isLessThan(0.6)
        assertThat(strip.widthMm).isGreaterThan(5.0)
        assertThat(strip.areaMm2).isGreaterThan(2.5)
    }

    @Test
    fun `a white fleck just in from the rounded corner's curve is found`() {
        // v5 back, bottom left: 0.4 mm in from the curve, but more than 0.6 mm from both straight edges
        val map = FlawMapper.map(frames(soft = true) { m, _ ->
            roundCorner(m, lightTable)
            Imgproc.ellipse(m, Point(mm(1.4), mm(1.4)), org.opencv.core.Size(0.6 * S, 0.4 * S), 45.0, 0.0, 360.0, worn, -1)
        })
        val fleck = map.marks.single()
        assertThat(fleck.xMm).isLessThan(2.0)
        assertThat(fleck.yMm).isLessThan(2.0)
    }

    @Test
    fun `a small white fleck just inside the rounded corner is found`() {
        // video6 back, bottom left: ~0.2 mm², 0.1-0.9 mm in from the curve, so it lies on the rim
        val map = FlawMapper.map(frames(soft = true) { m, _ ->
            roundCorner(m, lightTable)
            Imgproc.ellipse(m, Point(mm(2.0), mm(1.0)), org.opencv.core.Size(0.3 * S, 0.12 * S), -31.0, 0.0, 360.0, Scalar(255.0, 255.0, 255.0), -1)
        })
        val fleck = map.marks.single()
        assertThat(fleck.areaMm2).isLessThan(0.25)
        assertThat(GradeEstimator.cornerGrade(GradeEstimator.severity(fleck))).isEqualTo(9)
    }

    @Test
    fun `a light printed shape inside the border is not whitening`() {
        // a label's light end in the border (video4): steady, wide, but away from the cut edge
        val map = FlawMapper.map(frames(soft = true) { m, _ ->
            roundCorner(m, lightTable)
            Imgproc.circle(m, Point(mm(1.8), mm(8.0)), (0.6 * S).toInt(), worn, -1)
        })
        assertThat(map.marks.filter { it.kind == MarkKind.PERSISTENT }).isEmpty()
    }

    @Test
    fun `a clean corner on a light table has no marks`() {
        assertThat(FlawMapper.map(frames(soft = true) { m, _ -> roundCorner(m, lightTable) }).marks).isEmpty()
    }

    @Test
    fun `the border next to where the close-up has no picture is not a mark`() {
        // frames end at different heights (the close-up didn't reach further): black below, with the
        // thin bright seam lined-up frames get along their edge
        val map = FlawMapper.map(frames { m, i ->
            val end = mm(16.0 + (i % 4) * 0.3)
            Imgproc.rectangle(m, Point(0.0, end), Point(SIZE.toDouble(), SIZE.toDouble()), Scalar(0.0, 0.0, 0.0), -1)
            Imgproc.line(m, Point(0.0, end - 2), Point(SIZE.toDouble(), end - 2), Scalar(200.0, 200.0, 200.0), 2)
        })
        assertThat(map.marks).isEmpty()
    }
}


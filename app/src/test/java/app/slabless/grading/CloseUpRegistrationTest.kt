package app.slabless.grading

import com.google.common.truth.Truth.assertThat
import java.util.Random
import kotlin.math.cos
import kotlin.math.sin
import org.junit.BeforeClass
import org.junit.Test
import org.opencv.core.Core
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.Point

class CloseUpRegistrationTest {
    companion object {
        @BeforeClass @JvmStatic fun loadOpenCv() = OpenCvTestSupport.load()
        private val TABLE = intArrayOf(70, 120, 160) // BGR, light wood
        private val BORDER = intArrayOf(120, 40, 25) // dark blue
        private val ART = intArrayOf(215, 170, 130)
        /** Beyond the table's own edge: a grey floor. */
        private val FLOOR = intArrayOf(125, 128, 130)
        private val STRIPE = intArrayOf(40, 35, 60)
    }

    /**
     * A 1080 × 1920 close-up of a card's top-left corner (half of 4K): [pxPerMm] px per mm,
     * corner at (260, 330), turned by [degrees], 3 mm border, grainy table with streaks.
     */
    private fun topLeftCloseUp(
        pxPerMm: Double = 24.0, degrees: Double = 2.0, streaks: Int = 0, floorAbove: ((Int) -> Double)? = null,
        /** A dark stripe in the table (a blanket's), this many mm above the card's top edge, 2 mm wide. */
        stripeAboveMm: Double? = null,
    ): Mat {
        val w = 1080
        val h = 1920
        val a = Math.toRadians(degrees)
        val rng = Random(3)
        val data = ByteArray(w * h * 3)
        for (y in 0 until h) for (x in 0 until w) {
            // card coordinates in mm
            val dx = x - 260.0
            val dy = y - 330.0
            val u = (dx * cos(a) + dy * sin(a)) / pxPerMm
            val v = (-dx * sin(a) + dy * cos(a)) / pxPerMm
            val r = 3.0 // rounded corner radius
            val inCard = u >= 0 && v >= 0 && u <= 63 && v <= 88 &&
                !(u < r && v < r && (r - u) * (r - u) + (r - v) * (r - v) > r * r)
            val base = when {
                !inCard && floorAbove != null && y < floorAbove(x) -> FLOOR
                !inCard && stripeAboveMm != null && v in -(stripeAboveMm + 2)..-stripeAboveMm -> STRIPE
                !inCard -> TABLE
                u < 3.0 || v < 3.0 -> BORDER
                else -> ART
            }
            // wood grain: thin streaks, plus optional strong dark bands running across the table
            val band = if (!inCard && streaks > 0 && (y + x / 40) % 37 < 6) -streaks else 0
            val grain = rng.nextInt(13) - 6 + (if (!inCard && (y / 7) % 5 == 0) 10 else 0) + band
            val i = (y * w + x) * 3
            for (c in 0..2) data[i + c] = (base[c] + grain).coerceIn(0, 255).toByte()
        }
        return Mat(h, w, CvType.CV_8UC3).apply { put(0, 0, data) }
    }

    private fun colourAt(m: Mat, xMm: Double, yMm: Double): IntArray {
        val s = CloseUpRegistration.PX_PER_MM
        val c = CloseUpRegistration.CORNER_MM
        // average a 0.3 mm square to smooth the grain
        val sum = IntArray(3)
        var n = 0
        for (dy in -4..4) for (dx in -4..4) {
            val p = m.get(((c + yMm) * s).toInt() + dy, ((c + xMm) * s).toInt() + dx)
            for (j in 0..2) sum[j] += p[j].toInt()
            n++
        }
        return IntArray(3) { sum[it] / n }
    }

    private fun near(a: IntArray, b: IntArray) = (0..2).all { kotlin.math.abs(a[it] - b[it]) <= 25 }

    private fun assertLinedUp(flat: Mat?) {
        checkNotNull(flat)
        // table just outside each edge, border just inside, art past 3 mm
        assertThat(near(colourAt(flat, -0.8, 15.0), TABLE)).isTrue()
        assertThat(near(colourAt(flat, 0.5, 15.0), BORDER)).isTrue()
        assertThat(near(colourAt(flat, 2.5, 15.0), BORDER)).isTrue()
        assertThat(near(colourAt(flat, 3.6, 15.0), ART)).isTrue()
        assertThat(near(colourAt(flat, 15.0, -0.8), TABLE)).isTrue()
        assertThat(near(colourAt(flat, 15.0, 0.5), BORDER)).isTrue()
        assertThat(near(colourAt(flat, 15.0, 2.5), BORDER)).isTrue()
        assertThat(near(colourAt(flat, 15.0, 3.6), ART)).isTrue()
        // the scale holds well away from the corner too
        assertThat(near(colourAt(flat, 2.5, 35.0), BORDER)).isTrue()
        assertThat(near(colourAt(flat, 3.6, 35.0), ART)).isTrue()
    }

    @Test
    fun `a turned corner is flattened with the corner at the standard spot`() {
        val f = topLeftCloseUp()
        assertLinedUp(CloseUpRegistration.lineUp(listOf(f, f), CardCorner.TOP_LEFT, 3.0, 3.0).firstOrNull())
    }

    @Test
    fun `every corner comes out mirrored into the same view`() {
        val src = topLeftCloseUp(pxPerMm = 26.0, degrees = -1.5)
        for ((corner, flip) in listOf(CardCorner.TOP_RIGHT to 1, CardCorner.BOTTOM_LEFT to 0, CardCorner.BOTTOM_RIGHT to -1)) {
            val mirrored = Mat()
            Core.flip(src, mirrored, flip)
            assertLinedUp(CloseUpRegistration.lineUp(listOf(mirrored, mirrored), corner, 3.0, 3.0).firstOrNull())
        }
    }

    @Test
    fun `strong wood grain along the top edge doesn't tilt the edge it finds`() {
        val f = topLeftCloseUp(streaks = 45)
        val loc = CloseUpRegistration.locate(f, CardCorner.TOP_LEFT)!!
        // the card is turned by 2°: the top edge runs at 2°, not along the grain
        assertThat(Math.toDegrees(kotlin.math.atan2(loc.alongTop.y, loc.alongTop.x))).isWithin(0.7).of(2.0)
        assertLinedUp(CloseUpRegistration.lineUp(listOf(f, f), CardCorner.TOP_LEFT, 3.0, 3.0).firstOrNull())
    }

    @Test
    fun `one scale for the whole close-up, ignoring readings it can't be`() {
        val loc = CloseUpRegistration.Located(Point(0.0, 0.0), Point(1.0, 0.0), Point(0.0, 1.0))
        fun m(a: Double, d: Double) = CloseUpRegistration.Measured(loc, a, d)
        // glare made one border look half as wide in some frames; holo print doubled another once
        val readings = listOf(m(62.0, 60.0), m(29.0, 61.0), m(63.0, 60.0), m(158.0, 61.0), m(Double.NaN, 60.0))
        assertThat(CloseUpRegistration.scale(readings)).isWithin(1.0).of(61.0)
        assertThat(CloseUpRegistration.scale(listOf(m(Double.NaN, 20.0)))).isNull()
    }

    @Test
    fun `filmed a little further away (about 30 px per mm) still gives a scale, and the print's scale stands in for missing borders`() {
        val loc = CloseUpRegistration.Located(Point(0.0, 0.0), Point(1.0, 0.0), Point(0.0, 1.0))
        fun m(a: Double, d: Double, print: Double = Double.NaN) = CloseUpRegistration.Measured(loc, a, d, printPxPerMm = print)
        // video1 front: borders read 29–36 px/mm and all were thrown out below the old floor of 35
        assertThat(CloseUpRegistration.scale(listOf(m(30.0, 30.4), m(31.2, 30.0), m(29.6, 30.4)))).isWithin(0.5).of(30.4)
        // a silver border read in no frame: the print match's scales
        val noBorders = listOf(m(Double.NaN, Double.NaN, 32.4), m(Double.NaN, 33.0, 32.8), m(Double.NaN, Double.NaN, 33.1), m(Double.NaN, Double.NaN, 33.3))
        assertThat(CloseUpRegistration.scale(noBorders)).isWithin(0.5).of(33.1)
        // border readings win when there are enough
        assertThat(CloseUpRegistration.scale(listOf(m(36.0, 36.0, 30.0), m(36.0, 36.0, 30.0)))).isWithin(0.1).of(36.0)
    }

    @Test
    fun `frames placed by the print are kept wherever the rocking phone put the corner`() {
        fun at(x: Double, y: Double, byPrint: Boolean) = CloseUpRegistration.Measured(
            CloseUpRegistration.Located(Point(x, y), Point(1.0, 0.0), Point(0.0, 1.0), hintGapMm = if (byPrint) 0.1 else Double.NaN),
            36.0, 36.0,
        )
        // video1 back top-left: the corner moved ~15% of the frame while the close-up tilted each way
        val frames = listOf(at(394.0, 1057.0, true), at(900.0, 1224.0, true), at(399.0, 1709.0, true), at(620.0, 1338.0, true), at(1500.0, 300.0, false), null)
        val kept = CloseUpRegistration.agreeing(frames)
        assertThat(kept.take(4).all { it != null }).isTrue()
        assertThat(kept[4]).isNull() // no print match: edges alone can't be checked against a moving phone
        // without the print, frames still have to agree with each other
        val noPrint = listOf(at(394.0, 1057.0, false), at(400.0, 1060.0, false), at(398.0, 1050.0, false), at(900.0, 1700.0, false))
        assertThat(CloseUpRegistration.agreeing(noPrint).count { it != null }).isEqualTo(3)
    }

    @Test
    fun `no card, no result`() {
        val table = Mat(1920, 1080, CvType.CV_8UC3, org.opencv.core.Scalar(70.0, 120.0, 160.0))
        assertThat(CloseUpRegistration.lineUp(listOf(table, table), CardCorner.TOP_LEFT, 3.0, 3.0)).isEmpty()
    }

    @Test
    fun `the table's own edge near the card is not taken for the card's edge`() {
        // the card lies near the table's edge: beyond it, the darker floor, at an angle to the card
        val f = topLeftCloseUp(floorAbove = { x -> 120 + x * 0.14 })
        assertLinedUp(CloseUpRegistration.lineUp(listOf(f, f), CardCorner.TOP_LEFT, 3.0, 3.0).firstOrNull())
    }

    /** Where the print match would put this generator's corner (turned by [degrees], 24 px per mm). */
    private fun printHint(degrees: Double = 2.0, offsetMm: Double = 0.0): Pair<CloseUpRegistration.Located, Double> {
        val a = Math.toRadians(degrees)
        val along = org.opencv.core.Point(cos(a), sin(a))
        val down = org.opencv.core.Point(-sin(a), cos(a))
        val c = org.opencv.core.Point(260.0 + offsetMm * 24 * along.x, 330.0 + offsetMm * 24 * along.y)
        return CloseUpRegistration.Located(c, along, down, fromPrint = true) to 24.0
    }

    @Test
    fun `a stripe in the table that looks like an edge is passed over when the print says where the card is`() {
        val f = topLeftCloseUp(stripeAboveMm = 3.0)
        val found = checkNotNull(CloseUpRegistration.locate(f, CardCorner.TOP_LEFT, printHint()))
        assertThat(found.fromPrint).isFalse() // the card's own edges, found near the print's corner
        assertThat(kotlin.math.hypot(found.corner.x - 260, found.corner.y - 330)).isLessThan(0.3 * 24)
        val m = checkNotNull(CloseUpRegistration.measure(f, CardCorner.TOP_LEFT, 3.0, 3.0, printHint()))
        assertLinedUp(CloseUpRegistration.flatten(f, m.located, 24.0 * 2))
    }

    @Test
    fun `with no edge near the print's corner the print's placement is used`() {
        // the print says the corner is 5 mm along from where the edges cross: no edge pair fits
        val found = checkNotNull(CloseUpRegistration.locate(topLeftCloseUp(), CardCorner.TOP_LEFT, printHint(offsetMm = 5.0)))
        assertThat(found.fromPrint).isTrue()
        assertThat(found.corner.x).isWithin(1.0).of(260.0 + 5 * 24 * cos(Math.toRadians(2.0)))
    }
}

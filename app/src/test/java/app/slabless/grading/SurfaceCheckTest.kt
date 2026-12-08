package app.slabless.grading

import com.google.common.truth.Truth.assertThat
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.exp
import kotlin.math.hypot
import org.junit.Before
import org.junit.Test
import org.opencv.core.Core
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.Point
import org.opencv.core.Scalar
import org.opencv.imgproc.Imgproc

class SurfaceCheckTest {
    @Before fun setUp() = OpenCvTestSupport.load()

    private val m = CardGeometry.MARGIN_PX.toDouble()
    private fun px(mm: Double) = m + mm * CardGeometry.PX_PER_MM

    /** The dent: a short line that only shows beside the torch's bright spot. */
    private val dentFrom = Point(20.0, 60.0)
    private val dentTo = Point(32.0, 57.0)

    /**
     * A card lined up in [count] views: cream face, a printed name bar, art block and rows of "words",
     * a printed hairline (the same in every view), a bright torch spot sweeping across, per-view noise,
     * and (if [dent]) a line that darkens only in the views where the spot passes next to it.
     */
    private fun views(
        count: Int,
        dent: Boolean,
        softStripes: Boolean = false,
        from: Point = dentFrom,
        to: Point = dentTo,
        glareFrom: Point = Point(10.0, 30.0),
        glareTo: Point = Point(55.0, 70.0),
        glarePeak: Double = 90.0,
    ): List<Mat> {
        val rng = java.util.Random(11)
        val base = Mat(CardGeometry.FRAMED_HEIGHT_PX, CardGeometry.FRAMED_WIDTH_PX, CvType.CV_8UC3, Scalar(40.0, 40.0, 45.0))
        Imgproc.rectangle(base, Point(px(0.0), px(0.0)), Point(px(63.0) - 1, px(88.0) - 1), Scalar(120.0, 125.0, 130.0), -1) // border
        Imgproc.rectangle(base, Point(px(3.0), px(3.0)), Point(px(60.0) - 1, px(85.0) - 1), Scalar(205.0, 218.0, 228.0), -1) // face
        Imgproc.rectangle(base, Point(px(6.0), px(5.0)), Point(px(40.0), px(8.0)), Scalar(50.0, 50.0, 60.0), -1) // name
        Imgproc.rectangle(base, Point(px(6.0), px(11.0)), Point(px(57.0), px(45.0)), Scalar(60.0, 120.0, 80.0), -1) // art
        var y = 66.0
        while (y < 80.0) {
            var x = 7.0
            while (x < 52.0) {
                val len = 2.0 + rng.nextInt(6)
                Imgproc.rectangle(base, Point(px(x), px(y)), Point(px(minOf(x + len, 56.0)), px(y + 1.4)), Scalar(50.0, 50.0, 60.0), -1)
                x += len + 1.2
            }
            y += 2.6
        }
        Imgproc.line(base, Point(px(40.0), px(52.0)), Point(px(52.0), px(54.0)), Scalar(150.0, 160.0, 170.0), 1) // printed hairline
        if (softStripes) {
            // soft-edged printed bands, like the mottled swirls on a card back: their edges count as print,
            // but aren't strong enough to be left out altogether
            val ink = Mat.zeros(base.size(), CvType.CV_8UC3)
            var sy = 47.0
            while (sy < 58.0) {
                Imgproc.rectangle(ink, Point(px(20.0), px(sy)), Point(px(36.0), px(sy + 1.5)), Scalar(40.0, 40.0, 40.0), -1)
                sy += 3.0
            }
            Imgproc.GaussianBlur(ink, ink, org.opencv.core.Size(0.0, 0.0), 1.5)
            Core.subtract(base, ink, base)
            ink.release()
        }
        val out = ArrayList<Mat>()
        for (i in 0 until count) {
            val f = Mat()
            base.convertTo(f, CvType.CV_32FC3)
            // the torch's bright spot: sweeps down the card and across the text box
            val t = i / (count - 1.0)
            val gx = glareFrom.x + (glareTo.x - glareFrom.x) * t
            val gy = glareFrom.y + (glareTo.y - glareFrom.y) * t
            val glow = Mat(f.rows(), f.cols(), CvType.CV_32F, Scalar(0.0))
            Imgproc.circle(glow, Point(px(gx), px(gy)), 1, Scalar(1.0), -1)
            Imgproc.GaussianBlur(glow, glow, org.opencv.core.Size(0.0, 0.0), 60.0)
            Core.normalize(glow, glow, 0.0, glarePeak, Core.NORM_MINMAX)
            val glow3 = Mat()
            Core.merge(listOf(glow, glow, glow), glow3)
            Core.add(f, glow3, f)
            if (dent) {
                val cx = (from.x + to.x) / 2
                val cy = (from.y + to.y) / 2
                val d = hypot(gx - cx, gy - cy)
                val show = 45.0 * exp(-(d / 7.0) * (d / 7.0))
                if (show > 1) Imgproc.line(f, Point(px(from.x), px(from.y)), Point(px(to.x), px(to.y)), Scalar(-show, -show, -show), 2)
            }
            val noise = Mat(f.size(), f.type())
            Core.randn(noise, 0.0, 2.0)
            Core.add(f, noise, f)
            val v = Mat()
            f.convertTo(v, CvType.CV_8UC3)
            out += v
            listOf(f, glow, glow3, noise).forEach { it.release() }
        }
        base.release()
        return out
    }

    private fun run(dent: Boolean, softStripes: Boolean = false, from: Point = dentFrom, to: Point = dentTo): SurfaceResult {
        val frames = views(24, dent, softStripes, from, to)
        val picture = frames[0].clone()
        try {
            return SurfaceCheck.check(frames, picture)!!
        } finally {
            frames.forEach { it.release() }
            picture.release()
        }
    }

    @Test
    fun `a line that shows only beside the moving glare is found, at its place and angle`() {
        val r = run(dent = true)
        try {
            val mark = r.marks.first()
            val cx = (dentFrom.x + dentTo.x) / 2
            val cy = (dentFrom.y + dentTo.y) / 2
            assertThat(hypot(mark.xMm - cx, mark.yMm - cy)).isLessThan(4.0)
            val angle = (Math.toDegrees(atan2(dentTo.y - dentFrom.y, dentTo.x - dentFrom.x)) + 180) % 180
            val diff = abs(mark.angleDeg - angle).let { minOf(it, 180 - it) }
            assertThat(diff).isAtMost(20.0)
            assertThat(mark.frames).isAtLeast(3)
            assertThat(r.framesChecked).isEqualTo(24)
            // the user is shown the views it showed in best
            assertThat(r.crops.first()).isNotEmpty()
            assertThat(r.crops.first().first().cols()).isEqualTo(SurfaceCheck.CROP_PX)
        } finally {
            r.release()
        }
    }

    @Test
    fun `print, a printed hairline and print washed out by the glare are not marks`() {
        val r = run(dent = false)
        try {
            assertThat(r.marks).isEmpty()
        } finally {
            r.release()
        }
    }

    @Test
    fun `the border and printed parts aren't checked, the plain face is`() {
        val r = run(dent = false)
        try {
            fun unchecked(xMm: Int, yMm: Int) = r.unchecked[yMm * SurfaceResult.GRID_W + xMm]
            assertThat(unchecked(1, 40)).isTrue() // border
            assertThat(unchecked(30, 3)).isTrue() // edge zone
            assertThat(unchecked(30, 6)).isFalse() // inside the name bar: flat print can hold a mark too
            assertThat(unchecked(30, 58)).isFalse() // plain face between the art and the text
        } finally {
            r.release()
        }
    }

    @Test
    fun `a line crossing soft print is found`() {
        val from = Point(28.0, 46.0)
        val to = Point(31.0, 56.0)
        val r = run(dent = true, softStripes = true, from = from, to = to)
        try {
            val mark = r.marks.firstOrNull { hypot(it.xMm - 29.5, it.yMm - 51.0) < 4.0 }
            assertThat(mark).isNotNull()
            val angle = Math.toDegrees(atan2(to.y - from.y, to.x - from.x))
            assertThat(abs(mark!!.angleDeg - angle).let { minOf(it, 180 - it) }).isAtMost(20.0)
        } finally {
            r.release()
        }
    }

    @Test
    fun `soft print is checked, a line running along its edge isn't taken for a mark`() {
        // what wash-out and line-up residue look like: a line that comes and goes right on a printed edge
        val r = run(dent = true, softStripes = true, from = Point(22.0, 50.0), to = Point(34.0, 50.0))
        try {
            assertThat(r.marks.filter { hypot(it.xMm - 28.0, it.yMm - 50.0) < 4.0 }).isEmpty()
            assertThat(r.unchecked[51 * SurfaceResult.GRID_W + 28]).isFalse() // between the bands' edges
        } finally {
            r.release()
        }
    }

    @Test
    fun `soft print alone is not a mark`() {
        val r = run(dent = false, softStripes = true)
        try {
            assertThat(r.marks).isEmpty()
        } finally {
            r.release()
        }
    }

    @Test
    fun `a line beside the checked area's outer edge, parallel to the card's edge, isn't a mark`() {
        // what the border's inner edge leaves as the light moves past it (the S24 backs, Dec 8)
        val frames = views(24, dent = true, from = Point(5.4, 50.0), to = Point(5.4, 60.0), glareFrom = Point(11.0, 15.0), glareTo = Point(11.0, 95.0), glarePeak = 30.0)
        try {
            fun found(t: SurfaceCheck.Tuning) = SurfaceCheck.check(frames, frames[0], t)!!.let { r ->
                r.marks.any { hypot(it.xMm - 5.4, it.yMm - 55.0) < 3.0 }.also { r.release() }
            }
            assertThat(found(SurfaceCheck.Tuning(edgeParallelMm = 0.0))).isTrue() // it does show
            assertThat(found(SurfaceCheck.Tuning())).isFalse()
        } finally {
            frames.forEach { it.release() }
        }
    }

    @Test
    fun `too few views, no check`() {
        val frames = views(5, dent = false)
        try {
            assertThat(SurfaceCheck.check(frames, frames[0])).isNull()
        } finally {
            frames.forEach { it.release() }
        }
    }
}

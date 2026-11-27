package app.slabless.grading

import com.google.common.truth.Truth.assertThat
import org.junit.Before
import org.junit.BeforeClass
import org.junit.Test
import org.opencv.core.Mat
import org.opencv.core.Point
import org.opencv.imgproc.Imgproc

/** Runs on the plain JVM with desktop OpenCV; synthetic cards have known measurements. */
class GradingPipelineTest {

    companion object {
        @BeforeClass @JvmStatic fun loadOpenCv() = OpenCvTestSupport.load()
    }

    /** Synthetic pictures use OpenCV's random noise: the same noise every run, whatever ran before. */
    @Before fun seedNoise() = org.opencv.core.Core.setRNGSeed(42)

    private val offCentre = SyntheticCard.Borders(left = 3.6, right = 2.4, top = 3.2, bottom = 2.8)

    @Test
    fun `detects the card corners within a few pixels`() {
        val photo = SyntheticCard.photo(SyntheticCard.flat(offCentre))
        val quad = CardDetector.detect(photo)!!
        quad.corners.zip(SyntheticCard.defaultCorners).forEach { (found, truth) ->
            assertThat(CardDetector.dist(found, truth)).isLessThan(4.0)
        }
        photo.release()
    }

    @Test
    fun `finds the card on a busy patterned playmat`() {
        val photo = SyntheticCard.photo(SyntheticCard.flat(offCentre), patterned = true)
        val quad = CardDetector.detect(photo)!!
        quad.corners.zip(SyntheticCard.defaultCorners).forEach { (found, truth) ->
            assertThat(CardDetector.dist(found, truth)).isLessThan(5.0)
        }
        val c = CenteringMeasurer.measure(CardWarper.warp(photo, quad))
        assertThat(c.leftMm).isWithin(0.4).of(3.6)
        assertThat(c.bottomMm).isWithin(0.4).of(2.8)
        photo.release()
    }

    @Test
    fun `finds a white-bordered card on a playmat at a steeper angle`() {
        val corners = SyntheticCard.projected(28.0, -15.0, -12.0)
        val flat = SyntheticCard.flat(offCentre, border = org.opencv.core.Scalar(225.0, 230.0, 232.0))
        val photo = SyntheticCard.photo(flat, corners = corners, patterned = true, blur = 0.8)
        val quad = CardDetector.detect(photo)!!
        quad.corners.zip(corners).forEach { (found, truth) -> assertThat(CardDetector.dist(found, truth)).isLessThan(6.0) }
        photo.release()
    }

    @Test
    fun `recovers the real card ratio from tilted views`() {
        val center = Point(800.0, 600.0)
        for ((tx, ty, turn) in listOf(Triple(0.0, 0.0, 0.0), Triple(20.0, 0.0, 5.0), Triple(-15.0, 18.0, -10.0), Triple(25.0, -20.0, 30.0))) {
            val c = SyntheticCard.projected(tx, ty, turn)
            val q = CardDetector.order(c)
            assertThat(CardDetector.trueAspect(q, center, 1600.0)!!).isWithin(0.02).of(CardGeometry.ASPECT)
            assertThat(CardDetector.cardShaped(q, center, 1600.0)).isTrue()
        }
    }

    @Test
    fun `a shape mixing the outer edge with the printed inner frame is not a card`() {
        // Outer left/right edges (63 mm) but the inner frame's top/bottom (88 - 2 × 3.5 mm).
        val outer = SyntheticCard.projected(10.0, 5.0, 0.0)
        val shrink = 3.5 / CardGeometry.HEIGHT_MM
        fun lerp(a: Point, b: Point, t: Double) = Point(a.x + (b.x - a.x) * t, a.y + (b.y - a.y) * t)
        val mixed = listOf(lerp(outer[0], outer[3], shrink), lerp(outer[1], outer[2], shrink), lerp(outer[2], outer[1], shrink), lerp(outer[3], outer[0], shrink))
        assertThat(CardDetector.cardShaped(CardDetector.order(mixed), Point(800.0, 600.0), 1600.0)).isFalse()
    }

    @Test
    fun `finds the outer edge when glare hides it and the inner frame is stronger`() {
        val corners = SyntheticCard.projected(12.0, -8.0, 4.0)
        // The inner frame is a strong straight edge; the outer edge is partly lost in glare.
        val flat = SyntheticCard.flat(offCentre, border = org.opencv.core.Scalar(120.0, 170.0, 200.0))
        val photo = SyntheticCard.photo(flat, corners = corners, patterned = true)
        // Glare over most of the top and bottom edges.
        val top = Point((corners[0].x + corners[1].x) / 2, (corners[0].y + corners[1].y) / 2)
        val bottom = Point((corners[2].x + corners[3].x) / 2, (corners[2].y + corners[3].y) / 2)
        SyntheticCard.glare(photo, listOf(top, bottom), org.opencv.core.Size(120.0, 30.0))
        val quad = CardDetector.detect(photo)!!
        quad.corners.zip(corners).forEach { (found, truth) -> assertThat(CardDetector.dist(found, truth)).isLessThan(6.0) }
        val c = CenteringMeasurer.measure(CardWarper.warp(photo, quad))
        assertThat(c.leftMm).isWithin(0.5).of(3.6)
        assertThat(c.rightMm).isWithin(0.5).of(2.4)
        photo.release(); flat.release()
    }

    @Test
    fun `finds the edge of a foil card above its name bar, not the art window`() {
        val borders = SyntheticCard.Borders(3.0, 2.6, 3.4, 2.8)
        val flat = SyntheticCard.foil(borders)
        for ((i, view) in listOf(Triple(10.0, -6.0, 2.0), Triple(-14.0, 8.0, -5.0), Triple(4.0, 15.0, 12.0)).withIndex()) {
            val corners = SyntheticCard.projected(view.first, view.second, view.third)
            val photo = SyntheticCard.photo(flat, corners = corners, patterned = i == 1, blur = 0.8)
            // Torch glare over the top edge.
            SyntheticCard.glare(photo, listOf(Point((corners[0].x + corners[1].x) / 2, (corners[0].y + corners[1].y) / 2)), org.opencv.core.Size(90.0, 25.0))
            val quad = CardDetector.detect(photo)!!
            quad.corners.zip(corners).forEach { (found, truth) -> assertThat(CardDetector.dist(found, truth)).isLessThan(7.0) }
            photo.release()
        }
        flat.release()
    }

    @Test
    fun `finds a dark blue card back on a dark playmat, not its lighter centre`() {
        val borders = SyntheticCard.Borders(5.4, 5.0, 8.8, 7.2)
        val flat = SyntheticCard.back(borders)
        for (view in listOf(Triple(8.0, -5.0, 2.0), Triple(-12.0, 10.0, -6.0))) {
            val corners = SyntheticCard.projected(view.first, view.second, view.third)
            val photo = SyntheticCard.photo(flat, corners = corners, hexMat = true, blur = 0.8)
            val quad = CardDetector.detect(photo)!!
            quad.corners.zip(corners).forEach { (found, truth) -> assertThat(CardDetector.dist(found, truth)).isLessThan(7.0) }
            val c = CenteringMeasurer.measure(CardWarper.warp(photo, quad))
            assertThat(c.leftMm).isWithin(0.5).of(5.4)
            assertThat(c.topMm).isWithin(0.5).of(8.8)
            photo.release()
        }
        flat.release()
    }

    @Test
    fun `finds a busy full-art card with streaky holo art all over its face`() {
        // a full-art holo card: bright lines all over its face (the real failure, card-videos25, also needed the
        // pebbled mat: checked on the recordings, see CardDetector.maskCandidates)
        val flat = SyntheticCard.flat(offCentre)
        val rng = java.util.Random(3)
        repeat(1500) {
            val p = Point(rng.nextDouble() * flat.width(), rng.nextDouble() * flat.height())
            // holo streaks: mostly one slant, which then outweighs the card's own sides among the lines
            val a = if (it % 4 == 0) rng.nextDouble() * Math.PI else Math.toRadians(35 + rng.nextGaussian() * 4)
            val len = 80 + rng.nextDouble() * 400
            val q = Point(p.x + kotlin.math.cos(a) * len, p.y + kotlin.math.sin(a) * len)
            org.opencv.imgproc.Imgproc.line(flat, p, q, org.opencv.core.Scalar(rng.nextDouble() * 255, rng.nextDouble() * 255, rng.nextDouble() * 255), 3)
        }
        val corners = SyntheticCard.projected(10.0, -8.0, 3.0)
        val quad = CardDetector.detect(SyntheticCard.photo(flat, corners = corners, blur = 0.8))!!
        quad.corners.zip(corners).forEach { (found, truth) ->
            assertThat(kotlin.math.hypot(found.x - truth.x, found.y - truth.y)).isLessThan(8.0)
        }
    }

    @Test
    fun `no card, no detection`() {
        val empty = SyntheticCard.photo(SyntheticCard.flat(offCentre), corners = listOf(Point(0.0, 0.0), Point(1.0, 0.0), Point(1.0, 1.0), Point(0.0, 1.0)))
        assertThat(CardDetector.detect(empty)).isNull()
        val emptyMat = SyntheticCard.photo(SyntheticCard.flat(offCentre), corners = listOf(Point(0.0, 0.0), Point(1.0, 0.0), Point(1.0, 1.0), Point(0.0, 1.0)), patterned = true)
        assertThat(CardDetector.detect(emptyMat)).isNull() // a pattern alone is not a card
        empty.release(); emptyMat.release()
    }

    @Test
    fun `a card lying sideways is turned upright`() {
        val sideways = listOf(Point(300.0, 300.0), Point(1300.0, 320.0), Point(1290.0, 1010.0), Point(290.0, 990.0))
        val photo = SyntheticCard.photo(SyntheticCard.flat(offCentre), corners = listOf(sideways[3], sideways[0], sideways[1], sideways[2]))
        val quad = CardDetector.detect(photo)!!
        // Portrait labelling: the top edge is the short one.
        assertThat(CardDetector.dist(quad.tl, quad.tr)).isLessThan(CardDetector.dist(quad.tl, quad.bl))
        photo.release()
    }

    @Test
    fun `measures centering of a flat card to a tenth of a millimetre`() {
        val flat = SyntheticCard.flat(offCentre)
        val c = CenteringMeasurer.measure(flat)
        assertThat(c.leftMm).isWithin(0.15).of(3.6)
        assertThat(c.rightMm).isWithin(0.15).of(2.4)
        assertThat(c.topMm).isWithin(0.15).of(3.2)
        assertThat(c.bottomMm).isWithin(0.15).of(2.8)
        assertThat(c.leftRightPercent).isWithin(1.5).of(60.0)
        assertThat(c.worstPercent).isWithin(1.5).of(60.0)
        assertThat(c.confidence).isGreaterThan(0.9)
        flat.release()
    }

    @Test
    fun `measures centering through detection and perspective correction`() {
        val photo = SyntheticCard.photo(SyntheticCard.flat(offCentre))
        val warp = CardWarper.warp(photo, CardDetector.detect(photo)!!)
        assertThat(warp.width()).isEqualTo(630)
        assertThat(warp.height()).isEqualTo(880)
        val c = CenteringMeasurer.measure(warp)
        assertThat(c.leftMm).isWithin(0.4).of(3.6)
        assertThat(c.rightMm).isWithin(0.4).of(2.4)
        assertThat(c.topMm).isWithin(0.4).of(3.2)
        assertThat(c.bottomMm).isWithin(0.4).of(2.8)
        photo.release(); warp.release()
    }

    @Test
    fun `framed warps keep the surroundings around the card`() {
        val photo = SyntheticCard.photo(SyntheticCard.flat(offCentre))
        val framed = CardWarper.warp(photo, CardDetector.detect(photo)!!, CardGeometry.MARGIN_PX)
        assertThat(framed.width()).isEqualTo(CardGeometry.FRAMED_WIDTH_PX)
        assertThat(framed.height()).isEqualTo(CardGeometry.FRAMED_HEIGHT_PX)
        val card = CardWarper.cardArea(framed)
        assertThat(CenteringMeasurer.measure(card).leftMm).isWithin(0.4).of(3.6)
        // The margin shows the dark table, the card area starts with the yellow border.
        val mg = CardGeometry.MARGIN_PX
        assertThat(framed.get(440, mg - 20)[2]).isLessThan(80.0)
        assertThat(framed.get(440, mg + 10)[2]).isGreaterThan(200.0)
        card.release(); framed.release(); photo.release()
    }

    @Test
    fun `a perfectly centred card reads 50 50`() {
        val flat = SyntheticCard.flat(SyntheticCard.Borders(3.0, 3.0, 3.0, 3.0))
        val c = CenteringMeasurer.measure(flat)
        assertThat(c.leftRightPercent).isWithin(1.0).of(50.0)
        assertThat(c.topBottomPercent).isWithin(1.0).of(50.0)
        flat.release()
    }

    @Test
    fun `sharp frames score higher than blurred ones`() {
        val flat = SyntheticCard.flat(offCentre)
        val gray = Mat()
        Imgproc.cvtColor(flat, gray, Imgproc.COLOR_BGR2GRAY)
        val blurred = Mat()
        Imgproc.GaussianBlur(gray, blurred, org.opencv.core.Size(0.0, 0.0), 3.0)
        assertThat(Sharpness.score(gray)).isGreaterThan(Sharpness.score(blurred) * 3)
        listOf(flat, gray, blurred).forEach { it.release() }
    }

    @Test
    fun `big frames are searched at a smaller size but flattened from full size`() {
        val photo = SyntheticCard.photo(SyntheticCard.flat(offCentre))
        val analyzer = SideAnalyzer(keep = 2, centeringFrom = 1, detectMaxSide = 800)
        analyzer.offer(photo)
        val result = analyzer.finish()
        assertThat(result.framesWithCard).isEqualTo(1)
        assertThat(result.centering!!.leftMm).isWithin(0.4).of(3.6)
        assertThat(result.centering!!.bottomMm).isWithin(0.4).of(2.8)
        result.release(); photo.release()
    }

    @Test
    fun `frames can be analysed on several threads at once`() {
        val flat = SyntheticCard.flat(offCentre)
        val frames = (0 until 6).map { SyntheticCard.photo(flat, blur = 0.3 * it) }
        val analyzer = SideAnalyzer(keep = 4, centeringFrom = 3)
        frames.map { f -> Thread { analyzer.offer(f) }.apply { start() } }.forEach { it.join() }
        val result = analyzer.finish()
        assertThat(result.framesSeen).isEqualTo(6)
        assertThat(result.framesWithCard).isAtLeast(5)
        assertThat(result.bestWarps).hasSize(4)
        assertThat(result.centering!!.leftRightPercent).isWithin(3.0).of(60.0)
        result.release(); frames.forEach { it.release() }; flat.release()
    }

    @Test
    fun `side analyzer keeps the sharpest views and measures centering from them`() {
        val flat = SyntheticCard.flat(offCentre)
        val analyzer = SideAnalyzer(keep = 3, centeringFrom = 2)
        val blurs = listOf(4.0, 0.0, 2.5, 0.6, 3.0)
        blurs.forEach { b ->
            val frame = SyntheticCard.photo(flat, blur = b)
            analyzer.offer(frame)
            frame.release()
        }
        // A frame without a card is counted but ignored.
        val empty = org.opencv.core.Mat.zeros(1200, 1600, org.opencv.core.CvType.CV_8UC3)
        analyzer.offer(empty); empty.release()

        val result = analyzer.finish()
        assertThat(result.framesSeen).isEqualTo(6)
        // Very blurred frames may be rejected outright (their edges are too soft to trust);
        // the sharp and lightly blurred ones are always found.
        assertThat(result.framesWithCard).isAtLeast(3)
        assertThat(result.bestWarps).hasSize(3)
        val c = result.centering!!
        assertThat(c.leftRightPercent).isWithin(3.0).of(60.0)
        result.release(); flat.release()
    }
}

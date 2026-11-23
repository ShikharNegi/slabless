package app.slabless.grading

import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.opencv.core.Point

class CoverageTrackerTest {
    /** A card seen with the top edge [topScale] times as long as the bottom, right [rightScale] times the left. */
    private fun seen(topScale: Double = 1.0, rightScale: Double = 1.0, sides: List<Double> = List(4) { 1.0 }): CardDetection {
        val w = 400.0
        val h = 560.0
        val q = CardQuad(
            tl = Point(500 - w * topScale / 2, 300.0), tr = Point(500 + w * topScale / 2, 300.0 + (h - h * rightScale) / 2),
            br = Point(500 + w / 2, 300 + h - (h - h * rightScale) / 2), bl = Point(500 - w / 2, 300 + h),
        )
        return CardDetection(q, sides.average(), sides)
    }

    @Test
    fun `the side nearer the camera looks longer`() {
        val t = CoverageTracker()
        assertThat(t.shape(seen(topScale = 1.15).quad).first).isGreaterThan(0.1)
        assertThat(t.shape(seen(topScale = 0.85).quad).first).isLessThan(-0.1)
        assertThat(t.shape(seen(rightScale = 1.12).quad).second).isGreaterThan(0.1)
        assertThat(t.shape(seen().quad).first).isWithin(1e-9).of(0.0)
    }

    @Test
    fun `tilts count from how the phone is usually held, not from perfectly flat`() {
        // Held with a constant lean to the right (+4%): leaning further right and back past the
        // usual position to the left both count, though "left" never gets below 0.
        val t = CoverageTracker(needFrames = 1, needPerEdge = 1, needPerTilt = 1)
        repeat(5) { t.add(seen(rightScale = 1.04)) }
        t.add(seen(rightScale = 1.12))
        assertThat(t.coverage().tilts.keys).containsExactly(Tilt.RIGHT)
        t.add(seen(rightScale = 0.96))
        assertThat(t.coverage().tilts.keys).containsExactly(Tilt.RIGHT, Tilt.LEFT)
    }

    @Test
    fun `done only when frames, all four edges and every tilt direction are covered`() {
        val t = CoverageTracker(needFrames = 6, needPerEdge = 2, needPerTilt = 1)
        assertThat(t.coverage().hint).isEqualTo("Fit the card inside the frame")
        // Flat frames: card and edges, but no tilt yet.
        repeat(6) { t.add(seen()) }
        var c = t.coverage()
        assertThat(c.framesDone).isTrue()
        assertThat(c.edgesDone).isEqualTo(4)
        assertThat(c.done).isFalse()
        assertThat(c.hint).isEqualTo(Tilt.TOP.hint)
        t.add(seen(topScale = 1.15)); t.add(seen(topScale = 0.85)); t.add(seen(rightScale = 1.15))
        c = t.coverage()
        assertThat(c.hint).isEqualTo(Tilt.LEFT.hint)
        assertThat(c.progress).isLessThan(1f)
        c = t.add(seen(rightScale = 0.85))
        assertThat(c.done).isTrue()
        assertThat(c.progress).isEqualTo(1f)
        assertThat(c.hint).isNull()
    }

    @Test
    fun `an edge hidden by glare is asked for, and losing the card is reported`() {
        val t = CoverageTracker(needFrames = 4, needPerEdge = 2, needPerTilt = 1)
        repeat(4) { t.add(seen(sides = listOf(0.5, 1.0, 1.0, 1.0))) }
        assertThat(t.coverage().hint).isEqualTo("Glare is hiding the top edge: tilt a little less")
        repeat(5) { t.add(null) }
        assertThat(t.coverage().hint).isEqualTo("Can't see the card's edges: tilt a little less, keep it in the frame")
        t.add(seen())
        assertThat(t.coverage().cardLost).isFalse()
    }
}

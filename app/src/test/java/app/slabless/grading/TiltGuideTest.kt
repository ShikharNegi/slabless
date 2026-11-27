package app.slabless.grading

import kotlin.math.cos
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TiltGuideTest {
    /**
     * The up vector the phone sees after leaning [leanDeg] toward screen direction [dirDeg] (0 = right,
     * 90 = top), starting flat with the screen facing up.
     */
    private fun up(leanDeg: Double, dirDeg: Double): Triple<Double, Double, Double> {
        val l = Math.toRadians(leanDeg)
        val d = Math.toRadians(dirDeg)
        // leaning toward the top: the top edge dips, so "up" moves toward the phone's bottom (-y)
        return Triple(-sin(l) * cos(d), -sin(l) * sin(d), cos(l))
    }

    private fun TiltGuide.feed(leanDeg: Double, dirDeg: Double, times: Int = 4): TiltProgress {
        var p = progress
        repeat(times) { val (x, y, z) = up(leanDeg, dirDeg); p = add(x, y, z) }
        return p
    }

    private fun started(plan: TiltPlan = TiltPlan.FULL_CARD) = TiltGuide(plan).apply { feed(0.0, 0.0, times = 5) }

    @Test fun `leaning far enough fills that direction`() {
        val g = started()
        assertTrue(g.feed(12.0, 90.0).done == setOf(TiltDirection.TOP))
        assertTrue(TiltDirection.TOP_LEFT in g.feed(12.0, 140.0).done)
        assertEquals(2, g.progress.count)
    }

    @Test fun `a small lean or a single bump doesn't count`() {
        val g = started()
        assertTrue(g.feed(7.0, 0.0).done.isEmpty())
        assertTrue(g.feed(15.0, 0.0, times = 2).done.isEmpty())
        g.feed(0.0, 0.0, times = 1)
        assertTrue(g.feed(15.0, 0.0, times = 2).done.isEmpty())
    }

    @Test fun `lean is measured from how the phone was held at the start`() {
        val g = TiltGuide()
        g.feed(8.0, 0.0, times = 5) // held a little tilted to the right
        assertTrue(g.feed(8.0, 0.0).done.isEmpty())
        assertTrue(TiltDirection.LEFT in g.feed(3.0, 180.0).done) // 11° from where it started
    }

    @Test fun `a slow circle covers all eight and the dot follows the lean`() {
        val g = started()
        for (a in 0 until 360 step 10) g.feed(14.0, a.toDouble(), times = 3)
        assertTrue(g.progress.allDone)
        assertNull(g.progress.next)
        assertEquals("Got every direction", g.progress.prompt)
        val p = g.feed(20.0, 90.0)
        assertEquals(0.0, p.leanX, 0.05)
        assertEquals(2.0, p.leanY, 0.1)
    }

    @Test fun `next is the nearest missing direction, and the last one says so`() {
        val g = started()
        assertEquals(TiltDirection.TOP, g.progress.next)
        g.feed(12.0, 0.0)
        assertEquals(TiltDirection.TOP_RIGHT, g.progress.next) // leaning right now, right done
        for (d in listOf(90.0, 45.0, -45.0, -90.0, -135.0, 180.0)) g.feed(12.0, d)
        assertEquals("Last one: tilt toward the top left", g.progress.prompt)
        assertFalse(g.progress.allDone)
    }

    @Test fun `screen rotation remaps the axes`() {
        assertEquals(1.0 to 2.0, TiltGuide.toScreen(1.0, 2.0, 0))
        assertEquals(2.0 to -1.0, TiltGuide.toScreen(1.0, 2.0, 1))
        assertEquals(-1.0 to -2.0, TiltGuide.toScreen(1.0, 2.0, 2))
        assertEquals(-2.0 to 1.0, TiltGuide.toScreen(1.0, 2.0, 3))
    }

    @Test fun `close-ups need 4 directions at a few degrees`() {
        val g = started(TiltPlan.CLOSE_UP)
        assertTrue(g.feed(2.0, 90.0).done.isEmpty())
        assertEquals(setOf(TiltDirection.TOP), g.feed(3.5, 70.0).done) // 4 directions: anything within 45° of the top
        for (d in listOf(0.0, -90.0, 180.0)) g.feed(4.0, d)
        assertTrue(g.progress.allDone)
        assertEquals(4, g.progress.total)
        assertEquals("Got this corner", g.progress.prompt)
    }

    @Test fun `close-up prompts rock gently`() {
        val g = started(TiltPlan.CLOSE_UP)
        g.feed(4.0, 90.0)
        g.feed(4.0, 0.0)
        g.feed(1.0, 180.0)
        assertEquals("Now rock gently toward the left", g.progress.prompt)
    }

    @Test fun `leaning past the limit is too far, until clearly back inside`() {
        val g = started(TiltPlan.CLOSE_UP)
        assertFalse(g.feed(7.0, 0.0).tooFar)
        val far = g.feed(9.0, 0.0)
        assertTrue(far.tooFar)
        assertEquals("Too far: tilt back a little", far.prompt)
        assertTrue(g.feed(7.5, 0.0).tooFar) // within the 1° of hysteresis
        assertFalse(g.feed(6.5, 0.0).tooFar)
        // the full card allows far more
        assertFalse(started().feed(20.0, 45.0).tooFar)
        assertTrue(started().feed(27.0, 45.0).tooFar)
    }
}

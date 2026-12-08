package app.slabless.grading

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class RememberedSpotsTest {
    private fun mark(x: Double, y: Double, angle: Double) = SurfaceMark(x, y, 4.0, angle, 6.0, 5)
    private val spot = RememberedSpot(12.0, 39.0, 90.0, 2, 1L)

    @Test
    fun `a mark on the same spot running the same way matches`() {
        assertThat(RememberedSpots.matching(listOf(spot), mark(12.8, 39.9, 100.0))).isEqualTo(spot)
    }

    @Test
    fun `a mark a little further away or running another way doesn't`() {
        assertThat(RememberedSpots.matching(listOf(spot), mark(13.6, 39.0, 90.0))).isNull()
        assertThat(RememberedSpots.matching(listOf(spot), mark(12.0, 39.0, 60.0))).isNull()
    }

    @Test
    fun `the same spot on a back filmed upside down matches`() {
        assertThat(RememberedSpots.matching(listOf(spot), mark(63.0 - 12.3, 88.0 - 39.4, 88.0))).isEqualTo(spot)
    }

    @Test
    fun `directions wrap round at 180 degrees`() {
        val across = spot.copy(angleDeg = 5.0)
        assertThat(RememberedSpots.matching(listOf(across), mark(12.0, 39.0, 172.0))).isEqualTo(across)
    }

    @Test
    fun `remembering a known spot counts it again, a new one is added`() {
        val again = RememberedSpots.remember(listOf(spot), mark(12.5, 39.0, 90.0), 5L)
        assertThat(again).containsExactly(spot.copy(cards = 3, lastMillis = 5L))
        val added = RememberedSpots.remember(listOf(spot), mark(40.0, 60.0, 45.0), 5L)
        assertThat(added).containsExactly(spot, RememberedSpot(40.0, 60.0, 45.0, 1, 5L)).inOrder()
    }

    @Test
    fun `spots are described by direction`() {
        assertThat(RememberedSpots.describe(spot)).isEqualTo("Line, upright")
        assertThat(RememberedSpots.describe(spot.copy(angleDeg = 170.0))).isEqualTo("Line, across")
        assertThat(RememberedSpots.describe(spot.copy(angleDeg = 50.0))).isEqualTo("Line, slanting")
    }
}

package app.slabless.scan

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class RepeatGuardTest {
    private val a = ScanReading(CollectorNumber("4", "128"), "Card A")
    private val b = ScanReading(CollectorNumber("88", "128"), "Card B")
    private val nothing = ScanReading(null, null)

    @Test
    fun `the card just scanned is ignored until it leaves the frame`() {
        val guard = RepeatGuard(framesAway = 3)
        assertThat(guard.allows(a)).isTrue()
        guard.block(a.collectorNumber)
        assertThat(guard.blocking).isTrue()
        assertThat(guard.allows(a)).isFalse()
        // Two frames without it, then it's read again: still the same copy.
        guard.allows(nothing); guard.allows(nothing)
        assertThat(guard.allows(a)).isFalse()
        repeat(3) { guard.allows(nothing) }
        assertThat(guard.blocking).isFalse()
        assertThat(guard.allows(a)).isTrue() // shown again after leaving: another copy
    }

    @Test
    fun `another card goes through straight away`() {
        val guard = RepeatGuard(framesAway = 3)
        guard.block(a.collectorNumber)
        assertThat(guard.allows(b)).isTrue()
        assertThat(guard.allows(a)).isFalse()
    }
}

package app.slabless.scan

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class ScanStabilizerTest {

    private val n = CollectorNumber("125", "197")

    @Test
    fun `needs three identical consecutive readings`() {
        val s = ScanStabilizer()
        assertThat(s.offer(ScanReading(n, "A"))).isNull()
        assertThat(s.offer(ScanReading(n, null))).isNull()
        assertThat(s.offer(ScanReading(n, null))).isEqualTo(ScanReading(n, "A"))
    }

    @Test
    fun `a different reading restarts the streak, empty frames are ignored`() {
        val s = ScanStabilizer()
        s.offer(ScanReading(n, null)); s.offer(ScanReading(n, null))
        s.offer(ScanReading(CollectorNumber("126", "197"), null))
        assertThat(s.offer(ScanReading(n, null))).isNull()
        assertThat(s.offer(ScanReading(null, "noise"))).isNull()
        s.offer(ScanReading(n, null))
        assertThat(s.offer(ScanReading(n, null))).isNotNull()
    }
}

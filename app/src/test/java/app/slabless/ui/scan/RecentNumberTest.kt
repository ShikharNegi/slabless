package app.slabless.ui.scan

import app.slabless.scan.CollectorNumber
import app.slabless.scan.ScanReading
import com.google.common.truth.Truth.assertThat
import org.junit.Test

class RecentNumberTest {
    private val recent = CollectorNumber("57", "111")

    @Test
    fun `a name-only tap gets the number read just before with the same name`() {
        val r = withRecentNumber(ScanReading(null, "Velvetail ex"), recent, "VelvetaileX")
        assertThat(r.collectorNumber).isEqualTo(recent)
    }

    @Test
    fun `the previous card's number is not carried over to another name`() {
        val r = withRecentNumber(ScanReading(null, "Sparkmouse"), recent, "Velvetail ex")
        assertThat(r.collectorNumber).isNull()
    }

    @Test
    fun `a number read with no name known yet still carries over, and a read number is kept`() {
        assertThat(withRecentNumber(ScanReading(null, "Sparkmouse"), recent, null).collectorNumber).isEqualTo(recent)
        val own = CollectorNumber("156", "128")
        assertThat(withRecentNumber(ScanReading(own, "Sparkmouse"), recent, "Velvetail").collectorNumber).isEqualTo(own)
    }
}

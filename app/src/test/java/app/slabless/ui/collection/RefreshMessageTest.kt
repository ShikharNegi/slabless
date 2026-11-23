package app.slabless.ui.collection

import app.slabless.data.prices.RefreshResult
import app.slabless.data.prices.RefreshResult.Outcome
import com.google.common.truth.Truth.assertThat
import org.junit.Test

class RefreshMessageTest {
    @Test
    fun `messages describe each outcome`() {
        assertThat(refreshMessage(RefreshResult(0, 0, Outcome.DONE))).startsWith("Prices are up to date")
        assertThat(refreshMessage(RefreshResult(1, 0, Outcome.DONE))).isEqualTo("Updated prices for 1 card.")
        assertThat(refreshMessage(RefreshResult(4, 0, Outcome.DONE))).isEqualTo("Updated prices for 4 cards.")
        assertThat(refreshMessage(RefreshResult(400, 12, Outcome.DONE))).contains("rest will follow")
        assertThat(refreshMessage(RefreshResult(0, 3, Outcome.OFFLINE))).contains("offline")
        assertThat(refreshMessage(RefreshResult(0, 3, Outcome.SERVER_UNAVAILABLE))).contains("isn't responding")
    }
}

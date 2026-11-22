package app.slabless.ui.components

import com.google.common.truth.Truth.assertThat
import java.util.Locale
import org.junit.Assert.assertThrows
import org.junit.Test

class MoneyTest {
    @Test
    fun `parses typed prices into cents`() {
        assertThat(parseMoneyInput("4.50")).isEqualTo(450)
        assertThat(parseMoneyInput("4,5")).isEqualTo(450)
        assertThat(parseMoneyInput(" € 12 ")).isEqualTo(1200)
        assertThat(parseMoneyInput("0.29")).isEqualTo(29)
        assertThat(parseMoneyInput("")).isNull()
    }

    @Test
    fun `rejects invalid prices`() {
        listOf("abc", "-1", "1.234", "1.2.3").forEach { input ->
            assertThrows(IllegalArgumentException::class.java) { parseMoneyInput(input) }
        }
    }

    @Test
    fun `formats cents in the given locale`() {
        assertThat(formatMoney(128_450, "EUR", Locale.UK)).isEqualTo("€1,284.50")
        assertThat(formatMoneyChange(-310, "EUR", Locale.UK)).isEqualTo("−€3.10")
    }
}

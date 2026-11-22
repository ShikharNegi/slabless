package app.slabless.data.cards

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class CollectorNumberFormatTest {
    @Test
    fun `formats like the printed card`() {
        assertThat(CollectorNumberFormat.display("125", 197)).isEqualTo("125/197")
        assertThat(CollectorNumberFormat.display("025", 165)).isEqualTo("025/165")
        assertThat(CollectorNumberFormat.display("TG12", 30)).isEqualTo("TG12/TG30")
        assertThat(CollectorNumberFormat.display("SWSH123", null)).isEqualTo("SWSH123")
    }
}

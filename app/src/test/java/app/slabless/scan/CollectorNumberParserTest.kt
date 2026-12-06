package app.slabless.scan

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class CollectorNumberParserTest {

    private fun p(text: String) = CollectorNumberParser.parse(text)

    @Test
    fun `regular numbers`() {
        assertThat(p("125/197")).isEqualTo(CollectorNumber("125", "197"))
        assertThat(p("025/165")).isEqualTo(CollectorNumber("025", "165"))
        assertThat(p("7/102")).isEqualTo(CollectorNumber("7", "102"))
    }

    @Test
    fun `tolerates spaces and surrounding text`() {
        assertThat(p("Illus. Someone  125 / 197 ★ G")).isEqualTo(CollectorNumber("125", "197"))
        assertThat(p("SVI EN 088/198")).isEqualTo(CollectorNumber("088", "198"))
    }

    @Test
    fun `secret rares above the set total`() {
        assertThat(p("201/198")).isEqualTo(CollectorNumber("201", "198"))
    }

    @Test
    fun `subset numbers keep their prefix`() {
        assertThat(p("TG12/TG30")).isEqualTo(CollectorNumber("TG12", "TG30"))
        assertThat(p("GG01/GG70")).isEqualTo(CollectorNumber("GG01", "GG70"))
        assertThat(p("SV049/SV094")).isEqualTo(CollectorNumber("SV049", "SV094"))
        assertThat(p("RC5/RC32")).isEqualTo(CollectorNumber("RC5", "RC32"))
    }

    @Test
    fun `repairs common OCR slips in digits`() {
        assertThat(p("O25/l65")).isEqualTo(CollectorNumber("025", "165"))
        assertThat(p("12S/197")).isEqualTo(CollectorNumber("125", "197"))
        assertThat(p("1B5/l97")).isEqualTo(CollectorNumber("185", "197"))
        assertThat(p("TGl2/TG3O")).isEqualTo(CollectorNumber("TG12", "TG30"))
    }

    @Test
    fun `promos without a slash`() {
        assertThat(p("SWSH123")).isEqualTo(CollectorNumber("SWSH123", null))
        assertThat(p("SVP 049")).isEqualTo(CollectorNumber("SVP049", null))
        assertThat(p("SM21O")).isEqualTo(CollectorNumber("SM210", null))
    }

    @Test
    fun `MEP promos with the language code between prefix and number`() {
        // printed "J MEP EN 057 ☆" (regulation mark, prefix, language, number, rarity star): Mudkip, Treecko, Torchic
        assertThat(p("J MEP EN 057 ☆")).isEqualTo(CollectorNumber("MEP057", null))
        assertThat(p("MEP EN 055")).isEqualTo(CollectorNumber("MEP055", null))
        assertThat(p("MEPEN056")).isEqualTo(CollectorNumber("MEP056", null))
        assertThat(p("MEP DE 05S")).isEqualTo(CollectorNumber("MEP055", null)) // OCR slip in the digits
        assertThat(p("MEP 005")).isEqualTo(CollectorNumber("MEP005", null))
    }

    @Test
    fun `rejects things that are not collector numbers`() {
        assertThat(p("HP 120")).isNull()
        assertThat(p("Weakness x2")).isNull()
        assertThat(p("1/2")).isNull()                // total too small
        assertThat(p("12/9999")).isNull()
        assertThat(p("TG12/197")).isNull()           // mismatched subset
        assertThat(p("999/100")).isNull()            // far beyond the total
        assertThat(p("12/30/2023")).isNull()          // a date
    }

    @Test
    fun `a set code read glued to the number`() {
        // printed "CRI EN 119/086" and "PBL EN 115/084": the code and the language box run into the number,
        // sometimes taking a digit with them (the lookup finds that card again by name)
        assertThat(p("JCRI19/086")).isEqualTo(CollectorNumber("19", "086"))
        assertThat(p("DCRIo19/086")).isEqualTo(CollectorNumber("19", "086"))
        assertThat(p("OPBLa g15/084")).isEqualTo(CollectorNumber("15", "084"))
        assertThat(p("U PBL p0S/084-K")).isEqualTo(CollectorNumber("05", "084"))
    }

    @Test
    fun `a word starting like a promo prefix is not a promo`() {
        assertThat(p("Ablity Smooth Goat")).isNull()
        assertThat(p("SMOOTH")).isNull()
    }

    @Test
    fun `prefers the lowest line on the card`() {
        val lines = listOf(
            TextLine("Some attack 30/60", top = 400, height = 20),
            TextLine("125/197", top = 900, height = 18),
        )
        assertThat(CollectorNumberParser.parse(lines)).isEqualTo(CollectorNumber("125", "197"))
    }

    @Test
    fun `normalized number drops leading zeros only for plain numbers`() {
        assertThat(CollectorNumber("025", "165").normalizedNumber).isEqualTo("25")
        assertThat(CollectorNumber("TG05", "TG30").normalizedNumber).isEqualTo("TG05")
        assertThat(CollectorNumber("125", "197").toString()).isEqualTo("125/197")
    }
}

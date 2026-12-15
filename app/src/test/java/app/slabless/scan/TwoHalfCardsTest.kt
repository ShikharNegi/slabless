package app.slabless.scan

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class TwoHalfCardsTest {
    private fun line(text: String, top: Int, height: Int) = TextLine(text, top, height)

    @Test
    fun `the name is found in sideways text, not the longest line`() {
        // line boxes as logged from a real scan: sideways lines are as tall as they're long
        val lines = listOf(
            line("weakness", 650, 53),
            line("Put as many damage counters on your", 829, 299),
            line("Choose 2 Energy attached to Sparkmouse & Voltfang LEGEND", 700, 460),
            line("Storm's End", 904, 191),
            line("& Voltfang LEGEND", 689, 158),
        )
        assertThat(CardNameGuesser.guess(lines)).isEqualTo("Sparkmouse & Voltfang LEGEND")
        // the "&" lost: only the last word is sure to be the name's
        assertThat(CardNameGuesser.guess(listOf(line("Energy attached to Sparkmouse Voltfang LEGEND,", 700, 460))))
            .isEqualTo("Voltfang LEGEND")
        // the decorated L is often lost or misread
        assertThat(TwoHalfCards.nameIn("Voltfang EGEND")).isEqualTo("Voltfang LEGEND")
        assertThat(TwoHalfCards.nameIn("Voltfang Z EGEND")).isEqualTo("Voltfang LEGEND")
        assertThat(TwoHalfCards.nameIn("Sky-Fin LEGEND")).isEqualTo("Sky-Fin LEGEND")
    }

    @Test
    fun `the card type alone and other cards' text about it are no names`() {
        assertThat(CardNameGuesser.guess(listOf(line("LEGEND", 240, 21)))).isNull()
        assertThat(CardNameGuesser.guess(listOf(line("esLEGEND", 372, 38)))).isNull()
        assertThat(TwoHalfCards.nameIn("if you have any Pokémon LEGEND in play")).isNull()
        assertThat(TwoHalfCards.nameIn("Voltfang LEGENDARY")).isNull()
        // an ordinary name that starts with the word
        assertThat(CardNameGuesser.guess(listOf(line("Legendary Peak", 20, 30)))).isEqualTo("Legendary Peak")
    }

    @Test
    fun `part of the name fits its card, not the others of the type`() {
        val card = "Sparkmouse & Voltfang LEGEND"
        assertThat(NameSimilarity.score("Voltfang LEGEND", card)).isWithin(0.001).of(0.97)
        assertThat(NameSimilarity.score("Voltfanq LEGEND", card)).isGreaterThan(0.8)
        assertThat(NameSimilarity.score(card, card)).isEqualTo(1.0)
        assertThat(NameSimilarity.score("Rockling LEGEND", card)).isLessThan(0.5)
        assertThat(NameSimilarity.score("Voltfang", card)).isLessThan(0.5) // another card of that name
    }
}

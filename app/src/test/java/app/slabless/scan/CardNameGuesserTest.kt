package app.slabless.scan

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class CardNameGuesserTest {

    @Test
    fun `picks the tallest line near the top and strips HP`() {
        val lines = listOf(
            TextLine("BASIC", top = 20, height = 14),
            TextLine("Sparkmouse HP 60", top = 22, height = 34),
            TextLine("Evolves from Something", top = 60, height = 12),
            TextLine("Quick Attack 20+", top = 600, height = 30),
            TextLine("025/165", top = 980, height = 12),
        )
        assertThat(CardNameGuesser.guess(lines)).isEqualTo("Sparkmouse")
    }

    @Test
    fun `older layouts, HP and an energy symbol after the name, stage text beside it`() {
        val old = listOf(
            TextLine("Basic Pokémon", top = 10, height = 40),
            TextLine("Sparkmouse 60 HP k", top = 20, height = 34),
        )
        assertThat(CardNameGuesser.guess(old)).isEqualTo("Sparkmouse")
        // the HP line alone, or a misread stage label, isn't a name
        assertThat(CardNameGuesser.guess(listOf(TextLine("30 HP k", 20, 34), TextLine("Bolt Bite", 30, 20)))).isEqualTo("Bolt Bite")
        assertThat(CardNameGuesser.guess(listOf(TextLine("EASIC", 20, 34), TextLine("Bolt Bite", 30, 20)))).isEqualTo("Bolt Bite")
        // a name one letter from a label, in ordinary case, stays
        assertThat(CardNameGuesser.guess(listOf(TextLine("Basil", 20, 34)))).isEqualTo("Basil")
    }

    @Test
    fun `trainer cards skip the TRAINER label`() {
        val lines = listOf(
            TextLine("TRAINER", top = 20, height = 30),
            TextLine("SUPPORTER", top = 60, height = 14),
            TextLine("Professor's Research", top = 80, height = 28),
            TextLine("Draw 7 cards.", top = 700, height = 16),
            TextLine("189/198", top = 980, height = 12),
        )
        assertThat(CardNameGuesser.guess(lines)).isEqualTo("Professor's Research")
    }

    @Test
    fun `returns null when nothing qualifies`() {
        assertThat(CardNameGuesser.guess(emptyList())).isNull()
        assertThat(CardNameGuesser.guess(listOf(TextLine("120", 0, 40)))).isNull()
    }

    @Test
    fun `a card-type mark the reader joined onto the name is split off again`() {
        val lines = listOf(
            TextLine("STAGE 2", top = 20, height = 14),
            TextLine("Mega Sparkmouseex HP 350", top = 22, height = 34),
            TextLine("100/086", top = 980, height = 12),
        )
        assertThat(CardNameGuesser.guess(lines)).isEqualTo("Mega Sparkmouse ex")
        assertThat(CardNameGuesser.tidy("SparkmouseVMAX")).isEqualTo("Sparkmouse VMAX")
        assertThat(CardNameGuesser.tidy("SparkmouseGX")).isEqualTo("Sparkmouse GX")
        assertThat(CardNameGuesser.tidy("Sparkmouse ex")).isEqualTo("Sparkmouse ex")
        assertThat(CardNameGuesser.tidy("Professor's Research")).isEqualTo("Professor's Research")
        // the joined spelling, for names that really end that way
        assertThat(CardNameGuesser.joined("Mega Sparkmouse ex")).isEqualTo("Mega Sparkmouseex")
        assertThat(CardNameGuesser.joined("Sparkmouse")).isNull()
    }

    @Test
    fun `search name drops stray reads at the ends`() {
        assertThat(CardNameGuesser.searchName("Voltfang 120 @")).isEqualTo("Voltfang")
        assertThat(CardNameGuesser.searchName("4 Voltfang:")).isEqualTo("Voltfang")
        assertThat(CardNameGuesser.searchName("Professor's Research")).isNull() // nothing to drop
        assertThat(CardNameGuesser.searchName("120 @")).isNull()
    }
}

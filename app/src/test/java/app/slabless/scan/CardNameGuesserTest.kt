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

    @Test
    fun `junk the reader glues around a name is dropped`() {
        // a misread stage / VSTAR label in front, as a word or glued on in capitals
        assertThat(CardNameGuesser.stripReadJunk("VTAR Sparkmouse")).isEqualTo("Sparkmouse")
        assertThat(CardNameGuesser.stripReadJunk("CASISC Sparkmouse")).isEqualTo("Sparkmouse")
        assertThat(CardNameGuesser.stripReadJunk("nASIG) Sparkmouse")).isEqualTo("Sparkmouse")
        assertThat(CardNameGuesser.stripReadJunk("ASICSparkmouse")).isEqualTo("Sparkmouse")
        // an LV.X mark read as "w.X", a card-type mark read as "K" / "@X" / "OX" / "eX"
        assertThat(CardNameGuesser.stripReadJunk("Sparkmousew.X")).isEqualTo("Sparkmouse")
        assertThat(CardNameGuesser.stripReadJunk("Sparkmouse uX")).isEqualTo("Sparkmouse")
        assertThat(CardNameGuesser.stripReadJunk("SparkmouseK")).isEqualTo("Sparkmouse")
        assertThat(CardNameGuesser.stripReadJunk("Sparkmouse@X")).isEqualTo("Sparkmouse")
        assertThat(CardNameGuesser.stripReadJunk("SparkmouseOX")).isEqualTo("Sparkmouse")
        assertThat(CardNameGuesser.stripReadJunk("Sparkmouse eX")).isEqualTo("Sparkmouse")
        // HP with junk after it, a short run of symbols and digits
        assertThat(CardNameGuesser.stripReadJunk("Sparkmouse280*")).isEqualTo("Sparkmouse")
        assertThat(CardNameGuesser.stripReadJunk("Sparkmouse ex280-")).isEqualTo("Sparkmouse ex")
        assertThat(CardNameGuesser.stripReadJunk("Sparkmouse 0 wA4")).isEqualTo("Sparkmouse")
    }

    @Test
    fun `real names and marks are kept`() {
        assertThat(CardNameGuesser.stripReadJunk("Sparkmouse ex")).isEqualTo("Sparkmouse ex")
        assertThat(CardNameGuesser.stripReadJunk("Sparkmouse EX")).isEqualTo("Sparkmouse EX")
        assertThat(CardNameGuesser.stripReadJunk("SparkmouseEX")).isEqualTo("SparkmouseEX")
        assertThat(CardNameGuesser.stripReadJunk("SparkmouseGX")).isEqualTo("SparkmouseGX")
        assertThat(CardNameGuesser.stripReadJunk("Sparkmouse VMAX")).isEqualTo("Sparkmouse VMAX")
        assertThat(CardNameGuesser.stripReadJunk("Mega Sparkmouse")).isEqualTo("Mega Sparkmouse")
        assertThat(CardNameGuesser.stripReadJunk("MEGA Sparkmouse")).isEqualTo("MEGA Sparkmouse")
        assertThat(CardNameGuesser.stripReadJunk("Professor's Research")).isEqualTo("Professor's Research")
        assertThat(CardNameGuesser.stripReadJunk("N's Sparkmouse")).isEqualTo("N's Sparkmouse")
        assertThat(CardNameGuesser.stripReadJunk("Sparkmouse G")).isEqualTo("Sparkmouse G")
        // a name ending in "w" keeps it; only the mark goes
        assertThat(CardNameGuesser.stripReadJunk("ZapmewX")).isEqualTo("Zapmew")
        // nothing left but junk: keep what was read
        assertThat(CardNameGuesser.stripReadJunk("VSTAR Ab")).isEqualTo("VSTAR Ab")
        // and through guess(): the label before the name goes, then the mark is split off as before
        assertThat(CardNameGuesser.guess(listOf(TextLine("VSTAR Sparkmouseex", 20, 34)))).isEqualTo("Sparkmouse ex")
    }

    @Test
    fun `on Japanese cards stage labels and the evolves-from line aren't the name`() {
        val lines = listOf(
            TextLine("1進化", top = 20, height = 40),
            TextLine("ズモモ", top = 22, height = 38),
            TextLine("HP 100", top = 24, height = 36),
            TextLine("ポテリスから進化", top = 70, height = 30),
            TextLine("とびはねる", top = 600, height = 30),
            TextLine("Q1L 046/063", top = 980, height = 12),
        )
        assertThat(CardNameGuesser.guess(lines)).isEqualTo("ズモモ")
        assertThat(CardNameGuesser.guess(listOf(TextLine("たね", 20, 40), TextLine("ポテリス", 22, 30)))).isEqualTo("ポテリス")
    }
}

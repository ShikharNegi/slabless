package app.slabless.data.cards

import app.slabless.data.remote.TcgdexAttack
import app.slabless.data.remote.TcgdexCard
import app.slabless.data.remote.TcgdexCardCount
import app.slabless.data.remote.TcgdexCardSetRef
import app.slabless.scan.CollectorNumber
import app.slabless.scan.ScanEvidence
import app.slabless.scan.ScanReading
import com.google.common.truth.Truth.assertThat
import org.junit.Test

class CardScorerTest {

    private fun card(localId: String, illustrator: String = "A. Artist", attack: String = "Swift Tail", total: Int = 86) = TcgdexCard(
        id = "s-$localId", localId = localId, name = "Velvetail ex",
        set = TcgdexCardSetRef("s", "Storm Set", TcgdexCardCount(official = total)),
        illustrator = illustrator, hp = 240, attacks = listOf(TcgdexAttack(attack)),
    )

    @Test
    fun `every clue read adds points`() {
        val seen = ScanEvidence(listOf("Velvetail ex HP240", "Swift Tail 120", "Illus. A. Artist", "CRI EN 119/086"))
        val scored = CardScorer.score(card("119"), "CRI", ScanReading(CollectorNumber("119", "086"), "Velvetail ex"), seen)
        val all = CardScorer.NAME + CardScorer.MOVES + CardScorer.HP + CardScorer.ILLUSTRATOR + CardScorer.SET_CODE +
            CardScorer.NUMBER + CardScorer.TOTAL
        assertThat(scored.score).isWithin(1e-9).of(all)
    }

    @Test
    fun `a number that lost its first digit still counts, for less`() {
        val reading = ScanReading(CollectorNumber("19", "086"), "Velvetail ex")
        val lost = CardScorer.score(card("119"), null, reading, ScanEvidence.EMPTY)
        val exact = CardScorer.score(card("19"), null, reading, ScanEvidence.EMPTY)
        assertThat(exact.score - lost.score).isWithin(1e-9).of(CardScorer.NUMBER - CardScorer.NUMBER_END)
    }

    @Test
    fun `the illustrator and attack read tell two printings of one name apart`() {
        val seen = ScanEvidence(listOf("Night Veil 180", "Illus. B. Painter"))
        val reading = ScanReading(null, "Velvetail ex")
        val other = CardScorer.score(card("50", "A. Artist", "Swift Tail"), null, reading, seen)
        val shown = CardScorer.score(card("115", "B. Painter", "Night Veil"), null, reading, seen)
        assertThat(shown.score - other.score).isGreaterThan(CardScorer.MOVES)
    }

    @Test
    fun `a different number and total cost the card those points`() {
        val reading = ScanReading(CollectorNumber("57", "111"), "Velvetail ex")
        val right = CardScorer.score(card("57", total = 111), null, reading, ScanEvidence.EMPTY)
        val wrong = CardScorer.score(card("13", total = 30), null, reading, ScanEvidence.EMPTY)
        assertThat(right.score - wrong.score).isWithin(1e-9).of(CardScorer.NUMBER + CardScorer.TOTAL)
    }
}

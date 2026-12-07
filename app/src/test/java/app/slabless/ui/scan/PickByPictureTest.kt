package app.slabless.ui.scan

import app.slabless.data.cards.CardMatch
import app.slabless.data.db.entity.CardEntity
import app.slabless.data.db.entity.ScanBatchItemEntity
import com.google.common.truth.Truth.assertThat
import org.junit.Test

class PickByPictureTest {
    private fun match(id: String, set: String, code: String?, number: String) = CardMatch(
        CardEntity(id, "Velvetail", id.substringBefore('-'), set, code, number, null, null, null, null), null, null, emptyList(),
    )

    private val all = listOf(
        match("a-045", "Shining Crown", "SHC", "045"),
        match("b-012", "Old Base Set", "OBS", "12"),
        match("c-101", "Crown Zenith", null, "101"),
    )

    @Test
    fun `filters by the start of a set word, the code or the number`() {
        assertThat(PickByPicture.filter(all, "crown").map { it.card.id }).containsExactly("a-045", "c-101")
        assertThat(PickByPicture.filter(all, "obs").map { it.card.id }).containsExactly("b-012")
        assertThat(PickByPicture.filter(all, "45").map { it.card.id }).containsExactly("a-045")
        assertThat(PickByPicture.filter(all, "crown 101").map { it.card.id }).containsExactly("c-101")
        assertThat(PickByPicture.filter(all, " ")).isEqualTo(all)
    }

    @Test
    fun `the closest are kept apart from the rest in the stored candidates`() {
        val ids = ScanBatchItemEntity.idsOf(listOf("a", "b", "c"), closest = 1)
        val row = ScanBatchItemEntity(scannedAt = 0, collectorNumber = null, printedTotal = null, nameGuess = "x", candidateIds = ids, cardId = null)
        assertThat(row.candidates).containsExactly("a", "b", "c").inOrder()
        assertThat(row.closestCount).isEqualTo(1)
        assertThat(row.copy(candidateIds = ScanBatchItemEntity.idsOf(listOf("a", "b"), null)).closestCount).isNull()
    }
}

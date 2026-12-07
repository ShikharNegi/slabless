package app.slabless.ui.trade

import app.slabless.data.collection.OwnedCard
import app.slabless.data.db.entity.CardCondition
import com.google.common.truth.Truth.assertThat
import org.junit.Test

class PickerSearchTest {

    private fun copy(id: Long, name: String, code: String, number: String, variant: String? = "Normal", binder: String? = null) = OwnedCard(
        itemId = id, cardId = "c$id", name = name, setName = "Some Set", setCode = code, displayNumber = number,
        imageUrl = null, variantId = "", variantLabel = variant, binderName = binder, quantity = 1,
        condition = CardCondition.NEAR_MINT, purchasePriceCents = null, latestPriceCents = null, latestPriceCurrency = null,
        dateAdded = 0,
    )

    private val cards = listOf(
        copy(1, "Sparkmouse", "30C", "050/128"),
        copy(2, "Sparkmouse ex", "30C", "150/128", "Holo"),
        copy(3, "Velvetail ex", "CRI", "119/086", binder = "Trade binder"),
        copy(4, "Bellécour", "DLR", "017/103"),
    )

    @Test
    fun `nothing typed shows every card`() {
        assertThat(PickerSearch.filter(cards, "  ")).isEqualTo(cards)
    }

    @Test
    fun `every word has to appear, in any field and any order`() {
        assertThat(PickerSearch.filter(cards, "spark ex").map { it.itemId }).containsExactly(2L)
        assertThat(PickerSearch.filter(cards, "30c").map { it.itemId }).containsExactly(1L, 2L)
        assertThat(PickerSearch.filter(cards, "holo 30C").map { it.itemId }).containsExactly(2L)
        assertThat(PickerSearch.filter(cards, "trade").map { it.itemId }).containsExactly(3L)
    }

    @Test
    fun `numbers match with or without their zeros, accents don't matter`() {
        assertThat(PickerSearch.filter(cards, "50").map { it.itemId }).containsExactly(1L, 2L)
        assertThat(PickerSearch.filter(cards, "050/128").map { it.itemId }).containsExactly(1L)
        assertThat(PickerSearch.filter(cards, "bellecour").map { it.itemId }).containsExactly(4L)
        assertThat(PickerSearch.filter(cards, "nothing like it")).isEmpty()
    }
}

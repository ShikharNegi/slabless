package app.slabless.data.collection

import app.slabless.data.db.entity.BinderEntity
import app.slabless.data.db.entity.CardCondition
import com.google.common.truth.Truth.assertThat
import org.junit.Test

class BinderCoversTest {

    private fun owned(cardId: String, binder: Long?, price: Long?, currency: String = "EUR", added: Long = 1) = OwnedCard(
        itemId = added, cardId = cardId, name = cardId, setName = "Set", setCode = null, displayNumber = "1/100",
        imageUrl = "pic-$cardId", variantId = "", variantLabel = null, binderId = binder, quantity = 1,
        condition = CardCondition.NEAR_MINT, purchasePriceCents = null, latestPriceCents = price,
        latestPriceCurrency = if (price == null) null else currency, dateAdded = added,
    )

    private val binder = BinderEntity(id = 7, name = "Holo", color = "blue", sortOrder = 0, createdAt = 0)
    private val cards = listOf(
        owned("cheap", 7, 50),
        owned("dear", 7, 900),
        owned("usd", 7, 5_000, currency = "USD"),
        owned("elsewhere", 8, 9_999),
        owned("unsorted", null, 9_999),
    )

    @Test
    fun `automatic is the binder's most valuable card in euros`() {
        assertThat(BinderCovers.cover(binder, cards)?.cardId).isEqualTo("dear")
    }

    @Test
    fun `a chosen card is shown while it is in the binder`() {
        assertThat(BinderCovers.cover(binder.copy(coverCardId = "cheap"), cards)?.cardId).isEqualTo("cheap")
        assertThat(BinderCovers.automatic(binder.copy(coverCardId = "cheap"), cards)?.cardId).isEqualTo("dear")
    }

    @Test
    fun `a chosen card that left the binder falls back to automatic`() {
        assertThat(BinderCovers.cover(binder.copy(coverCardId = "elsewhere"), cards)?.cardId).isEqualTo("dear")
    }

    @Test
    fun `ties go to the newest card, and an empty binder has no cover`() {
        val tied = listOf(owned("old", 7, null, added = 1), owned("new", 7, null, added = 5))
        assertThat(BinderCovers.cover(binder, tied)?.cardId).isEqualTo("new")
        assertThat(BinderCovers.cover(binder, emptyList())).isNull()
    }
}

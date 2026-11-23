package app.slabless.data.collection

import app.slabless.data.db.entity.CardCondition
import com.google.common.truth.Truth.assertThat
import org.junit.Test

class CollectionGroupingTest {

    private fun owned(
        itemId: Long, cardId: String, name: String, set: String, number: String,
        qty: Int = 1, price: Long? = null, currency: String? = "EUR", added: Long = itemId, variant: String = "n",
    ) = OwnedCard(
        itemId = itemId, cardId = cardId, name = name, setName = set, setCode = null, displayNumber = number,
        imageUrl = null, variantId = variant, variantLabel = variant, quantity = qty, condition = CardCondition.NEAR_MINT,
        purchasePriceCents = null, latestPriceCents = price, latestPriceCurrency = if (price == null) null else currency, dateAdded = added,
    )

    private val cards = listOf(
        owned(1, "a", "Zeta", "Bravo Set", "10/100", qty = 2, price = 100, added = 10),
        owned(2, "b", "Alpha", "Alpha Set", "TG12/TG30", price = 50, added = 30),
        owned(3, "a", "Zeta", "Bravo Set", "10/100", qty = 1, price = 900, added = 20, variant = "r"),
        owned(4, "c", "Mid", "Bravo Set", "2/100", price = 7, currency = "USD", added = 5),
    )

    @Test
    fun `copies of the same card are grouped, newest entry first`() {
        val groups = CollectionGrouping.group(cards, CollectionSort.RECENT)
        val zeta = groups.first { it.cardId == "a" }
        assertThat(zeta.entries.map { it.itemId }).containsExactly(3L, 1L).inOrder()
        assertThat(zeta.totalQuantity).isEqualTo(3)
        assertThat(zeta.valueEurCents).isEqualTo(2 * 100 + 900)
    }

    @Test
    fun `USD-only cards have no EUR value`() {
        val mid = CollectionGrouping.group(cards, CollectionSort.RECENT).first { it.cardId == "c" }
        assertThat(mid.hasAnyEurPrice).isFalse()
        assertThat(mid.valueEurCents).isEqualTo(0)
    }

    @Test
    fun `sorts by recent, value, name and set`() {
        fun order(sort: CollectionSort) = CollectionGrouping.group(cards, sort).map { it.cardId }
        assertThat(order(CollectionSort.RECENT)).containsExactly("b", "a", "c").inOrder()
        assertThat(order(CollectionSort.VALUE)).containsExactly("a", "b", "c").inOrder()
        assertThat(order(CollectionSort.NAME)).containsExactly("b", "c", "a").inOrder()
        assertThat(order(CollectionSort.SET)).containsExactly("b", "c", "a").inOrder() // Bravo: 2 before 10
    }
}

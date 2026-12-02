package app.slabless.data.db

import android.database.sqlite.SQLiteConstraintException
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.cash.turbine.test
import app.slabless.data.db.entity.CardCondition
import app.slabless.data.db.entity.CollectionItemEntity
import app.slabless.data.db.entity.PriceSource
import app.slabless.testing.card
import app.slabless.testing.inMemoryDatabase
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CollectionDaoTest {

    private val db = inMemoryDatabase()
    private val cards = db.cardDao()
    private val items = db.collectionDao()
    private val prices = db.priceHistoryDao()

    @After fun tearDown() = db.close()

    private suspend fun own(cardId: String, quantity: Int = 1, addedAt: Long = 0) =
        items.insert(CollectionItemEntity(cardId = cardId, quantity = quantity, dateAdded = addedAt))

    @Test
    fun `recent items are newest first, limited, and joined with their card`() = runTest {
        cards.insertIfAbsent(card("a-1", setId = "a"))
        cards.insertIfAbsent(card("b-2", setId = "b"))
        own("a-1", addedAt = 100)
        own("b-2", addedAt = 300)
        own("a-1", addedAt = 200)

        val recent = items.observeRecent(limit = 2).first()
        assertThat(recent.map { it.item.dateAdded }).containsExactly(300L, 200L).inOrder()
        assertThat(recent.first().card.id).isEqualTo("b-2")
    }

    @Test
    fun `totals count copies, distinct sets, and only value matching currency`() = runTest {
        cards.insertIfAbsent(card("a-1", setId = "a"))
        cards.insertIfAbsent(card("a-2", setId = "a"))
        cards.insertIfAbsent(card("b-1", setId = "b"))
        cards.updateLatestPrice("a-1", 500, "EUR", PriceSource.CARDMARKET, 0)
        cards.updateLatestPrice("a-2", 250, "EUR", PriceSource.CARDMARKET, 0)
        cards.updateLatestPrice("b-1", 9_999, "USD", PriceSource.TCGPLAYER, 0)
        own("a-1", quantity = 3)
        own("a-2")
        own("b-1")

        val totals = items.observeTotalsEur().first()
        assertThat(totals.totalValueCents).isEqualTo(3 * 500 + 250)
        assertThat(totals.cardCount).isEqualTo(5)
        assertThat(totals.setCount).isEqualTo(2)
    }

    @Test
    fun `totals are zero for an empty collection`() = runTest {
        val totals = items.observeTotalsEur().first()
        assertThat(totals.totalValueCents).isEqualTo(0)
        assertThat(totals.cardCount).isEqualTo(0)
        assertThat(totals.setCount).isEqualTo(0)
    }

    @Test
    fun `value on a past day uses the latest price on or before that day, else the first one`() = runTest {
        cards.insertIfAbsent(card("a-1"))
        cards.insertIfAbsent(card("a-2"))
        own("a-1", quantity = 2)
        own("a-2")
        prices.record("a-1", PriceSource.CARDMARKET, 100, "EUR", day = 10)
        prices.record("a-1", PriceSource.CARDMARKET, 150, "EUR", day = 15)
        prices.record("a-1", PriceSource.TCGPLAYER, 9_000, "USD", day = 12) // ignored: other source
        prices.record("a-2", PriceSource.CARDMARKET, 40, "EUR", day = 20)   // first priced after day 12: held at 40

        assertThat(items.observeValueOnDay(12, PriceSource.CARDMARKET, "EUR").first()).isEqualTo(240)
        assertThat(items.observeValueOnDay(20, PriceSource.CARDMARKET, "EUR").first()).isEqualTo(340)
        // before any price: each copy is held at its first price (2 × 100 + 40)
        assertThat(items.observeValueOnDay(5, PriceSource.CARDMARKET, "EUR").first()).isEqualTo(240)
    }

    @Test
    fun `flows re-emit when the collection changes`() = runTest {
        cards.insertIfAbsent(card("a-1"))
        items.observeTotalsEur().test {
            assertThat(awaitItem().cardCount).isEqualTo(0)
            val id = own("a-1", quantity = 2)
            assertThat(awaitItem().cardCount).isEqualTo(2)
            items.deleteById(id)
            assertThat(awaitItem().cardCount).isEqualTo(0)
        }
    }

    @Test
    fun `update changes quantity and condition`() = runTest {
        cards.insertIfAbsent(card("a-1"))
        val id = own("a-1")
        items.update(items.getById(id)!!.copy(quantity = 4, condition = CardCondition.PLAYED))
        val stored = items.getById(id)!!
        assertThat(stored.quantity).isEqualTo(4)
        assertThat(stored.condition).isEqualTo(CardCondition.PLAYED)
    }

    @Test
    fun `items require an existing card and block deleting an owned card`() = runTest {
        assertThrows(SQLiteConstraintException::class.java) {
            kotlinx.coroutines.runBlocking { own("missing") }
        }
        cards.insertIfAbsent(card("a-1"))
        own("a-1")
        assertThrows(SQLiteConstraintException::class.java) {
            kotlinx.coroutines.runBlocking { cards.deleteById("a-1") }
        }
    }

    @Test
    fun `quantity below one is rejected`() {
        assertThrows(IllegalArgumentException::class.java) {
            CollectionItemEntity(cardId = "x", quantity = 0, dateAdded = 0)
        }
    }
}

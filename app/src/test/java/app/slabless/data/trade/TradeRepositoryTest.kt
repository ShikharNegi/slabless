package app.slabless.data.trade

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.slabless.data.backup.BackupRepository
import app.slabless.data.cards.SearchHit
import app.slabless.data.collection.CollectionRepository
import app.slabless.testing.MutableClock
import app.slabless.testing.card
import app.slabless.testing.inMemoryDatabase
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class TradeRepositoryTest {

    private val db = inMemoryDatabase()
    private val clock = MutableClock()
    private val collection = CollectionRepository(db, clock)
    private val trades = TradeRepository(db, collection, clock)

    @After fun tearDown() = db.close()

    private suspend fun ownedIds(): Map<String, Long> = collection.observeCollection().first().associate { it.cardId to it.itemId }

    private val hit = SearchHit("w-1", "Wanted Card", "Some Set", "SMS", "12/100", "https://img/w-1", null, null, 0)

    @Test
    fun `offers come in the order added, one copy each, clamped to what the row still holds`() = runTest {
        collection.addToCollection(card("a-1", name = "Alpha"), quantity = 3)
        collection.addToCollection(card("b-1", name = "Beta", setId = "b"), quantity = 1)
        val ids = ownedIds()
        trades.addOffers(listOf(ids.getValue("b-1"), ids.getValue("a-1")))
        trades.addOffers(listOf(ids.getValue("b-1"))) // already on: unchanged
        var sheet = trades.observeSheet().first()
        assertThat(sheet.offers.map { it.card.cardId to it.quantity }).containsExactly("b-1" to 1, "a-1" to 1).inOrder()

        trades.setOfferQuantity(ids.getValue("a-1"), 3)
        collection.decrement(ids.getValue("a-1")) // the row shrinks to 2
        sheet = trades.observeSheet().first()
        assertThat(sheet.offers.first { it.card.cardId == "a-1" }.quantity).isEqualTo(2)

        trades.setOfferQuantity(ids.getValue("b-1"), 0)
        assertThat(trades.observeSheet().first().offers.map { it.card.cardId }).containsExactly("a-1")
    }

    @Test
    fun `removing a copy from the collection takes it off the sheet`() = runTest {
        collection.addToCollection(card("a-1"), quantity = 1)
        val id = ownedIds().getValue("a-1")
        trades.addOffers(listOf(id))
        collection.removeItem(id)
        assertThat(trades.observeSheet().first().offers).isEmpty()
        assertThat(db.tradeDao().offers()).isEmpty()
    }

    @Test
    fun `wants come from search or a card page, and the card page toggles them`() = runTest {
        trades.addWant(hit)
        clock.advanceDays(1)
        val c = card("c-1", name = "Gamma", number = "7", total = 50)
        trades.toggleWant(c)
        var wants = trades.observeSheet().first().wants
        assertThat(wants.map { it.name to it.number }).containsExactly("Wanted Card" to "12/100", "Gamma" to "7/50").inOrder()
        assertThat(trades.observeWanted("c-1").first()).isTrue()

        trades.toggleWant(c)
        assertThat(trades.observeWanted("c-1").first()).isFalse()
        trades.removeWant("w-1")
        wants = trades.observeSheet().first().wants
        assertThat(wants).isEmpty()
    }

    @Test
    fun `the sheet goes into backups and comes back with the copies`() = runTest {
        collection.addToCollection(card("a-1"), quantity = 2)
        val id = ownedIds().getValue("a-1")
        trades.addOffers(listOf(id))
        trades.setOfferQuantity(id, 2)
        trades.addWant(hit)
        val backups = BackupRepository(ApplicationProvider.getApplicationContext(), db, clock, Dispatchers.Unconfined)
        val text = backups.encode(backups.build())

        val fresh = inMemoryDatabase()
        try {
            val target = BackupRepository(ApplicationProvider.getApplicationContext(), fresh, clock, Dispatchers.Unconfined)
            target.restore(target.decode(text))
            val sheet = TradeRepository(fresh, CollectionRepository(fresh, clock), clock).observeSheet().first()
            assertThat(sheet.offers.map { it.card.cardId to it.quantity }).containsExactly("a-1" to 2)
            assertThat(sheet.wants.map { it.cardId to it.picture }).containsExactly("w-1" to "https://img/w-1")
        } finally {
            fresh.close()
        }
    }

    @Test
    fun `a backup from before the trade sheet keeps what is looked for`() = runTest {
        trades.addWant(hit)
        val backups = BackupRepository(ApplicationProvider.getApplicationContext(), db, clock, Dispatchers.Unconfined)
        val old = backups.build().copy(version = 10, tradeWants = emptyList())
        backups.restore(old)
        assertThat(trades.observeSheet().first().wants.map { it.cardId }).containsExactly("w-1")
    }
}

package app.slabless.data.collection

import androidx.test.ext.junit.runners.AndroidJUnit4
import app.slabless.data.db.entity.CardCondition
import app.slabless.data.db.entity.PriceSource
import app.slabless.testing.MutableClock
import app.slabless.testing.card
import app.slabless.testing.inMemoryDatabase
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CollectionRepositoryTest {

    private val db = inMemoryDatabase()
    private val clock = MutableClock()
    private val repo = CollectionRepository(db, clock)

    @After fun tearDown() = db.close()

    @Test
    fun `adding a card creates the card row and an owned copy`() = runTest {
        repo.addToCollection(card(), quantity = 2, condition = CardCondition.EXCELLENT, purchasePriceCents = 450)
        val owned = repo.observeRecentlyAdded().first().single()
        assertThat(owned.name).isEqualTo("Sample Card")
        assertThat(owned.displayNumber).isEqualTo("25/165")
        assertThat(owned.quantity).isEqualTo(2)
        assertThat(owned.condition).isEqualTo(CardCondition.EXCELLENT)
        assertThat(owned.dateAdded).isEqualTo(clock.millis())
    }

    @Test
    fun `adding the same printing again keeps its price and adds a second copy`() = runTest {
        repo.addToCollection(card())
        repo.recordPrice("sv03.5-025", PriceSource.CARDMARKET, 800, "EUR")
        repo.addToCollection(card(name = "Updated name"), condition = CardCondition.PLAYED)

        val all = repo.observeCollection().first()
        assertThat(all).hasSize(2)
        assertThat(all.map { it.name }.toSet()).containsExactly("Updated name")
        assertThat(all.map { it.latestPriceCents }.toSet()).containsExactly(800L)
    }

    @Test
    fun `display number falls back when set total is unknown`() = runTest {
        repo.addToCollection(card(id = "promo-1", number = "SVP049", total = null))
        assertThat(repo.observeRecentlyAdded().first().single().displayNumber).isEqualTo("SVP049")
    }

    @Test
    fun `cardmarket is primary - tcgplayer only fills in when cardmarket is missing`() = runTest {
        repo.addToCollection(card())
        repo.recordPrice("sv03.5-025", PriceSource.TCGPLAYER, 1_000, "USD")
        assertThat(db.cardDao().getById("sv03.5-025")!!.latestPriceSource).isEqualTo(PriceSource.TCGPLAYER)

        repo.recordPrice("sv03.5-025", PriceSource.CARDMARKET, 900, "EUR")
        repo.recordPrice("sv03.5-025", PriceSource.TCGPLAYER, 1_100, "USD")
        val stored = db.cardDao().getById("sv03.5-025")!!
        assertThat(stored.latestPriceSource).isEqualTo(PriceSource.CARDMARKET)
        assertThat(stored.latestPriceCents).isEqualTo(900)
        assertThat(db.priceHistoryDao().getForCard("sv03.5-025")).hasSize(2) // same day: 1 per source
    }

    @Test
    fun `summary totals EUR value and weekly change`() = runTest {
        repo.addToCollection(card("a-1", setId = "a"), quantity = 2)
        repo.addToCollection(card("b-1", setId = "b"))
        repo.recordPrice("a-1", PriceSource.CARDMARKET, 1_000, "EUR")
        repo.recordPrice("b-1", PriceSource.CARDMARKET, 500, "EUR")

        // No history a week back yet: no weekly change.
        val first = repo.observeSummary().first()
        assertThat(first.totalValueCents).isEqualTo(2_500)
        assertThat(first.weeklyChangeCents).isNull()
        assertThat(first.cardCount).isEqualTo(3)
        assertThat(first.setCount).isEqualTo(2)

        clock.advanceDays(7)
        repo.recordPrice("a-1", PriceSource.CARDMARKET, 1_200, "EUR")
        val later = repo.observeSummary().first()
        assertThat(later.totalValueCents).isEqualTo(2_900)
        assertThat(later.weeklyChangeCents).isEqualTo(400)
    }

    @Test
    fun `prices refresh at most once a day`() = runTest {
        repo.addToCollection(card())
        assertThat(repo.needsPriceRefresh(db.cardDao().getById("sv03.5-025")!!)).isTrue()
        repo.recordPrice("sv03.5-025", PriceSource.CARDMARKET, 100, "EUR")
        assertThat(repo.needsPriceRefresh(db.cardDao().getById("sv03.5-025")!!)).isFalse()
        clock.advanceDays(1)
        assertThat(repo.needsPriceRefresh(db.cardDao().getById("sv03.5-025")!!)).isTrue()
    }

    @Test
    fun `removing an item keeps the cached card and its history`() = runTest {
        val id = repo.addToCollection(card())
        repo.recordPrice("sv03.5-025", PriceSource.CARDMARKET, 100, "EUR")
        repo.removeItem(id)
        assertThat(repo.observeCollection().first()).isEmpty()
        assertThat(db.cardDao().getById("sv03.5-025")).isNotNull()
        assertThat(db.priceHistoryDao().getForCard("sv03.5-025")).hasSize(1)
    }
}

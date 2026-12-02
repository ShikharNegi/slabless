package app.slabless.data.value

import androidx.test.ext.junit.runners.AndroidJUnit4
import app.slabless.data.collection.CollectionRepository
import app.slabless.data.collection.OwnedCard
import app.slabless.data.db.dao.DayPrice
import app.slabless.data.db.entity.CardCondition
import app.slabless.data.db.entity.PriceSource
import app.slabless.testing.MutableClock
import app.slabless.testing.card
import app.slabless.testing.inMemoryDatabase
import com.google.common.truth.Truth.assertThat
import java.time.LocalDate
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith

class ValueHistoryTest {

    private fun owned(cardId: String, quantity: Int = 1, variant: String = "") = OwnedCard(
        itemId = 0, cardId = cardId, name = cardId, setName = "S", setCode = "S", displayNumber = "1/10", imageUrl = null,
        variantId = variant, variantLabel = null, quantity = quantity, condition = CardCondition.NEAR_MINT, purchasePriceCents = null,
        latestPriceCents = null, latestPriceCurrency = "EUR", dateAdded = 0,
    )

    @Test
    fun `values the cards owned today at each day's price, held at the first price before it`() {
        val prices = listOf(
            DayPrice("a", "", 10, 100), DayPrice("a", "", 12, 130),
            DayPrice("b", "", 11, 50), // b was first priced on day 11: held at 50 before
        )
        val s = ValueHistory.build(listOf(owned("a", quantity = 2), owned("b")), prices, fromDay = 10, toDay = 13, trackedSince = 10)
        assertThat(s.values).containsExactly(250L, 250L, 310L, 310L).inOrder()
        assertThat(s.change).isEqualTo(60)
        assertThat(s.high to s.low).isEqualTo(310L to 250L)
        assertThat(s.partial).isFalse()
        assertThat(s.moves.single().cardId).isEqualTo("a")
        assertThat(s.moves.single().deltaPerCopyCents).isEqualTo(30) // per copy, not × 2
        assertThat(s.moves.single().copies).isEqualTo(2)
    }

    @Test
    fun `tracking that started inside the period is marked and moves count from then`() {
        val prices = listOf(DayPrice("a", "", 25, 100), DayPrice("a", "", 30, 80))
        val s = ValueHistory.build(listOf(owned("a")), prices, fromDay = 0, toDay = 30, trackedSince = 25)
        assertThat(s.partial).isTrue()
        assertThat(s.values.first()).isEqualTo(100) // level before tracking started
        assertThat(s.moves.single().deltaPerCopyCents).isEqualTo(-20)
    }

    @Test
    fun `biggest moves are the five largest, rises first`() {
        val ids = listOf("a" to 5L, "b" to -40L, "c" to 30L, "d" to -1L, "e" to 12L, "f" to 2L, "g" to 0L)
        val prices = ids.flatMap { (id, d) -> listOf(DayPrice(id, "", 0, 100), DayPrice(id, "", 1, 100 + d)) }
        val s = ValueHistory.build(ids.map { owned(it.first) }, prices, fromDay = 0, toDay = 1, trackedSince = 0)
        assertThat(s.moves.map { it.cardId }).containsExactly("c", "e", "a", "f", "b").inOrder()
    }

    @Test
    fun `no prices gives a flat zero line and nothing to draw`() {
        val s = ValueHistory.build(listOf(owned("a")), emptyList(), fromDay = 0, toDay = 3, trackedSince = null)
        assertThat(s.values).containsExactly(0L, 0L, 0L, 0L)
        assertThat(s.hasLine).isFalse()
        assertThat(s.moves).isEmpty()
    }
}

@RunWith(AndroidJUnit4::class)
class ValueHistoryRepositoryTest {

    private val db = inMemoryDatabase()
    private val clock = MutableClock()
    private val collection = CollectionRepository(db, clock)
    private val repo = ValueHistoryRepository(db, collection, clock)

    @After fun tearDown() = db.close()

    @Test
    fun `reads owned printings' Cardmarket history, starting from the price before the period`() = runTest {
        collection.addToCollection(card("a-1"), quantity = 2)
        collection.recordPrice("a-1", PriceSource.CARDMARKET, 100, "EUR") // day 0
        collection.recordPrice("a-1", PriceSource.TCGPLAYER, 9_999, "USD") // ignored
        repeat(40) {
            clock.advanceDays(1)
            collection.recordPrice("a-1", PriceSource.CARDMARKET, 100L + it + 1, "EUR")
        }
        val s = repo.observe(30).first()
        val today = LocalDate.now(clock).toEpochDay()
        assertThat(s.toDay).isEqualTo(today)
        assertThat(s.values).hasSize(31)
        assertThat(s.values.first()).isEqualTo(2 * 110L) // the price on the first day of the period
        assertThat(s.values.last()).isEqualTo(2 * 140L)
        assertThat(s.partial).isFalse()
        assertThat(s.trackedSince).isEqualTo(today - 40)
    }

    @Test
    fun `a card added this week is not a gain this week`() = runTest {
        collection.addToCollection(card("a-1"))
        collection.recordPrice("a-1", PriceSource.CARDMARKET, 1_000, "EUR")
        clock.advanceDays(8)
        collection.addToCollection(card("b-1", setId = "b"))
        collection.recordPrice("b-1", PriceSource.CARDMARKET, 5_000, "EUR")
        val summary = collection.observeSummary().first()
        assertThat(summary.totalValueCents).isEqualTo(6_000)
        assertThat(summary.weeklyChangeCents).isEqualTo(0) // was +5,000 before: b-1 had no price a week ago
        assertThat(repo.observe(30).first().change).isEqualTo(0)
    }
}

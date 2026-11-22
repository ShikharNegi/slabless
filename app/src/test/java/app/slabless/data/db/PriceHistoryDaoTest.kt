package app.slabless.data.db

import androidx.test.ext.junit.runners.AndroidJUnit4
import app.slabless.data.db.entity.PriceSource
import app.slabless.testing.card
import app.slabless.testing.inMemoryDatabase
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PriceHistoryDaoTest {

    private val db = inMemoryDatabase()
    private val prices = db.priceHistoryDao()

    @After fun tearDown() = db.close()

    @Test
    fun `one row per card, source and day - later value wins`() = runTest {
        db.cardDao().insertIfAbsent(card("a-1"))
        prices.record("a-1", PriceSource.CARDMARKET, 100, "EUR", day = 1)
        prices.record("a-1", PriceSource.CARDMARKET, 120, "EUR", day = 1)
        prices.record("a-1", PriceSource.TCGPLAYER, 130, "USD", day = 1)
        prices.record("a-1", PriceSource.CARDMARKET, 140, "EUR", day = 2)

        val history = prices.getForCard("a-1")
        assertThat(history.map { Triple(it.recordedDay, it.source, it.priceCents) }).containsExactly(
            Triple(1L, PriceSource.CARDMARKET, 120L),
            Triple(1L, PriceSource.TCGPLAYER, 130L),
            Triple(2L, PriceSource.CARDMARKET, 140L),
        ).inOrder()
    }

    @Test
    fun `observeForCard filters by source in date order`() = runTest {
        db.cardDao().insertIfAbsent(card("a-1"))
        prices.record("a-1", PriceSource.CARDMARKET, 300, "EUR", day = 3)
        prices.record("a-1", PriceSource.CARDMARKET, 100, "EUR", day = 1)
        prices.record("a-1", PriceSource.TCGPLAYER, 999, "USD", day = 2)
        assertThat(prices.observeForCard("a-1", PriceSource.CARDMARKET).first().map { it.priceCents })
            .containsExactly(100L, 300L).inOrder()
    }

    @Test
    fun `history is deleted with its card`() = runTest {
        db.cardDao().insertIfAbsent(card("a-1"))
        prices.record("a-1", PriceSource.CARDMARKET, 100, "EUR", day = 1)
        db.cardDao().deleteById("a-1")
        assertThat(prices.getForCard("a-1")).isEmpty()
    }
}

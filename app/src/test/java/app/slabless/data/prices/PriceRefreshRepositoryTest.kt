package app.slabless.data.prices

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.work.ListenableWorker
import androidx.work.WorkerFactory
import androidx.work.WorkerParameters
import androidx.work.testing.TestListenableWorkerBuilder
import app.slabless.data.cards.CardCache
import app.slabless.data.cards.SetRepository
import app.slabless.data.collection.CollectionRepository
import app.slabless.data.db.entity.PriceSource
import app.slabless.data.prices.PriceRefreshRepository.CardFetch
import app.slabless.testing.FakeTcgdex
import app.slabless.testing.FakeTcgdex.Companion.card
import app.slabless.testing.MutableClock
import app.slabless.testing.inMemoryDatabase
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PriceRefreshRepositoryTest {

    private val db = inMemoryDatabase()
    private val clock = MutableClock()
    private val tcgdex = FakeTcgdex()
    private val api = tcgdex.api()
    private val cache = CardCache(db, SetRepository(api, db.setDao(), clock), clock)
    private val refresh = PriceRefreshRepository(api, cache, db, clock, pacingMillis = 0)
    private val collection = CollectionRepository(db, clock)

    @After fun tearDown() { db.close(); tcgdex.close() }

    /** A card with a normal and a reverse variant at the given Cardmarket prices. */
    private fun remoteCard(id: String, normal: String, reverse: String) = card(id, "1", "Card $id", "s1", "Set", 100).replace(
        "\"newField\":\"ignored\"",
        "\"variants_detailed\":[" +
            "{\"type\":\"normal\",\"variantId\":\"n\",\"pricing\":{\"cardmarket\":{\"unit\":\"EUR\",\"trend\":$normal,\"trend-holo\":$reverse,\"avg7\":$normal,\"avg30\":$normal,\"avg7-holo\":$reverse}}}," +
            "{\"type\":\"reverse\",\"variantId\":\"r\",\"pricing\":{\"cardmarket\":{\"unit\":\"EUR\",\"trend\":$normal,\"trend-holo\":$reverse,\"avg7\":$normal,\"avg7-holo\":$reverse,\"avg30-holo\":$reverse}}}]",
    )

    /** Adds an owned copy the way scanning would: card + variants cached first. */
    private suspend fun own(id: String, variant: String, normal: String = "1.00", reverse: String = "5.00") {
        tcgdex.routes["cards/$id"] = 200 to remoteCard(id, normal, reverse)
        val stored = cache.store(listOf(api.card(id))).single().match
        collection.addMatch(stored, 1, app.slabless.data.db.entity.CardCondition.NEAR_MINT, null, variantId = variant)
    }

    @Test
    fun `refreshes owned cards older than a day and records history per owned variant`() = runTest {
        own("a", "r")
        clock.advanceDays(1)
        tcgdex.routes["cards/a"] = 200 to remoteCard("a", "1.10", "6.25")

        val result = refresh.refreshStale()
        assertThat(result).isEqualTo(RefreshResult(refreshed = 1, remaining = 0, outcome = RefreshResult.Outcome.DONE))
        val variant = db.cardVariantDao().get("a", "r")!!
        assertThat(variant.cardmarketEurCents).isEqualTo(625)
        assertThat(variant.cardmarketAvg7Cents).isEqualTo(625)
        assertThat(variant.cardmarketAvg30Cents).isEqualTo(625)
        val history = db.priceHistoryDao().getForCard("a").filter { it.source == PriceSource.CARDMARKET }
        assertThat(history.map { it.variantId to it.priceCents }).containsExactly("r" to 500L, "r" to 625L).inOrder()
        assertThat(db.cardDao().getById("a")!!.latestPriceCents).isEqualTo(110) // headline = normal variant
    }

    @Test
    fun `a new set's placeholder printing is dropped and its copies take the card's own price`() = runTest {
        // TCGdex before a new set's printings are worked out (Delta Reign, Dec 2026): one priceless placeholder
        // printing, the price only on the card itself
        val placeholder = card("me06-120", "120", "Placeholder card", "me06", "New set", 103, pricing = FakeTcgdex.PRICING).replace(
            "\"newField\":\"ignored\"", "\"variants_detailed\":[{\"type\":\"normal\",\"size\":\"standard\",\"variantId\":\"generated\"}]",
        )
        tcgdex.routes["cards/me06-120"] = 200 to placeholder
        val stored = cache.store(listOf(api.card("me06-120"))).single().match
        assertThat(stored.variants).isEmpty() // works like a card without printing details
        assertThat(stored.cardmarketEurCents).isEqualTo(285)
        // a copy saved by an older version, tied to the placeholder
        db.cardVariantDao().upsertAll(listOf(app.slabless.data.db.entity.CardVariantEntity("me06-120", "generated", "normal", "Normal", 0)))
        collection.addMatch(stored, 1, app.slabless.data.db.entity.CardCondition.NEAR_MINT, null, variantId = "generated")
        db.cardDao().updateLatestPrice("me06-120", 1, "EUR", PriceSource.CARDMARKET, clock.millis())
        db.cardDao().markPriceChecked("me06-120", clock.millis()) // checked minutes ago, as on the owner's phone

        // fetched again at once despite the once-a-day rule, because the placeholder is still stored
        assertThat(refresh.refreshStale().refreshed).isEqualTo(1)
        assertThat(db.cardVariantDao().forCard("me06-120")).isEmpty()
        assertThat(db.collectionDao().copiesOf("me06-120").map { it.variantId }).containsExactly("")
        assertThat(db.cardDao().getById("me06-120")!!.latestPriceCents).isEqualTo(285)
    }

    @Test
    fun `cards refreshed within a day are skipped`() = runTest {
        own("a", "n")
        val before = tcgdex.server.requestCount
        assertThat(refresh.refreshStale().refreshed).isEqualTo(0)
        assertThat(tcgdex.server.requestCount).isEqualTo(before)
    }

    @Test
    fun `cards nobody owns are not refreshed`() = runTest {
        tcgdex.routes["cards/x"] = 200 to remoteCard("x", "1", "2")
        cache.store(listOf(api.card("x")))
        clock.advanceDays(2)
        assertThat(refresh.refreshStale().refreshed).isEqualTo(0)
    }

    @Test
    fun `stops when offline or the service is down, keeping what was done`() = runTest {
        own("a", "n"); own("b", "n")
        clock.advanceDays(1)
        tcgdex.failAll = 503
        assertThat(refresh.refreshStale()).isEqualTo(RefreshResult(0, 2, RefreshResult.Outcome.SERVER_UNAVAILABLE))
        tcgdex.server.close()
        assertThat(refresh.refreshStale().outcome).isEqualTo(RefreshResult.Outcome.OFFLINE)
    }

    @Test
    fun `offline, a card from a set's list on the phone is stored without prices so it can be added`() = runTest {
        db.setCardDao().insertAll(listOf(app.slabless.data.db.entity.SetCardEntity("s1-7", "s1", "007", "Leafling", "https://img/s1/7", 6)))
        tcgdex.server.close()

        assertThat(refresh.ensureFresh("s1-7")).isEqualTo(CardFetch.OFFLINE)
        val stored = db.cardDao().getById("s1-7")!!
        assertThat(stored.name).isEqualTo("Leafling")
        assertThat(stored.number).isEqualTo("007")
        assertThat(stored.imageSmallUrl).isEqualTo("https://img/s1/7/low.webp")
        assertThat(stored.priceUpdatedAt).isNull()
        // a card in no list stays unavailable
        assertThat(refresh.ensureFresh("s9-1")).isEqualTo(CardFetch.OFFLINE)
        assertThat(db.cardDao().getById("s9-1")).isNull()
    }

    @Test
    fun `once added offline, the next refresh online fills in its prices`() = runTest {
        db.setCardDao().insertAll(listOf(app.slabless.data.db.entity.SetCardEntity("a", "s1", "1", "Card a", null, 0)))
        tcgdex.failAll = 503
        assertThat(refresh.ensureFresh("a")).isEqualTo(CardFetch.FAILED)
        collection.addOneOfVariant("a", "")
        tcgdex.failAll = null
        tcgdex.routes["cards/a"] = 200 to remoteCard("a", "1.00", "5.00")

        assertThat(refresh.refreshStale().refreshed).isEqualTo(1)
        assertThat(db.cardDao().getById("a")!!.latestPriceCents).isEqualTo(100)
    }

    @Test
    fun `a card gone from TCGdex is marked checked instead of retried every run`() = runTest {
        own("a", "n")
        clock.advanceDays(1)
        tcgdex.routes.remove("cards/a")
        assertThat(refresh.refreshStale()).isEqualTo(RefreshResult(0, 0, RefreshResult.Outcome.DONE))
        assertThat(db.cardDao().ownedCardsNeedingPrices(clock.millis() - 1000)).isEmpty()
    }

    @Test
    fun `large collections are spread over several runs`() = runTest {
        own("a", "n"); own("b", "n"); own("c", "n")
        clock.advanceDays(1)
        assertThat(refresh.refreshStale(maxCards = 2)).isEqualTo(RefreshResult(2, 1, RefreshResult.Outcome.DONE))
        assertThat(refresh.refreshStale(maxCards = 2)).isEqualTo(RefreshResult(1, 0, RefreshResult.Outcome.DONE))
    }

    @Test
    fun `worker retries while offline and succeeds otherwise`() = runTest {
        own("a", "n")
        clock.advanceDays(1)
        val factory = object : WorkerFactory() {
            override fun createWorker(appContext: Context, workerClassName: String, workerParameters: WorkerParameters): ListenableWorker =
                PriceRefreshWorker(appContext, workerParameters, refresh, app.slabless.data.cards.CardNames(db, tcgdex.languages()))
        }
        fun worker() = TestListenableWorkerBuilder<PriceRefreshWorker>(ApplicationProvider.getApplicationContext())
            .setWorkerFactory(factory).build()
        tcgdex.failAll = 503
        assertThat(worker().doWork()).isEqualTo(ListenableWorker.Result.retry())
        tcgdex.failAll = null
        assertThat(worker().doWork()).isEqualTo(ListenableWorker.Result.success())
    }
}

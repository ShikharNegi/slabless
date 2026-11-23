package app.slabless.data.collection

import androidx.test.ext.junit.runners.AndroidJUnit4
import app.slabless.data.cards.CardMatch
import app.slabless.data.db.entity.CardCondition
import app.slabless.data.db.entity.CardVariantEntity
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
class CollectionVariantsTest {

    private val db = inMemoryDatabase()
    private val clock = MutableClock()
    private val repo = CollectionRepository(db, clock)

    private val c = card("s1-7", name = "Leafling", number = "7", total = 100)
    private fun variant(id: String, label: String, order: Int, eur: Long?, usd: Long? = null) =
        CardVariantEntity("s1-7", id, if (id == "n") "normal" else "reverse", label, order, eur, usd)
    private val match = CardMatch(
        card = c.copy(latestPriceCents = 3, latestPriceCurrency = "EUR", latestPriceSource = PriceSource.CARDMARKET),
        cardmarketEurCents = 3, tcgplayerUsdCents = 6,
        variants = listOf(
            variant("n", "Normal", 0, 3, 6),
            variant("r", "Reverse holo", 2, 8, 12),
            variant("sb", "Reverse holo · Starburst pattern", 12, 190, 97),
        ),
    )

    private suspend fun cache() {
        db.cardDao().insertIfAbsent(match.card)
        db.cardVariantDao().upsertAll(match.variants)
    }

    @After fun tearDown() = db.close()

    @Test
    fun `each copy is valued at its own variant price`() = runTest {
        cache()
        repo.addMatch(match, 2, CardCondition.NEAR_MINT, null, variantId = "n")
        repo.addMatch(match, 1, CardCondition.NEAR_MINT, null, variantId = "sb")
        assertThat(repo.observeSummary().first().totalValueCents).isEqualTo(2 * 3 + 190)

        val owned = repo.observeCollection().first().associateBy { it.variantId }
        assertThat(owned.getValue("sb").variantLabel).isEqualTo("Reverse holo · Starburst pattern")
        assertThat(owned.getValue("sb").latestPriceCents).isEqualTo(190)
        assertThat(owned.getValue("sb").latestPriceCurrency).isEqualTo("EUR")
        assertThat(owned.getValue("n").latestPriceCents).isEqualTo(3)
    }

    @Test
    fun `adding records history for the chosen variant only`() = runTest {
        cache()
        repo.addMatch(match, 1, CardCondition.NEAR_MINT, null, variantId = "r")
        val history = db.priceHistoryDao().getForCard("s1-7")
        assertThat(history.map { Triple(it.variantId, it.source, it.priceCents) }).containsExactly(
            Triple("r", PriceSource.CARDMARKET, 8L),
            Triple("r", PriceSource.TCGPLAYER, 12L),
        )
    }

    @Test
    fun `defaults to the plain variant when none is given`() = runTest {
        cache()
        repo.addMatch(match, 1, CardCondition.NEAR_MINT, null)
        assertThat(repo.observeCollection().first().single().variantId).isEqualTo("n")
    }

    @Test
    fun `same card, variant and condition merge when price paid is empty or equal`() = runTest {
        cache()
        val first = repo.addMatch(match, 1, CardCondition.NEAR_MINT, 150, variantId = "r")
        clock.advanceDays(1)
        assertThat(repo.addMatch(match, 2, CardCondition.NEAR_MINT, null, variantId = "r")).isEqualTo(first)
        assertThat(repo.addMatch(match, 1, CardCondition.NEAR_MINT, 150, variantId = "r")).isEqualTo(first)

        val merged = repo.observeCollection().first().single()
        assertThat(merged.quantity).isEqualTo(4)
        assertThat(merged.purchasePriceCents).isEqualTo(150)
        assertThat(merged.dateAdded).isEqualTo(clock.millis()) // moves to the top of "Recently added"
    }

    @Test
    fun `different variant, condition or price paid stay separate`() = runTest {
        cache()
        repo.addMatch(match, 1, CardCondition.NEAR_MINT, 150, variantId = "r")
        repo.addMatch(match, 1, CardCondition.NEAR_MINT, 150, variantId = "n")     // other variant
        repo.addMatch(match, 1, CardCondition.PLAYED, 150, variantId = "r")        // other condition
        repo.addMatch(match, 1, CardCondition.NEAR_MINT, 200, variantId = "r")     // other price paid
        assertThat(repo.observeCollection().first()).hasSize(4)
    }

    @Test
    fun `copies from before variants keep using the card price`() = runTest {
        cache()
        repo.addToCollection(match.card, quantity = 3) // variantId "" like pre-v3 rows
        val owned = repo.observeCollection().first().single()
        assertThat(owned.variantLabel).isNull()
        assertThat(owned.latestPriceCents).isEqualTo(3)
        assertThat(repo.observeSummary().first().totalValueCents).isEqualTo(9)
    }

    @Test
    fun `weekly change compares each variant with its own history`() = runTest {
        cache()
        repo.addMatch(match, 1, CardCondition.NEAR_MINT, null, variantId = "sb") // records 190 today
        clock.advanceDays(7)
        repo.recordVariantPrices("s1-7", "sb", eurCents = 250, usdCents = null)
        val summary = repo.observeSummary().first()
        assertThat(summary.totalValueCents).isEqualTo(250)
        assertThat(summary.weeklyChangeCents).isEqualTo(60)
    }
}

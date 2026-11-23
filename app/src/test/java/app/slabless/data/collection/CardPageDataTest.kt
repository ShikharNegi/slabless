package app.slabless.data.collection

import androidx.test.ext.junit.runners.AndroidJUnit4
import app.slabless.data.db.entity.CardCondition
import app.slabless.data.db.entity.CardVariantEntity
import app.slabless.data.db.entity.PriceSource
import app.slabless.testing.MutableClock
import app.slabless.testing.card
import app.slabless.testing.inMemoryDatabase
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CardPageDataTest {

    private val db = inMemoryDatabase()
    private val clock = MutableClock()
    private val repo = CollectionRepository(db, clock)
    private val page = CardPageRepository(db)

    @Before
    fun seed() = kotlinx.coroutines.runBlocking {
        db.cardDao().insertIfAbsent(card("s1-7", name = "Leafling").copy(latestPriceCents = 3, latestPriceCurrency = "EUR", latestPriceSource = PriceSource.CARDMARKET))
        db.cardVariantDao().upsertAll(
            listOf(
                CardVariantEntity("s1-7", "n", "normal", "Normal", 0, 3, 6),
                CardVariantEntity("s1-7", "r", "reverse", "Reverse holo", 2, 80, 120),
            ),
        )
    }

    @After fun tearDown() = db.close()

    @Test
    fun `quick add creates a near mint copy and merges further adds`() = runTest {
        val id = repo.addOneOfVariant("s1-7", "r")
        assertThat(repo.addOneOfVariant("s1-7", "r")).isEqualTo(id)
        val item = db.collectionDao().getById(id)!!
        assertThat(item.quantity).isEqualTo(2)
        assertThat(item.condition).isEqualTo(CardCondition.NEAR_MINT)
        assertThat(item.purchasePriceCents).isNull()
        // Seeds history for the variant so its chart line starts today.
        assertThat(db.priceHistoryDao().getForCard("s1-7").map { it.variantId }.toSet()).containsExactly("r")
    }

    @Test
    fun `quick add follows the merge rule - no price paid joins the existing copy`() = runTest {
        val paid = repo.addToCollection(db.cardDao().getById("s1-7")!!, purchasePriceCents = 500, variantId = "r")
        assertThat(repo.addOneOfVariant("s1-7", "r")).isEqualTo(paid)
        assertThat(db.collectionDao().getById(paid)!!.quantity).isEqualTo(2)
    }

    @Test
    fun `increment and decrement, removing at zero`() = runTest {
        val id = repo.addOneOfVariant("s1-7", "n")
        repo.increment(id)
        assertThat(repo.decrement(id)).isNull()
        assertThat(db.collectionDao().getById(id)!!.quantity).isEqualTo(1)
        val removed = repo.decrement(id)
        assertThat(removed!!.id).isEqualTo(id)
        assertThat(db.collectionDao().getById(id)).isNull()
    }

    @Test
    fun `page data totals copies at their own variant prices`() = runTest {
        repo.addOneOfVariant("s1-7", "n")
        repo.addOneOfVariant("s1-7", "r"); repo.addOneOfVariant("s1-7", "r")
        repo.addToCollection(db.cardDao().getById("s1-7")!!, quantity = 1) // variant not set → card price
        val data = page.observe("s1-7").filterNotNull().first { it.copies.size == 3 }
        assertThat(data.variants.map { it.variantId }).containsExactly("n", "r").inOrder()
        assertThat(data.totalCopies).isEqualTo(4)
        assertThat(data.totalEurCents).isEqualTo(3 + 2 * 80 + 3)
        assertThat(data.history.keys).containsAtLeast("n", "r")
    }

    @Test
    fun `missing card gives null`() = runTest {
        assertThat(page.observe("nope").first()).isNull()
    }
}

package app.slabless.data.collection

import androidx.test.ext.junit.runners.AndroidJUnit4
import app.slabless.data.db.entity.CardCondition
import app.slabless.data.settings.SettingsRepository
import app.slabless.testing.MutableClock
import app.slabless.testing.card
import app.slabless.testing.inMemoryDatabase
import app.slabless.testing.testPreferencesDataStore
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CollectionEditingTest {

    @get:Rule val tmp = TemporaryFolder()
    private val db = inMemoryDatabase()
    private val clock = MutableClock()
    private val repo = CollectionRepository(db, clock)

    @After fun tearDown() = db.close()

    @Test
    fun `updateCopy changes variant, quantity, condition and price paid`() = runTest {
        val id = repo.addToCollection(card(), quantity = 1, purchasePriceCents = 100, variantId = "n")
        repo.updateCopy(id, variantId = "r", quantity = 5, condition = CardCondition.GOOD, purchasePriceCents = null)
        val item = db.collectionDao().getById(id)!!
        assertThat(item.variantId).isEqualTo("r")
        assertThat(item.quantity).isEqualTo(5)
        assertThat(item.condition).isEqualTo(CardCondition.GOOD)
        assertThat(item.purchasePriceCents).isNull()
        repo.updateCopy(id, "r", 5000, CardCondition.GOOD, null)
        assertThat(db.collectionDao().getById(id)!!.quantity).isEqualTo(CollectionRepository.MAX_QUANTITY)
    }

    @Test
    fun `remove returns the copy and restore brings it back unchanged`() = runTest {
        val id = repo.addToCollection(card(), quantity = 3, condition = CardCondition.EXCELLENT, purchasePriceCents = 250)
        val before = db.collectionDao().getById(id)!!
        val removed = repo.removeItem(id)!!
        assertThat(repo.observeCollection().first()).isEmpty()
        assertThat(db.cardDao().getById(before.cardId)).isNotNull() // card stays cached
        repo.restore(removed)
        assertThat(db.collectionDao().getById(id)).isEqualTo(before)
        assertThat(repo.removeItem(999)).isNull()
    }

    @Test
    fun `recently removed keeps only the latest removal`() {
        val holder = RecentlyRemoved()
        val a = RemovedCopy(db.run { app.slabless.data.db.entity.CollectionItemEntity(id = 1, cardId = "x", dateAdded = 0) }, "A")
        val b = a.copy(cardName = "B")
        holder.set(a); holder.set(b)
        holder.clear(a) // stale clear is ignored
        assertThat(holder.removed.value).isEqualTo(b)
        holder.clear(b)
        assertThat(holder.removed.value).isNull()
    }

    @Test
    fun `sort choice is saved`() = runTest {
        val settings = SettingsRepository(testPreferencesDataStore(tmp.root, backgroundScope))
        assertThat(settings.settings.first().collectionSort).isEqualTo(CollectionSort.RECENT)
        settings.setCollectionSort(CollectionSort.VALUE)
        assertThat(settings.settings.first().collectionSort).isEqualTo(CollectionSort.VALUE)
    }
}

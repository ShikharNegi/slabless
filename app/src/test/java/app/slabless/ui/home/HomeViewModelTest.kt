package app.slabless.ui.home

import androidx.test.ext.junit.runners.AndroidJUnit4
import app.slabless.data.collection.CollectionRepository
import app.slabless.data.db.entity.PriceSource
import app.slabless.testing.MainDispatcherRule
import app.slabless.testing.MutableClock
import app.slabless.testing.card
import app.slabless.testing.inMemoryDatabase
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class HomeViewModelTest {

    @get:Rule val main = MainDispatcherRule()
    private val db = inMemoryDatabase()
    private val repo = CollectionRepository(db, MutableClock())

    @After fun tearDown() = db.close()

    @Test
    fun `shows real collection data and hides the pre-grade card`() = runTest {
        val vm = HomeViewModel(repo)
        val empty = vm.state.filterNotNull().first()
        assertThat(empty.summary.cardCount).isEqualTo(0)
        assertThat(empty.summary.totalValueCents).isEqualTo(0)
        assertThat(empty.recentlyAdded).isEmpty()
        assertThat(empty.lastPreGrade).isNull()

        repo.addToCollection(card("a-1", name = "Leafling", number = "7", total = 100).copy(setCode = "AAA"), quantity = 2)
        repo.recordPrice("a-1", PriceSource.CARDMARKET, 150, "EUR")
        // Room re-emits the flows after each write; wait for the state that reflects both.
        val filled = vm.state.filterNotNull().first { it.summary.totalValueCents == 300L && it.recentlyAdded.isNotEmpty() }
        assertThat(filled.summary.cardCount).isEqualTo(2)
        val recent = filled.recentlyAdded.single()
        assertThat(recent.name).isEqualTo("Leafling")
        assertThat(recent.setCode).isEqualTo("AAA")
        assertThat(recent.number).isEqualTo("7/100")
        assertThat(recent.priceCents).isEqualTo(150)
    }
}

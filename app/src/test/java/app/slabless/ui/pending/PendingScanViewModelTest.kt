package app.slabless.ui.pending

import androidx.lifecycle.SavedStateHandle
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.slabless.data.cards.CardLookup
import app.slabless.data.cards.CardMatch
import app.slabless.data.cards.LookupResult
import app.slabless.data.collection.CollectionRepository
import app.slabless.data.db.entity.CardCondition
import app.slabless.data.db.entity.PendingScanEntity
import app.slabless.data.db.entity.PendingScanStatus
import app.slabless.data.pending.PendingScanRepository
import app.slabless.scan.ScanReading
import app.slabless.testing.MainDispatcherRule
import app.slabless.testing.MutableClock
import app.slabless.testing.card
import app.slabless.testing.inMemoryDatabase
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PendingScanViewModelTest {

    @get:Rule val main = MainDispatcherRule()
    private val db = inMemoryDatabase()
    private val clock = MutableClock()
    private val match = CardMatch(card("a-1", name = "Leafling"), 120, null)
    private val lookup = object : CardLookup {
        override suspend fun lookup(reading: ScanReading) = LookupResult.NotFound
        override suspend fun cachedMatches(ids: List<String>) = if ("a-1" in ids) listOf(match) else emptyList()
    }
    private val pending = PendingScanRepository(db.pendingScanDao(), lookup, {}, clock)
    private val collection = CollectionRepository(db, clock)

    @After fun tearDown() = db.close()

    private suspend fun readyScan(): Long {
        db.cardDao().insertIfAbsent(match.card)
        return db.pendingScanDao().insert(
            PendingScanEntity(collectorNumber = "7", printedTotal = "100", nameGuess = null, createdAt = 0,
                status = PendingScanStatus.READY, candidateIds = "a-1"),
        )
    }

    private fun vm(id: Long) = PendingScanViewModel(SavedStateHandle(mapOf("pendingId" to id)), pending, collection,
        app.slabless.data.cards.CardNames(db) { error("not asked for an English card") })

    @Test
    fun `adding the chosen card stores it and removes the pending scan`() = runTest {
        val id = readyScan()
        val vm = vm(id)
        val loaded = vm.state.filterNotNull().first()
        assertThat(loaded.matches).containsExactly(match)

        vm.add(match, null, 1, CardCondition.GOOD, null)
        assertThat(vm.state.filterNotNull().first { it.finished }.finished).isTrue()
        assertThat(pending.get(id)).isNull()
        assertThat(collection.observeCollection().first().single().condition).isEqualTo(CardCondition.GOOD)
    }

    @Test
    fun `discarding removes the scan without adding anything`() = runTest {
        val id = readyScan()
        val vm = vm(id)
        vm.state.filterNotNull().first()
        vm.discard()
        vm.state.filterNotNull().first { it.finished }
        assertThat(pending.get(id)).isNull()
        assertThat(collection.observeCollection().first()).isEmpty()
    }
}

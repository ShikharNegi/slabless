package app.slabless.ui.scan

import androidx.test.ext.junit.runners.AndroidJUnit4
import app.cash.turbine.test
import app.slabless.data.batch.AddAllResult
import app.slabless.data.batch.BatchScanOutcome
import app.slabless.data.batch.ScanBatchRepository
import app.slabless.data.cards.CardLookup
import app.slabless.data.cards.CardMatch
import app.slabless.data.cards.LookupResult
import app.slabless.data.cards.PictureCheck
import app.slabless.data.collection.CollectionRepository
import app.slabless.data.pending.PendingScanRepository
import app.slabless.scan.CollectorNumber
import app.slabless.scan.GrayFrame
import app.slabless.scan.PictureVerdict
import app.slabless.scan.ScanReading
import app.slabless.testing.MainDispatcherRule
import app.slabless.testing.MutableClock
import app.slabless.testing.card
import app.slabless.testing.inMemoryDatabase
import app.slabless.ui.components.AppMessages
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ScanViewModelTest {

    @get:Rule val main = MainDispatcherRule()

    private val db = inMemoryDatabase()
    private val clock = MutableClock()
    private val match = CardMatch(card("s1-7", name = "Leafling", number = "7", total = 100), cardmarketEurCents = 250, tcgplayerUsdCents = 300)
    private val otherMatch = CardMatch(card("s1-9", name = "Other", number = "9", total = 100), 100, null)
    private val known = listOf(match, otherMatch).associateBy { it.card.id }
    private val results = mutableMapOf<String, LookupResult>("7/100" to LookupResult.Found(listOf(match)))
    private val lookups = mutableListOf<ScanReading>()
    private val fakeLookup = object : CardLookup {
        override suspend fun lookup(reading: ScanReading): LookupResult {
            lookups += reading
            return results[reading.collectorNumber.toString()] ?: LookupResult.NotFound
        }
        override suspend fun cachedMatches(ids: List<String>) = ids.mapNotNull { known[it] }
    }
    private val pending = PendingScanRepository(db.pendingScanDao(), fakeLookup, {}, clock)
    private val batch = ScanBatchRepository(db, fakeLookup, CollectionRepository(db, clock), pending, clock)
    // Lazy: the ViewModel captures Dispatchers.Main when built, so only after MainDispatcherRule swapped it.
    private val vm by lazy { ScanViewModel(batch) }

    private val reading = ScanReading(CollectorNumber("7", "100"), "Leafling")
    private val nothing = ScanReading(null, null)

    @After fun tearDown() = db.close()

    private fun frames(r: ScanReading, n: Int = 3) = repeat(n) { vm.onFrame(r) }

    /** Lookups store rows on Room's threads; wait for the screen state to catch up. */
    private suspend fun settledOn(seq: Int) = vm.state.first { !it.lookingUp && it.banner?.seq == seq && (it.entries.isNotEmpty() || it.banner?.outcome is BatchScanOutcome.NotFound) }

    @Test
    fun `a card read steadily goes into the tray, and counts again only after leaving the frame`() = runTest {
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.state.collect {} }
        frames(reading, 2)
        assertThat(lookups).isEmpty()
        vm.onFrame(reading)
        val first = settledOn(1)
        assertThat(first.banner?.outcome).isInstanceOf(BatchScanOutcome.Added::class.java)
        assertThat(first.entries.single().title).isEqualTo("Leafling")
        assertThat(first.latestId).isEqualTo(first.entries.single().id)

        // Still in view: ignored.
        frames(reading, 10)
        assertThat(lookups).hasSize(1)
        // Taken away, then shown again: a second copy.
        frames(nothing, 8)
        frames(reading)
        val second = vm.state.first { it.banner?.seq == 2 && it.entries.singleOrNull()?.quantity == 2 }
        assertThat(second.banner?.outcome).isInstanceOf(BatchScanOutcome.AddedAgain::class.java)
        assertThat(second.summary.eurCents).isEqualTo(500)
    }

    @Test
    fun `a card the picture doubts is read again, and the next lookup goes through`() = runTest {
        val doubting = object : PictureCheck {
            override suspend fun check(frame: GrayFrame, matches: List<CardMatch>, closest: Int?, reprintOf: Map<String, String>) =
                PictureVerdict(matches.map { it.card.id }, picked = null, doubtful = true)
        }
        val vm = ScanViewModel(ScanBatchRepository(db, fakeLookup, CollectionRepository(db, clock), pending, clock, doubting))
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.state.collect {} }
        vm.onPicture(GrayFrame(1, 1, ByteArray(1)))
        repeat(3) { vm.onFrame(reading) }
        val held = vm.state.first { !it.lookingUp && lookups.size == 1 }
        assertThat(held.banner).isNull()
        assertThat(held.entries).isEmpty()
        // not blocked as "just scanned": read steadily again, it's looked up, and this time it goes in
        vm.onPicture(GrayFrame(1, 1, ByteArray(1)))
        repeat(3) { vm.onFrame(reading) }
        val added = vm.state.first { !it.lookingUp && it.banner?.seq == 1 && it.entries.isNotEmpty() }
        assertThat(added.banner?.outcome).isInstanceOf(BatchScanOutcome.Added::class.java)
        assertThat(lookups).hasSize(2)
    }

    @Test
    fun `tapping says when nothing was read, or when the card is already in`() = runTest {
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.state.collect {} }
        vm.events.test {
            vm.onShutter()
            assertThat(awaitItem()).isEqualTo(ScanEvent.NothingReadYet)
            frames(reading)
            settledOn(1)
            vm.onFrame(reading)
            vm.onShutter()
            assertThat(awaitItem()).isEqualTo(ScanEvent.AlreadyInBatch)
        }
    }

    @Test
    fun `a name read once can be looked up with a tap`() = runTest {
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.state.collect {} }
        val nameOnly = ScanReading(null, "Leafling")
        vm.onFrame(nameOnly)
        vm.onShutter()
        assertThat(settledOn(1).banner?.outcome).isEqualTo(BatchScanOutcome.NotFound(nameOnly))
        assertThat(lookups).containsExactly(nameOnly)
    }

    @Test
    fun `offline scans wait, and are looked up once a scan gets through`() = runTest {
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.state.collect {} }
        results["7/100"] = LookupResult.Offline
        frames(reading)
        val offline = vm.state.first { it.banner?.seq == 1 && it.summary.waiting == 1 }
        assertThat(offline.banner?.outcome).isEqualTo(BatchScanOutcome.Waiting(reading, offline = true))

        results["7/100"] = LookupResult.Found(listOf(match))
        val other = ScanReading(CollectorNumber("9", "100"), "Other")
        results["9/100"] = LookupResult.Found(listOf(otherMatch))
        frames(other)
        // The waiting Leafling was looked up after Other got through.
        vm.state.first { it.summary.waiting == 0 && it.entries.any { e -> e.chosen?.card?.id == "s1-7" } }
        assertThat(lookups.map { it.collectorNumber.toString() }).containsExactly("7/100", "9/100", "7/100").inOrder()
    }

    @Test
    fun `adding the batch posts a confirmation and closes`() = runTest {
        db.cardDao().insertIfAbsent(match.card)
        val messages = AppMessages()
        frames(reading)
        vm.state.first { it.entries.isNotEmpty() }
        val review = ScanReviewViewModel(batch, messages)
        messages.messages.test {
            review.addAll()
            assertThat(awaitItem()).isEqualTo("Added 1 card to your collection")
        }
        review.done.first { it }
        assertThat(batch.entries()).isEmpty()
        assertThat(addedMessage(AddAllResult(added = 3, waiting = 2)))
            .isEqualTo("Added 3 cards to your collection. 2 more in Collection → Waiting.")
        assertThat(addedMessage(AddAllResult(added = 0, waiting = 1))).isEqualTo("1 card saved under Collection → Waiting")
    }
}

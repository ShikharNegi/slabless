package app.slabless.ui.scan

import androidx.test.ext.junit.runners.AndroidJUnit4
import app.cash.turbine.test
import app.slabless.data.cards.CardLookup
import app.slabless.data.cards.CardMatch
import app.slabless.data.cards.LookupResult
import app.slabless.data.collection.CollectionRepository
import app.slabless.data.db.entity.CardCondition
import app.slabless.data.db.entity.PriceSource
import app.slabless.data.pending.PendingScanRepository
import app.slabless.scan.CollectorNumber
import app.slabless.scan.ScanReading
import app.slabless.testing.MainDispatcherRule
import app.slabless.testing.MutableClock
import app.slabless.testing.card
import app.slabless.testing.inMemoryDatabase
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.flow.first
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
    private val match = CardMatch(card("s1-7", name = "Leafling"), cardmarketEurCents = 250, tcgplayerUsdCents = 300)
    private var result: LookupResult = LookupResult.Found(listOf(match))
    private val lookups = mutableListOf<ScanReading>()
    private val fakeLookup = object : CardLookup {
        override suspend fun lookup(reading: ScanReading): LookupResult { lookups += reading; return result }
        override suspend fun cachedMatches(ids: List<String>) = emptyList<CardMatch>()
    }
    private var scheduled = 0
    private val pending = PendingScanRepository(db.pendingScanDao(), fakeLookup, { scheduled++ }, clock)
    private val collection = CollectionRepository(db, clock)
    private val vm = ScanViewModel(fakeLookup, pending, collection)

    private val reading = ScanReading(CollectorNumber("7", "100"), "Leafling")

    @After fun tearDown() = db.close()

    /** Lookups that save pending scans finish on Room's threads; wait for the final state. */
    private suspend fun settled() = vm.state.first { it !is ScanUiState.LookingUp }

    @Test
    fun `searches only after three identical frames`() {
        vm.onFrame(reading); vm.onFrame(reading)
        assertThat(lookups).isEmpty()
        vm.onFrame(reading)
        assertThat(lookups).containsExactly(reading)
        assertThat(vm.state.value).isEqualTo(ScanUiState.Matches(reading, listOf(match)))
        // Frames arriving while showing results are ignored.
        repeat(5) { vm.onFrame(reading) }
        assertThat(lookups).hasSize(1)
    }

    @Test
    fun `shutter uses the latest reading, or says nothing was read`() = runTest {
        vm.events.test {
            vm.onShutter()
            assertThat(awaitItem()).isEqualTo(ScanEvent.NothingReadYet)
        }
        vm.onFrame(ScanReading(null, null))
        vm.onFrame(reading)
        vm.onShutter()
        assertThat(lookups).containsExactly(reading)
    }

    @Test
    fun `manual entry parses the number and rejects empty input`() = runTest {
        vm.onManualEntry(" 125 / 197 ", "")
        assertThat(lookups.single()).isEqualTo(ScanReading(CollectorNumber("125", "197"), null))
        vm.rescan()
        vm.events.test {
            vm.onManualEntry("   ", "  ")
            assertThat(awaitItem()).isEqualTo(ScanEvent.InvalidEntry)
        }
        vm.onManualEntry("", "Leafling")
        assertThat(lookups.last()).isEqualTo(ScanReading(null, "Leafling"))
    }

    @Test
    fun `offline scans are saved as pending`() = runTest {
        result = LookupResult.Offline
        vm.onManualEntry("7/100", "Leafling")
        assertThat(settled()).isEqualTo(ScanUiState.SavedForLater(ScanReading(CollectorNumber("7", "100"), "Leafling"), offline = true))
        val saved = pending.observe().first().single()
        assertThat(saved.collectorNumber).isEqualTo("7")
        assertThat(scheduled).isEqualTo(1)
    }

    @Test
    fun `server outage saves pending, client error does not`() = runTest {
        result = LookupResult.Failed(503, retryable = true)
        vm.onManualEntry("7/100", "")
        assertThat(settled()).isInstanceOf(ScanUiState.SavedForLater::class.java)
        vm.rescan()
        result = LookupResult.Failed(400, retryable = false)
        vm.onManualEntry("7/100", "")
        assertThat(settled()).isInstanceOf(ScanUiState.Error::class.java)
        assertThat(pending.observe().first()).hasSize(1)
    }

    @Test
    fun `adding a match stores it with its prices and returns to scanning`() = runTest {
        db.cardDao().insertIfAbsent(match.card) // cached by the lookup in real use
        vm.onManualEntry("7/100", "")
        vm.events.test {
            vm.add(match, variantId = null, quantity = 2, condition = CardCondition.EXCELLENT, purchasePriceCents = 199)
            assertThat(awaitItem()).isEqualTo(ScanEvent.Added("Leafling"))
        }
        assertThat(vm.state.value).isEqualTo(ScanUiState.Scanning)
        val owned = collection.observeCollection().first().single()
        assertThat(owned.quantity).isEqualTo(2)
        assertThat(owned.condition).isEqualTo(CardCondition.EXCELLENT)
        assertThat(owned.latestPriceCents).isEqualTo(250)
        assertThat(db.priceHistoryDao().getForCard("s1-7").map { it.source })
            .containsExactly(PriceSource.CARDMARKET, PriceSource.TCGPLAYER)
    }
}

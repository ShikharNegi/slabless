package app.slabless.ui.scan

import app.slabless.ui.components.Buzz
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.slabless.data.cards.CardLookup
import app.slabless.data.cards.CardMatch
import app.slabless.data.cards.LookupResult
import app.slabless.data.collection.CollectionRepository
import app.slabless.data.db.entity.CardCondition
import app.slabless.data.pending.PendingScanRepository
import app.slabless.scan.ScanReading
import app.slabless.scan.ScanStabilizer
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch

sealed interface ScanUiState {
    data object Scanning : ScanUiState
    data class LookingUp(val reading: ScanReading) : ScanUiState
    data class Matches(val reading: ScanReading, val matches: List<CardMatch>) : ScanUiState
    data class NotFound(val reading: ScanReading) : ScanUiState
    /** Saved to the pending queue: [offline] = no connection, otherwise TCGdex was unavailable. */
    data class SavedForLater(val reading: ScanReading, val offline: Boolean) : ScanUiState
    data class Error(val reading: ScanReading, val code: Int) : ScanUiState
}

/** One-off messages (shown as snackbars), as opposed to persistent screen state. */
sealed interface ScanEvent {
    data class Added(val cardName: String) : ScanEvent
    data object NothingReadYet : ScanEvent
}

@HiltViewModel
class ScanViewModel @Inject constructor(
    private val lookup: CardLookup,
    private val pending: PendingScanRepository,
    private val collection: CollectionRepository,
) : ViewModel() {

    private val stabilizer = ScanStabilizer()
    private var latest: ScanReading? = null

    private val _state = MutableStateFlow<ScanUiState>(ScanUiState.Scanning)
    val state: StateFlow<ScanUiState> = _state.asStateFlow()

    private val _events = Channel<ScanEvent>(Channel.BUFFERED)
    val events: Flow<ScanEvent> = _events.receiveAsFlow()

    /** Called for every analysed camera frame; searches once the reading is stable. */
    fun onFrame(reading: ScanReading) {
        if (_state.value != ScanUiState.Scanning) return
        if (!reading.isEmpty) latest = reading
        stabilizer.offer(reading)?.let(::search)
    }

    /** Shutter button: search with the best reading so far, even if not yet stable. */
    fun onShutter() {
        val reading = latest
        if (reading == null) _events.trySend(ScanEvent.NothingReadYet) else search(reading)
    }

    fun add(
        match: CardMatch,
        variantId: String?,
        quantity: Int,
        condition: CardCondition,
        purchasePriceCents: Long?,
        binderId: Long? = null,
    ) {
        viewModelScope.launch {
            collection.addMatch(
                match, quantity, condition, purchasePriceCents,
                variantId = variantId ?: match.defaultVariant?.variantId.orEmpty(),
                binderId = binderId,
            )
            _events.send(ScanEvent.Added(match.card.name))
            rescan() // ready for the next card: collectors usually scan several in a row
        }
    }

    fun rescan() {
        stabilizer.reset()
        latest = null
        _state.value = ScanUiState.Scanning
    }

    private fun search(reading: ScanReading) {
        _state.value = ScanUiState.LookingUp(reading)
        viewModelScope.launch {
            _state.value = when (val result = lookup.lookup(reading)) {
                is LookupResult.Found -> ScanUiState.Matches(reading, result.matches)
                LookupResult.NotFound -> ScanUiState.NotFound(reading)
                LookupResult.Offline -> {
                    pending.save(reading)
                    ScanUiState.SavedForLater(reading, offline = true)
                }
                is LookupResult.Failed -> if (result.retryable) {
                    pending.save(reading)
                    ScanUiState.SavedForLater(reading, offline = false)
                } else {
                    ScanUiState.Error(reading, result.code)
                }
            }
        }
    }
}

/** The buzz for moving from [previous] to [current]: a card recognised, saved for later, or not found. */
fun scanBuzz(previous: ScanUiState?, current: ScanUiState): Buzz? = when {
    previous != null && previous::class == current::class -> null
    current is ScanUiState.Matches -> Buzz.CONFIRM
    current is ScanUiState.SavedForLater -> Buzz.DOUBLE
    current is ScanUiState.NotFound || current is ScanUiState.Error -> Buzz.REJECT
    else -> null
}

package app.slabless.ui.scan

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.slabless.data.batch.AddAllResult
import app.slabless.data.batch.BatchEntry
import app.slabless.data.batch.ScanBatchRepository
import app.slabless.data.db.entity.CardCondition
import app.slabless.data.db.entity.CardLanguage
import app.slabless.data.db.entity.ScanBatchItemEntity
import app.slabless.scan.ScanReading
import app.slabless.ui.components.AppMessages
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

sealed interface ReviewEvent {
    data class Removed(val title: String, val item: ScanBatchItemEntity) : ReviewEvent
    data class WaitingNotFound(val readings: List<ScanReading>) : ReviewEvent
}

/** Edits the scan batch row by row or all at once, then adds it to the collection. */
@HiltViewModel
class ScanReviewViewModel @Inject constructor(
    private val batch: ScanBatchRepository,
    private val messages: AppMessages,
) : ViewModel() {

    /** null until the batch has loaded. */
    val entries: StateFlow<List<BatchEntry>?> =
        batch.observe().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private val _events = Channel<ReviewEvent>(Channel.BUFFERED)
    val events: Flow<ReviewEvent> = _events.receiveAsFlow()

    private val _done = MutableStateFlow(false)
    /** True once the batch was added: the scan screens close. */
    val done: StateFlow<Boolean> = _done.asStateFlow()
    private var adding = false

    init {
        // Cards scanned offline may be found now.
        viewModelScope.launch {
            val notFound = batch.retryWaiting()
            if (notFound.isNotEmpty()) _events.send(ReviewEvent.WaitingNotFound(notFound))
        }
    }

    fun setVariant(entry: BatchEntry, variantId: String) = launch { batch.setVariant(entry.id, variantId) }
    fun setCondition(entry: BatchEntry, condition: CardCondition) = launch { batch.setCondition(entry.id, condition) }
    fun setLanguage(entry: BatchEntry, language: CardLanguage) = launch { batch.setLanguage(entry.id, language) }
    fun setPrice(entry: BatchEntry, cents: Long?) = launch { batch.setPurchasePrice(entry.id, cents) }
    fun setConditionForAll(condition: CardCondition) = launch { batch.setConditionForAll(condition) }
    fun setBinderForAll(binderId: Long?) = launch { batch.setBinderForAll(binderId) }
    fun splitOne(entry: BatchEntry) = launch { batch.splitOne(entry.id) }
    fun pick(entry: BatchEntry, cardId: String) = launch { batch.pick(entry.id, cardId) }
    fun undoRemove(item: ScanBatchItemEntity) = launch { batch.restore(item) }

    /** 0 removes the row (with Undo). */
    fun setQuantity(entry: BatchEntry, quantity: Int) =
        if (quantity < 1) remove(entry) else launch { batch.setQuantity(entry.id, quantity) }

    fun remove(entry: BatchEntry) = launch {
        batch.remove(entry.id)?.let { _events.send(ReviewEvent.Removed(entry.title, it)) }
    }

    fun addAll() {
        if (adding) return
        adding = true
        launch {
            try {
                messages.post(addedMessage(batch.addAll()))
                _done.value = true
            } finally {
                adding = false
            }
        }
    }

    private fun launch(block: suspend () -> Unit) {
        viewModelScope.launch { block() }
    }
}

fun addedMessage(result: AddAllResult): String = when {
    result.added > 0 && result.waiting > 0 ->
        "Added ${cardsText(result.added)} to your collection. ${result.waiting} more in Collection → Waiting."
    result.added > 0 -> "Added ${cardsText(result.added)} to your collection"
    else -> "${cardsText(result.waiting)} saved under Collection → Waiting"
}

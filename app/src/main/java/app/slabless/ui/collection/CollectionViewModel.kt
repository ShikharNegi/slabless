package app.slabless.ui.collection

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.slabless.data.collection.CollectionRepository
import app.slabless.data.collection.OwnedCard
import app.slabless.data.db.entity.PendingScanEntity
import app.slabless.data.pending.PendingScanRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class CollectionUiState(
    val cards: List<OwnedCard>,
    val pending: List<PendingScanEntity>,
) {
    val copyCount: Int get() = cards.sumOf { it.quantity }
}

@HiltViewModel
class CollectionViewModel @Inject constructor(
    collection: CollectionRepository,
    private val pendingScans: PendingScanRepository,
) : ViewModel() {

    val state: StateFlow<CollectionUiState?> = combine(
        collection.observeCollection(),
        pendingScans.observe(),
    ) { cards, pending -> CollectionUiState(cards, pending) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun retryPending(id: Long) {
        viewModelScope.launch { pendingScans.retry(id) }
    }

    fun discardPending(id: Long) {
        viewModelScope.launch { pendingScans.remove(id) }
    }
}

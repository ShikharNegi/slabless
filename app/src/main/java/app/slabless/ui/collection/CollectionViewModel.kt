package app.slabless.ui.collection

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.slabless.data.collection.CardGroup
import app.slabless.data.collection.CollectionGrouping
import app.slabless.data.collection.CollectionRepository
import app.slabless.data.collection.CollectionSort
import app.slabless.data.db.entity.PendingScanEntity
import app.slabless.data.pending.PendingScanRepository
import app.slabless.data.settings.SettingsRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class CollectionUiState(
    val groups: List<CardGroup>,
    val pending: List<PendingScanEntity>,
    val sort: CollectionSort = CollectionSort.RECENT,
) {
    val copyCount: Int get() = groups.sumOf { it.totalQuantity }
}

@HiltViewModel
class CollectionViewModel @Inject constructor(
    private val collection: CollectionRepository,
    private val pendingScans: PendingScanRepository,
    private val settings: SettingsRepository,
) : ViewModel() {

    val state: StateFlow<CollectionUiState?> = combine(
        collection.observeCollection(),
        pendingScans.observe(),
        settings.settings.map { it.collectionSort },
    ) { cards, pending, sort -> CollectionUiState(CollectionGrouping.group(cards, sort), pending, sort) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun setSort(sort: CollectionSort) {
        viewModelScope.launch { settings.setCollectionSort(sort) }
    }

    fun retryPending(id: Long) {
        viewModelScope.launch { pendingScans.retry(id) }
    }

    fun discardPending(id: Long) {
        viewModelScope.launch { pendingScans.remove(id) }
    }
}

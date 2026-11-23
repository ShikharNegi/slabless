package app.slabless.ui.collection

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.slabless.data.collection.CardGroup
import app.slabless.data.collection.CollectionGrouping
import app.slabless.data.collection.CollectionRepository
import app.slabless.data.collection.CollectionSort
import app.slabless.data.db.entity.PendingScanEntity
import app.slabless.data.pending.PendingScanRepository
import app.slabless.data.prices.PriceRefreshRepository
import app.slabless.data.prices.RefreshResult
import app.slabless.data.settings.SettingsRepository
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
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
    val pricesUpdatedAt: Long? = null,
) {
    val copyCount: Int get() = groups.sumOf { it.totalQuantity }
}

@HiltViewModel
class CollectionViewModel @Inject constructor(
    private val collection: CollectionRepository,
    private val pendingScans: PendingScanRepository,
    private val settings: SettingsRepository,
    private val priceRefresh: PriceRefreshRepository,
) : ViewModel() {

    private val _refreshing = MutableStateFlow(false)
    /** True while a pull-to-refresh is running. */
    val refreshing: StateFlow<Boolean> = _refreshing.asStateFlow()

    private val _messages = Channel<String>(Channel.BUFFERED)
    val messages: Flow<String> = _messages.receiveAsFlow()

    /** Pull-to-refresh: refreshes owned cards whose prices are over a day old. */
    fun refreshPrices() {
        if (_refreshing.value) return
        viewModelScope.launch {
            _refreshing.value = true
            val result = try {
                priceRefresh.refreshStale()
            } finally {
                _refreshing.value = false
            }
            _messages.send(refreshMessage(result))
        }
    }

    val state: StateFlow<CollectionUiState?> = combine(
        collection.observeCollection(),
        pendingScans.observe(),
        settings.settings.map { it.collectionSort },
        collection.observeLastPriceUpdate(),
    ) { cards, pending, sort, updated -> CollectionUiState(CollectionGrouping.group(cards, sort), pending, sort, updated) }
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

internal fun refreshMessage(result: RefreshResult): String = when (result.outcome) {
    RefreshResult.Outcome.OFFLINE -> "You're offline. Showing the last known prices."
    RefreshResult.Outcome.SERVER_UNAVAILABLE -> "The price service isn't responding. Try again later."
    RefreshResult.Outcome.DONE -> when {
        result.refreshed == 0 -> "Prices are up to date. Each card refreshes at most once a day."
        result.remaining > 0 -> "Updated ${result.refreshed} cards. The rest will follow later."
        result.refreshed == 1 -> "Updated prices for 1 card."
        else -> "Updated prices for ${result.refreshed} cards."
    }
}

package app.slabless.ui.collection

import app.slabless.data.trade.TradeRepository
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.slabless.data.collection.BinderRepository
import app.slabless.data.collection.CardGroup
import app.slabless.data.collection.CollectionGrouping
import app.slabless.data.collection.CollectionRepository
import app.slabless.data.collection.CollectionSort
import app.slabless.data.collection.OwnedCard
import app.slabless.data.db.entity.BinderEntity
import app.slabless.data.db.entity.SetEntity
import app.slabless.data.sets.SetProgress
import app.slabless.data.sets.SetProgressRepository
import app.slabless.data.sets.SetProgressRow
import app.slabless.data.sets.SetSort
import app.slabless.data.db.entity.PendingScanEntity
import app.slabless.data.pending.PendingScanRepository
import app.slabless.data.prices.PriceRefreshRepository
import app.slabless.data.prices.RefreshResult
import app.slabless.data.settings.SettingsRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** Which part of the collection is shown. */
sealed interface BinderFilter {
    data object All : BinderFilter
    data object Unsorted : BinderFilter
    data class Binder(val id: Long) : BinderFilter

    fun matches(card: OwnedCard): Boolean = when (this) {
        All -> true
        Unsorted -> card.binderId == null
        is Binder -> card.binderId == id
    }
}

/** One chip in the binder row, with that binder's totals. */
data class BinderChip(
    val filter: BinderFilter,
    val label: String,
    val colorKey: String?,
    val copies: Int,
    val valueEurCents: Long,
)

data class CollectionUiState(
    val groups: List<CardGroup>,
    val pending: List<PendingScanEntity>,
    val sort: CollectionSort = CollectionSort.RECENT,
    val pricesUpdatedAt: Long? = null,
    val chips: List<BinderChip> = emptyList(),
    val filter: BinderFilter = BinderFilter.All,
    /** Card ids selected for a bulk move; empty = not in selection mode. */
    val selected: Set<String> = emptySet(),
    val binders: List<BinderEntity> = emptyList(),
    /** The sets list (only filled on the Sets page): sets the shown cards come from, sorted by [setSort]. */
    val setRows: List<SetProgressRow> = emptyList(),
    val setSort: SetSort = SetSort.COMPLETE,
    /** Cards on the trade sheet (copies offered + cards looked for), shown on the Trade button. */
    val tradeCount: Int = 0,
) {
    val copyCount: Int get() = groups.sumOf { it.totalQuantity }
    val valueEurCents: Long get() = groups.sumOf { it.valueEurCents }
    val selecting: Boolean get() = selected.isNotEmpty()
    val currentChip: BinderChip? get() = chips.firstOrNull { it.filter == filter }
}

@HiltViewModel
class CollectionViewModel @Inject constructor(
    private val collection: CollectionRepository,
    private val pendingScans: PendingScanRepository,
    private val settings: SettingsRepository,
    private val priceRefresh: PriceRefreshRepository,
    binderRepository: BinderRepository,
    setProgress: SetProgressRepository,
    private val trades: TradeRepository,
) : ViewModel() {

    private val filter = MutableStateFlow<BinderFilter>(BinderFilter.All)
    private val setSort = MutableStateFlow(SetSort.COMPLETE)
    private val selection = MutableStateFlow<Set<String>>(emptySet())
    /** True on the Sets page, which uses its own copy of this ViewModel; only then are set rows worked out. */
    private val setsPage = MutableStateFlow(false)

    private val _refreshing = MutableStateFlow(false)
    /** True while a pull-to-refresh is running. */
    val refreshing: StateFlow<Boolean> = _refreshing.asStateFlow()

    private val _messages = Channel<String>(Channel.BUFFERED)
    val messages: Flow<String> = _messages.receiveAsFlow()

    private data class Inputs(
        val cards: List<OwnedCard>,
        val pending: List<PendingScanEntity>,
        val sort: CollectionSort,
        val updated: Long?,
        val binders: List<BinderEntity>,
        val sets: Map<String, SetEntity> = emptyMap(),
        val tradeCount: Int = 0,
    )

    private val inputs = combine(
        collection.observeCollection(),
        pendingScans.observe(),
        settings.settings.map { it.collectionSort },
        collection.observeLastPriceUpdate(),
        binderRepository.observe(),
    ) { cards, pending, sort, updated, binders -> Inputs(cards, pending, sort, updated, binders) }
        .combine(setProgress.observeSets()) { input, sets -> input.copy(sets = sets) }
        .combine(trades.observeSheet()) { input, sheet -> input.copy(tradeCount = sheet.offers.sumOf { it.quantity } + sheet.wants.size) }

    val state: StateFlow<CollectionUiState?> = combine(inputs, filter, selection, setSort, setsPage) { input, rawFilter, selected, sortSets, sets ->
        // A deleted binder's filter falls back to All.
        val activeFilter = if (rawFilter is BinderFilter.Binder && input.binders.none { it.id == rawFilter.id }) BinderFilter.All else rawFilter
        val visible = input.cards.filter(activeFilter::matches)
        val groups = CollectionGrouping.group(visible, input.sort)
        CollectionUiState(
            groups = groups,
            pending = if (activeFilter == BinderFilter.All) input.pending else emptyList(),
            sort = input.sort,
            pricesUpdatedAt = input.updated,
            chips = chips(input.cards, input.binders),
            filter = activeFilter,
            selected = selected.intersect(groups.map { it.cardId }.toSet()),
            binders = input.binders,
            setRows = if (sets) SetProgress.sort(SetProgress.rows(visible, input.sets), sortSets) else emptyList(),
            setSort = sortSets,
            tradeCount = input.tradeCount,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun setFilter(f: BinderFilter) {
        filter.value = f
        selection.value = emptySet()
    }

    fun setSetSort(sort: SetSort) {
        setSort.value = sort
    }

    fun setSort(sort: CollectionSort) {
        viewModelScope.launch { settings.setCollectionSort(sort) }
    }

    // ---- Selection & bulk move ----------------------------------------------------------

    /** Used as the Sets page: work out set rows, starting from the binder filter Collection had. Once only. */
    fun openAsSetsPage(binderId: Long?, unsorted: Boolean) {
        if (setsPage.value) return
        filter.value = when {
            binderId != null -> BinderFilter.Binder(binderId)
            unsorted -> BinderFilter.Unsorted
            else -> BinderFilter.All
        }
        setsPage.value = true
    }

    fun toggleSelected(cardId: String) {
        selection.value = selection.value.let { if (cardId in it) it - cardId else it + cardId }
    }

    fun selectAll() {
        selection.value = state.value?.groups?.map { it.cardId }?.toSet().orEmpty()
    }

    fun clearSelection() {
        selection.value = emptySet()
    }

    /** Moves every copy of the selected cards that's visible in the current filter. */
    /** Selection bar → "Add to trade sheet": every copy row of the selected cards, one copy each. */
    fun addSelectedToTrade() {
        val current = state.value ?: return
        val groups = current.groups.filter { it.cardId in current.selected }
        val itemIds = groups.flatMap { g -> g.entries.map { it.itemId } }
        if (itemIds.isEmpty()) return
        viewModelScope.launch {
            trades.addOffers(itemIds)
            selection.value = emptySet()
            _messages.send("Added ${groups.size} ${if (groups.size == 1) "card" else "cards"} to the trade sheet.")
        }
    }

    fun moveSelected(toBinderId: Long?) {
        val current = state.value ?: return
        val groups = current.groups.filter { it.cardId in current.selected }
        val itemIds = groups.flatMap { g -> g.entries.map { it.itemId } }
        if (itemIds.isEmpty()) return
        val targetName = current.binders.firstOrNull { it.id == toBinderId }?.name ?: "Unsorted"
        viewModelScope.launch {
            collection.moveAll(itemIds, toBinderId)
            selection.value = emptySet()
            _messages.send("Moved ${groups.size} ${if (groups.size == 1) "card" else "cards"} to $targetName.")
        }
    }

    // ---- Prices & waiting scans -----------------------------------------------------------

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

    fun retryPending(id: Long) {
        viewModelScope.launch { pendingScans.retry(id) }
    }

    fun discardPending(id: Long) {
        viewModelScope.launch { pendingScans.remove(id) }
    }

    companion object {
        fun chips(cards: List<OwnedCard>, binders: List<BinderEntity>): List<BinderChip> {
            fun chip(filter: BinderFilter, label: String, color: String?): BinderChip {
                val inChip = cards.filter(filter::matches)
                return BinderChip(
                    filter, label, color,
                    copies = inChip.sumOf { it.quantity },
                    valueEurCents = inChip.filter { it.latestPriceCurrency == "EUR" }.sumOf { (it.latestPriceCents ?: 0) * it.quantity },
                )
            }
            return listOf(chip(BinderFilter.All, "All", null), chip(BinderFilter.Unsorted, "Unsorted", null)) +
                binders.map { chip(BinderFilter.Binder(it.id), it.name, it.color) }
        }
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

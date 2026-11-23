package app.slabless.ui.cardpage

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import app.slabless.data.collection.CardPageData
import app.slabless.data.collection.CardPageRepository
import app.slabless.data.collection.CollectionRepository
import app.slabless.data.collection.RecentlyRemoved
import app.slabless.data.collection.RemovedCopy
import app.slabless.data.db.entity.CardCondition
import app.slabless.data.prices.PriceRefreshRepository
import app.slabless.data.prices.PriceRefreshRepository.CardFetch
import app.slabless.ui.navigation.CardPageRoute
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * One line in "Your copies". Owned copies have an [itemId]; each variant the user doesn't own
 * yet gets one row with quantity 0 so it can be added with +.
 */
data class CopyRow(
    val itemId: Long?,
    val variantId: String,
    val variantLabel: String,
    val condition: CardCondition?,
    val purchasePriceCents: Long?,
    val quantity: Int,
    val eurCents: Long?,
    val usdCents: Long?,
    val binderId: Long? = null,
    val binderName: String? = null,
    val binderColor: String? = null,
)

sealed interface CardPageUiState {
    data object Loading : CardPageUiState
    /** Not stored on the phone and couldn't be fetched. */
    data class Unavailable(val offline: Boolean) : CardPageUiState
    data class Loaded(val data: CardPageData, val rows: List<CopyRow>, val fetch: CardFetch?) : CardPageUiState
}

@HiltViewModel
class CardPageViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    pages: CardPageRepository,
    private val collection: CollectionRepository,
    private val refresh: PriceRefreshRepository,
    private val recentlyRemoved: RecentlyRemoved,
) : ViewModel() {

    private val cardId = savedStateHandle.toRoute<CardPageRoute>().cardId

    /** null while the on-open refresh is running. */
    private val fetch = MutableStateFlow<CardFetch?>(null)

    val state: StateFlow<CardPageUiState> = combine(pages.observe(cardId), fetch) { data, fetchResult ->
        when {
            data != null -> CardPageUiState.Loaded(data, buildRows(data), fetchResult)
            fetchResult == null || fetchResult == CardFetch.UPDATED -> CardPageUiState.Loading
            else -> CardPageUiState.Unavailable(offline = fetchResult == CardFetch.OFFLINE)
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), CardPageUiState.Loading)

    init {
        // Loads the card if it came from search, and refreshes prices older than a day.
        viewModelScope.launch { fetch.value = refresh.ensureFresh(cardId) }
    }

    fun plus(row: CopyRow) {
        viewModelScope.launch {
            if (row.itemId == null) collection.addOneOfVariant(cardId, row.variantId) else collection.increment(row.itemId)
        }
    }

    fun minus(row: CopyRow) {
        val itemId = row.itemId ?: return
        viewModelScope.launch {
            collection.decrement(itemId)?.let { recentlyRemoved.set(RemovedCopy(it, nameOrCard())) }
        }
    }

    fun save(itemId: Long, variantId: String, quantity: Int, condition: CardCondition, purchasePriceCents: Long?) {
        viewModelScope.launch { collection.updateCopy(itemId, variantId, quantity, condition, purchasePriceCents) }
    }

    /** Moves [quantity] copies of a row to another binder (null = Unsorted). */
    fun move(itemId: Long, quantity: Int, binderId: Long?) {
        viewModelScope.launch { collection.moveCopies(itemId, quantity, binderId) }
    }

    fun remove(itemId: Long) {
        viewModelScope.launch {
            collection.removeItem(itemId)?.let { recentlyRemoved.set(RemovedCopy(it, nameOrCard())) }
        }
    }

    private fun nameOrCard(): String = (state.value as? CardPageUiState.Loaded)?.data?.card?.name ?: "card"

    companion object {
        const val NO_VARIANT_LABEL = "Variant not set"

        fun buildRows(data: CardPageData): List<CopyRow> {
            val rows = mutableListOf<CopyRow>()
            fun copyRow(copy: app.slabless.data.db.entity.CollectionItemEntity, label: String) = CopyRow(
                itemId = copy.id,
                variantId = copy.variantId,
                variantLabel = label,
                condition = copy.condition,
                purchasePriceCents = copy.purchasePriceCents,
                quantity = copy.quantity,
                eurCents = data.eurPriceOf(copy),
                usdCents = if (copy.variantId.isEmpty()) {
                    data.card.latestPriceCents.takeIf { data.card.latestPriceCurrency == "USD" }
                } else {
                    data.variant(copy.variantId)?.tcgplayerUsdCents
                },
                binderId = copy.binderId,
                binderName = data.binder(copy.binderId)?.name,
                binderColor = data.binder(copy.binderId)?.color,
            )
            data.variants.forEach { v ->
                val owned = data.copies.filter { it.variantId == v.variantId }
                if (owned.isEmpty()) {
                    rows += CopyRow(null, v.variantId, v.label, null, null, 0, v.cardmarketEurCents, v.tcgplayerUsdCents)
                } else {
                    owned.forEach { rows += copyRow(it, v.label) }
                }
            }
            // Copies without a (known) variant, e.g. added before variants existed.
            val known = data.variants.map { it.variantId }.toSet()
            data.copies.filter { it.variantId !in known }.forEach { rows += copyRow(it, NO_VARIANT_LABEL) }
            // Card without any variant data from TCGdex: still allow adding it.
            if (rows.isEmpty()) {
                val c = data.card
                rows += CopyRow(
                    null, "", "Standard", null, null, 0,
                    c.latestPriceCents.takeIf { c.latestPriceCurrency == "EUR" },
                    c.latestPriceCents.takeIf { c.latestPriceCurrency == "USD" },
                )
            }
            return rows
        }
    }
}

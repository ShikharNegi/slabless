package app.slabless.ui.carddetail

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import app.slabless.data.collection.CollectionRepository
import app.slabless.data.collection.RecentlyRemoved
import app.slabless.data.collection.RemovedCopy
import app.slabless.data.db.dao.CollectionItemWithCard
import app.slabless.data.db.entity.CardCondition
import app.slabless.ui.navigation.CardDetailRoute
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import app.slabless.data.prices.PricePoint
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

sealed interface CardDetailUiState {
    data object Loading : CardDetailUiState
    data class Loaded(
        val copy: CollectionItemWithCard,
        /** Cardmarket history (EUR) of the copy's saved variant. */
        val history: List<PricePoint> = emptyList(),
    ) : CardDetailUiState
    /** The copy no longer exists (e.g. removed elsewhere). */
    data object Missing : CardDetailUiState
}

/** Screen closes after these. */
enum class CardDetailEvent { Saved, Removed }

@HiltViewModel
class CardDetailViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val collection: CollectionRepository,
    private val recentlyRemoved: RecentlyRemoved,
) : ViewModel() {

    private val itemId = savedStateHandle.toRoute<CardDetailRoute>().itemId

    @OptIn(ExperimentalCoroutinesApi::class)
    val state: StateFlow<CardDetailUiState> = collection.observeCopy(itemId)
        .flatMapLatest { copy ->
            if (copy == null) {
                flowOf(CardDetailUiState.Missing)
            } else {
                collection.observeHistory(copy.item.cardId, copy.item.variantId).map { history ->
                    CardDetailUiState.Loaded(copy, history)
                }
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), CardDetailUiState.Loading)

    private val _events = Channel<CardDetailEvent>(Channel.BUFFERED)
    val events: Flow<CardDetailEvent> = _events.receiveAsFlow()

    fun save(variantId: String, quantity: Int, condition: CardCondition, purchasePriceCents: Long?) {
        viewModelScope.launch {
            collection.updateCopy(itemId, variantId, quantity, condition, purchasePriceCents)
            _events.send(CardDetailEvent.Saved)
        }
    }

    fun remove() {
        viewModelScope.launch {
            val name = (state.value as? CardDetailUiState.Loaded)?.copy?.card?.name ?: "card"
            collection.removeItem(itemId)?.let { recentlyRemoved.set(RemovedCopy(it, name)) }
            _events.send(CardDetailEvent.Removed)
        }
    }
}

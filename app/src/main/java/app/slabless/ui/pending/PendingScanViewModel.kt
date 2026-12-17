package app.slabless.ui.pending

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import app.slabless.data.cards.CardMatch
import app.slabless.data.collection.CollectionRepository
import app.slabless.data.db.entity.CardCondition
import app.slabless.data.db.entity.CardLanguage
import app.slabless.data.db.entity.PendingScanEntity
import app.slabless.data.pending.PendingScanRepository
import app.slabless.ui.navigation.PendingScanRoute
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class PendingScanUiState(
    val scan: PendingScanEntity?,
    val matches: List<CardMatch>,
    /** Set once the card was added or the scan discarded: the screen then closes. */
    val finished: Boolean = false,
)

/** Lets the user pick the right card for a scan that was resolved in the background. */
@HiltViewModel
class PendingScanViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val pending: PendingScanRepository,
    private val collection: CollectionRepository,
    private val names: app.slabless.data.cards.CardNames,
) : ViewModel() {

    // The navigation argument (pendingId) arrives through SavedStateHandle.
    private val id = savedStateHandle.toRoute<PendingScanRoute>().pendingId

    private val _state = MutableStateFlow<PendingScanUiState?>(null)
    val state: StateFlow<PendingScanUiState?> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            _state.value = PendingScanUiState(pending.get(id), pending.matches(id))
        }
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
                language = _state.value?.scan?.language ?: CardLanguage.ENGLISH,
            )
            _state.value?.scan?.language?.let { names.ensure(match.card.id, it) }
            pending.remove(id)
            _state.value = _state.value?.copy(finished = true)
        }
    }

    fun discard() {
        viewModelScope.launch {
            pending.remove(id)
            _state.value = _state.value?.copy(finished = true)
        }
    }
}

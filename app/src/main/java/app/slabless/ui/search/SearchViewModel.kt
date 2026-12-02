package app.slabless.ui.search

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.slabless.data.cards.CardSearchRepository
import app.slabless.data.cards.SearchHit
import app.slabless.data.cards.SearchOutcome
import app.slabless.data.trade.TradeRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** Result of pressing Search (online). */
sealed interface RemoteSearch {
    data object Idle : RemoteSearch
    data class Loading(val query: String) : RemoteSearch
    data class Done(val query: String, val hits: List<SearchHit>) : RemoteSearch
    data class Offline(val query: String) : RemoteSearch
    data class Failed(val query: String, val code: Int) : RemoteSearch
}

data class SearchUiState(
    val query: String,
    /** Cards on the phone matching as you type (works offline). */
    val local: List<SearchHit>,
    val remote: RemoteSearch,
) {
    /** Online results are shown once they belong to the current query. */
    val showingOnline: Boolean get() = remote is RemoteSearch.Done && remote.query == query.trim()
}

@OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
@HiltViewModel
class SearchViewModel @Inject constructor(
    private val repo: CardSearchRepository,
    savedStateHandle: SavedStateHandle,
    private val trades: TradeRepository,
) : ViewModel() {

    /** Opened from the trade sheet's "Find a card": a tap puts the card on "Looking for" instead of opening it. */
    val forTrade: Boolean = savedStateHandle.get<Boolean>("forTrade") ?: false

    private val query = MutableStateFlow("")
    private val remote = MutableStateFlow<RemoteSearch>(RemoteSearch.Idle)
    private var remoteJob: Job? = null

    private val local = query
        .debounce(150)
        .flatMapLatest { q -> if (q.isBlank()) flowOf(emptyList()) else repo.local(q) }

    val state: StateFlow<SearchUiState> = combine(query, local, remote) { q, l, r -> SearchUiState(q, l, r) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SearchUiState("", emptyList(), RemoteSearch.Idle))

    val currentQuery: StateFlow<String> = query.asStateFlow()

    init {
        // Opened with a query (e.g. "Search instead" on a scan): search for it straight away.
        savedStateHandle.get<String>("query")?.takeIf { it.isNotBlank() }?.let {
            query.value = it
            submit()
        }
    }

    /** Trade sheet: adds a shown result to "Looking for" (local or online, whichever lists it). */
    fun wantCard(cardId: String, then: () -> Unit) {
        val s = state.value
        val hit = ((s.remote as? RemoteSearch.Done)?.hits.orEmpty() + s.local).firstOrNull { it.cardId == cardId } ?: return
        viewModelScope.launch {
            trades.addWant(hit)
            then()
        }
    }

    fun onQueryChange(text: String) {
        query.value = text
    }

    /** Keyboard "Search": one online search for the current text. */
    fun submit() {
        val q = query.value.trim()
        if (q.isEmpty()) return
        remoteJob?.cancel()
        remote.value = RemoteSearch.Loading(q)
        remoteJob = viewModelScope.launch {
            remote.value = when (val outcome = repo.remote(q)) {
                is SearchOutcome.Results -> RemoteSearch.Done(q, outcome.hits)
                SearchOutcome.Offline -> RemoteSearch.Offline(q)
                is SearchOutcome.Failed -> RemoteSearch.Failed(q, outcome.code)
            }
        }
    }
}

package app.slabless.ui.grades

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import app.slabless.data.grading.PreGradeCardLinker
import app.slabless.data.prices.PriceRefreshRepository
import app.slabless.theme.SlablessTheme
import app.slabless.ui.navigation.LinkCardRoute
import app.slabless.ui.search.SearchContent
import app.slabless.ui.search.SearchViewModel
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** Links a pre-grade to the card the user found (the search itself is the app's usual [SearchViewModel]). */
@HiltViewModel
class LinkCardViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val linker: PreGradeCardLinker,
    private val cards: PriceRefreshRepository,
) : ViewModel() {
    private val id = savedStateHandle.toRoute<LinkCardRoute>().preGradeId

    /** Whether it's linked now (then "Remove the link" is offered). */
    val linked: StateFlow<Boolean> = linker.observeLink(id).map { it?.card != null }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message

    /** Links the card (fetching it first if it only came from an online search), then [onDone]. */
    fun link(cardId: String, onDone: () -> Unit) {
        viewModelScope.launch {
            _message.value = null
            cards.ensureFresh(cardId) // stores a card found online; an offline failure is fine if it's already stored
            if (linker.link(id, cardId)) onDone() else _message.value = "Couldn't get that card. Check your connection and try again."
        }
    }

    fun unlink(onDone: () -> Unit) {
        viewModelScope.launch { linker.unlink(id); onDone() }
    }
}

/** "Which card is this?": search by name or number (filled in with what was read) and link the right card. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LinkCardScreen(
    onClose: () -> Unit,
    viewModel: LinkCardViewModel = hiltViewModel(),
    search: SearchViewModel = hiltViewModel(),
) {
    val colors = SlablessTheme.colors
    val state by search.state.collectAsStateWithLifecycle()
    val query by search.currentQuery.collectAsStateWithLifecycle()
    val linked by viewModel.linked.collectAsStateWithLifecycle()
    val message by viewModel.message.collectAsStateWithLifecycle()
    Scaffold(
        containerColor = colors.background,
        contentWindowInsets = WindowInsets(0),
        topBar = {
            TopAppBar(
                windowInsets = WindowInsets(0),
                title = { Text("Which card is this?") },
                navigationIcon = { IconButton(onClick = onClose) { Icon(Icons.Filled.Close, contentDescription = "Close") } },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = colors.background, titleContentColor = colors.text, navigationIconContentColor = colors.text,
                ),
            )
        },
        bottomBar = {
            if (linked) {
                TextButton(onClick = { viewModel.unlink(onClose) }, modifier = Modifier.padding(horizontal = 8.dp).heightIn(min = 48.dp)) {
                    Text("Remove the link", color = colors.warningText)
                }
            }
        },
    ) { padding ->
        Column(Modifier.padding(padding), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                "Pick the card this pre-grade is of. Linking doesn't add it to your collection.",
                style = MaterialTheme.typography.bodyMedium, color = colors.mutedText,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            )
            message?.let {
                Text(
                    it, style = MaterialTheme.typography.bodyMedium, color = colors.warningText,
                    modifier = Modifier.padding(horizontal = 16.dp).semantics { liveRegion = LiveRegionMode.Polite },
                )
            }
            SearchContent(
                query = query,
                state = state,
                onQueryChange = search::onQueryChange,
                onSubmit = search::submit,
                onOpenCard = { cardId -> viewModel.link(cardId, onClose) },
                autoFocus = query.isBlank(),
            )
        }
    }
}

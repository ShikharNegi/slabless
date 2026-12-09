package app.slabless.ui.sets

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.slabless.data.sets.SetSort
import app.slabless.theme.SlablessTheme
import app.slabless.ui.collection.BinderChips
import app.slabless.ui.collection.BinderFilter
import app.slabless.ui.collection.CollectionUiState
import app.slabless.ui.collection.CollectionViewModel
import app.slabless.ui.collection.SetSortMenu
import app.slabless.ui.components.LocalBottomBarSpace

/**
 * The sets list (approved mockup, Dec 2026: Collection's "Sets" button, no longer a third view of Collection): one row
 * per set you own cards from, filtered by the binder chips, sorted. Uses its own copy of Collection's ViewModel, which
 * works out set rows only here.
 */
@Composable
fun SetsScreen(
    binderId: Long?,
    unsorted: Boolean,
    onBack: () -> Unit,
    onManageBinders: () -> Unit,
    onOpenSet: (String) -> Unit,
    viewModel: CollectionViewModel = hiltViewModel(),
) {
    LaunchedEffect(viewModel) { viewModel.openAsSetsPage(binderId, unsorted) }
    val state by viewModel.state.collectAsStateWithLifecycle()
    state?.let { SetsContent(it, onBack, viewModel::setFilter, onManageBinders, viewModel::setSetSort, onOpenSet) }
}

@Composable
fun SetsContent(
    state: CollectionUiState,
    onBack: () -> Unit,
    onFilter: (BinderFilter) -> Unit,
    onManageBinders: () -> Unit,
    onSetSort: (SetSort) -> Unit,
    onOpenSet: (String) -> Unit,
) {
    val colors = SlablessTheme.colors
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, top = 8.dp, end = 16.dp, bottom = 16.dp + LocalBottomBarSpace.current),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back to Collection", tint = colors.text)
                }
                Column {
                    Text("Sets", style = MaterialTheme.typography.headlineSmall, color = colors.text, modifier = Modifier.semantics { heading() })
                    Text(
                        "${state.setRows.size} ${if (state.setRows.size == 1) "set" else "sets"} · tap one to see what’s missing",
                        style = MaterialTheme.typography.bodyMedium, color = colors.mutedText,
                    )
                }
            }
        }
        item { BinderChips(state, onFilter, onManageBinders) }
        if (state.setRows.size > 1) item { SetSortMenu(state.setSort, onSetSort) }
        if (state.setRows.isEmpty()) {
            item {
                Text(
                    "No cards in ${state.currentChip?.label ?: "this binder"} yet.",
                    style = MaterialTheme.typography.bodyMedium, color = colors.mutedText,
                )
            }
        }
        items(state.setRows, key = { "s${it.setId}" }) { row -> SetProgressRowItem(row) { onOpenSet(row.setId) } }
    }
}

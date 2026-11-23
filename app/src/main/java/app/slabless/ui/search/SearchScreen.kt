package app.slabless.ui.search

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.slabless.data.cards.SearchHit
import app.slabless.theme.SlablessTheme
import app.slabless.ui.components.SlablessCard
import app.slabless.ui.components.formatMoney
import coil3.compose.AsyncImage
import androidx.compose.runtime.getValue

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SearchScreen(onBack: () -> Unit, onOpenCard: (String) -> Unit, viewModel: SearchViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    // The text field reads the query directly (not the debounced state) so typing never lags.
    val query by viewModel.currentQuery.collectAsStateWithLifecycle()
    val colors = SlablessTheme.colors
    Scaffold(
        containerColor = colors.background,
        contentWindowInsets = WindowInsets(0),
        topBar = {
            TopAppBar(
                windowInsets = WindowInsets(0),
                title = { Text("Add a card") },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = colors.background, titleContentColor = colors.text, navigationIconContentColor = colors.text,
                ),
            )
        },
    ) { padding ->
        SearchContent(
            query = query,
            state = state,
            onQueryChange = viewModel::onQueryChange,
            onSubmit = viewModel::submit,
            onOpenCard = onOpenCard,
            modifier = Modifier.padding(padding),
        )
    }
}

@Composable
fun SearchContent(
    query: String,
    state: SearchUiState,
    onQueryChange: (String) -> Unit,
    onSubmit: () -> Unit,
    onOpenCard: (String) -> Unit,
    modifier: Modifier = Modifier,
    autoFocus: Boolean = true,
) {
    val colors = SlablessTheme.colors
    val focus = remember { FocusRequester() }
    if (autoFocus) LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }

    Column(modifier.fillMaxSize().imePadding()) {
        OutlinedTextField(
            value = query,
            onValueChange = onQueryChange,
            singleLine = true,
            label = { Text("Card name or number") },
            placeholder = { Text("e.g. a name, 012/128, or both") },
            leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
            trailingIcon = {
                if (query.isNotEmpty()) {
                    IconButton(onClick = { onQueryChange("") }) { Icon(Icons.Filled.Clear, contentDescription = "Clear search") }
                }
            },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { onSubmit() }),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).focusRequester(focus),
        )
        val remote = state.remote
        val loading = remote is RemoteSearch.Loading && remote.query == query.trim()
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (query.isBlank()) {
                item {
                    Text(
                        "Type the card's name, or the number printed at the bottom of the card (like 125/197), then press Search.",
                        style = MaterialTheme.typography.bodyMedium, color = colors.mutedText,
                    )
                }
                return@LazyColumn
            }
            if (!state.showingOnline) {
                item {
                    Button(
                        onClick = onSubmit,
                        enabled = !loading,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = colors.primary, contentColor = colors.onPrimary),
                    ) {
                        if (loading) {
                            CircularProgressIndicator(color = colors.onPrimary, strokeWidth = 2.dp, modifier = Modifier.width(20.dp).aspectRatio(1f))
                            Spacer(Modifier.width(12.dp))
                            Text("Searching…")
                        } else {
                            Icon(Icons.Filled.Search, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text("Search all cards for \"${query.trim()}\"", maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
                when {
                    remote is RemoteSearch.Offline && remote.query == query.trim() -> item {
                        Message("You're offline. Showing cards already saved on your phone.", colors.warningText)
                    }
                    remote is RemoteSearch.Failed && remote.query == query.trim() -> item {
                        Message("The card database isn't responding (${remote.code}). Try again in a moment.", colors.warningText)
                    }
                }
            }
            val hits = if (state.showingOnline) (remote as RemoteSearch.Done).hits else state.local
            item {
                Text(
                    when {
                        state.showingOnline && hits.isEmpty() -> "No cards found for \"${query.trim()}\"."
                        state.showingOnline -> "${hits.size} ${if (hits.size == 1) "card" else "cards"} found"
                        hits.isEmpty() -> "No saved cards match yet."
                        else -> "On your phone"
                    },
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.text,
                    modifier = Modifier.padding(top = 4.dp).semantics { heading(); liveRegion = LiveRegionMode.Polite },
                )
            }
            items(hits, key = { it.cardId }) { hit -> HitRow(hit, onClick = { onOpenCard(hit.cardId) }) }
        }
    }
}

@Composable
private fun Message(text: String, color: androidx.compose.ui.graphics.Color) {
    Text(text, style = MaterialTheme.typography.bodyMedium, color = color, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
}

@Composable
private fun HitRow(hit: SearchHit, onClick: () -> Unit) {
    val colors = SlablessTheme.colors
    SlablessCard(Modifier.fillMaxWidth(), onClick = onClick) {
        Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
            val thumb = Modifier.width(48.dp).aspectRatio(63f / 88f).clip(RoundedCornerShape(5.dp))
            if (hit.imageUrl != null) {
                AsyncImage(hit.imageUrl, contentDescription = null, contentScale = ContentScale.Crop, modifier = thumb)
            } else {
                Box(thumb.background(colors.border))
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(hit.name, style = MaterialTheme.typography.titleMedium, color = colors.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    listOfNotNull(hit.setName, hit.setCode).joinToString(" · ").ifBlank { "Unknown set" },
                    style = MaterialTheme.typography.bodySmall, color = colors.mutedText, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                Text(hit.number, style = MaterialTheme.typography.bodySmall, color = colors.mutedText)
            }
            Column(horizontalAlignment = Alignment.End) {
                hit.priceCents?.let {
                    Text(formatMoney(it, hit.priceCurrency ?: "EUR"), style = MaterialTheme.typography.labelLarge, color = colors.accentText)
                }
                if (hit.ownedQuantity > 0) {
                    Text("Owned ×${hit.ownedQuantity}", style = MaterialTheme.typography.bodySmall, color = colors.successText)
                }
            }
        }
    }
}

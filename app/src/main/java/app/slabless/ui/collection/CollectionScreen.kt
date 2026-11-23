package app.slabless.ui.collection

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import app.slabless.ui.components.formatUpdated
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.slabless.data.collection.CardGroup
import app.slabless.data.collection.CollectionSort
import app.slabless.data.collection.OwnedCard
import app.slabless.data.db.entity.PendingScanEntity
import app.slabless.data.db.entity.PendingScanStatus
import app.slabless.theme.SlablessTheme
import app.slabless.ui.components.EmptyState
import app.slabless.ui.components.SlablessCard
import app.slabless.ui.components.SlablessIcons
import app.slabless.ui.components.formatMoney
import app.slabless.ui.scan.label
import coil3.compose.AsyncImage

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun CollectionScreen(
    onScan: () -> Unit,
    onOpenPending: (Long) -> Unit,
    onOpenCopy: (Long) -> Unit,
    viewModel: CollectionViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val refreshing by viewModel.refreshing.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(viewModel) {
        viewModel.messages.collect { snackbar.currentSnackbarData?.dismiss(); snackbar.showSnackbar(it) }
    }
    // Pull down to refresh prices (Material's standard swipe-to-refresh gesture).
    PullToRefreshBox(isRefreshing = refreshing, onRefresh = viewModel::refreshPrices, modifier = Modifier.fillMaxSize()) {
        state?.let {
            CollectionContent(
                state = it,
                onScan = onScan,
                onOpenPending = onOpenPending,
                onOpenCopy = onOpenCopy,
                onSort = viewModel::setSort,
                onRetry = viewModel::retryPending,
                onDiscard = viewModel::discardPending,
            )
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter))
    }
}

@Composable
fun CollectionContent(
    state: CollectionUiState,
    onScan: () -> Unit,
    onOpenPending: (Long) -> Unit,
    onOpenCopy: (Long) -> Unit,
    onSort: (CollectionSort) -> Unit,
    onRetry: (Long) -> Unit,
    onDiscard: (Long) -> Unit,
) {
    val colors = SlablessTheme.colors
    if (state.groups.isEmpty() && state.pending.isEmpty()) {
        // verticalScroll keeps pull-to-refresh working on the empty screen too.
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) {
            EmptyState(
                icon = SlablessIcons.Collection,
                title = "Your collection is empty",
                message = "Scan a card to add it. Its price comes along automatically.",
                modifier = Modifier.heightIn(min = 400.dp),
            )
            Button(
                onClick = onScan,
                modifier = Modifier.padding(bottom = 32.dp).heightIn(min = 52.dp),
                colors = ButtonDefaults.buttonColors(containerColor = colors.primary, contentColor = colors.onPrimary),
            ) { Text("Scan a card") }
        }
        return
    }
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        "Collection", style = MaterialTheme.typography.headlineSmall, color = colors.text,
                        modifier = Modifier.semantics { heading() },
                    )
                    Text(
                        "${state.copyCount} ${if (state.copyCount == 1) "card" else "cards"}" +
                            (state.pricesUpdatedAt?.let { " · prices updated ${formatUpdated(it)}" } ?: ""),
                        style = MaterialTheme.typography.bodyMedium, color = colors.mutedText,
                    )
                }
                if (state.groups.size > 1) SortMenu(state.sort, onSort)
            }
        }
        if (state.pending.isNotEmpty()) {
            item { SectionTitle("Waiting (${state.pending.size})") }
            items(state.pending, key = { "p${it.id}" }) { PendingRow(it, onOpenPending, onRetry, onDiscard) }
            if (state.groups.isNotEmpty()) item { SectionTitle("Your cards") }
        }
        items(state.groups, key = { "g${it.cardId}" }) { CardGroupRow(it, onOpenCopy) }
    }
}

@Composable
private fun SortMenu(sort: CollectionSort, onSort: (CollectionSort) -> Unit) {
    val colors = SlablessTheme.colors
    var open by rememberSaveable { mutableStateOf(false) }
    Box {
        TextButton(onClick = { open = true }) {
            Text("Sort: ${sort.label}", color = colors.accentText)
            Icon(Icons.Filled.ArrowDropDown, contentDescription = null, tint = colors.accentText)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }, containerColor = colors.surface) {
            CollectionSort.entries.forEach { option ->
                DropdownMenuItem(
                    text = { Text(option.label, color = colors.text) },
                    onClick = { onSort(option); open = false },
                )
            }
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text, style = MaterialTheme.typography.titleMedium, color = SlablessTheme.colors.text,
        modifier = Modifier.padding(top = 8.dp).semantics { heading() },
    )
}

/** One card with each owned variant/condition beneath it; tap an entry to edit it. */
@Composable
private fun CardGroupRow(group: CardGroup, onOpenCopy: (Long) -> Unit) {
    val colors = SlablessTheme.colors
    SlablessCard(Modifier.fillMaxWidth()) {
        Column {
            Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                val thumb = Modifier.width(48.dp).aspectRatio(63f / 88f).clip(RoundedCornerShape(5.dp))
                if (group.imageUrl != null) {
                    AsyncImage(group.imageUrl, contentDescription = null, contentScale = ContentScale.Crop, modifier = thumb)
                } else {
                    Box(thumb.background(colors.border))
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(group.name, style = MaterialTheme.typography.titleMedium, color = colors.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        listOfNotNull(group.setCode ?: group.setName, group.displayNumber).joinToString(" "),
                        style = MaterialTheme.typography.bodySmall, color = colors.mutedText, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        if (group.hasAnyEurPrice) formatMoney(group.valueEurCents, "EUR") else "No price",
                        style = MaterialTheme.typography.labelLarge,
                        color = if (group.hasAnyEurPrice) colors.accentText else colors.mutedText,
                    )
                    Text("×${group.totalQuantity}", style = MaterialTheme.typography.bodySmall, color = colors.text)
                }
            }
            group.entries.forEach { entry ->
                HorizontalDivider(color = colors.border)
                CopyRow(entry, onClick = { onOpenCopy(entry.itemId) })
            }
        }
    }
}

@Composable
private fun CopyRow(entry: OwnedCard, onClick: () -> Unit) {
    val colors = SlablessTheme.colors
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clickable(role = Role.Button, onClickLabel = "Edit", onClick = onClick)
            .padding(start = 72.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                listOf(entry.variantLabel ?: "Variant not set", entry.condition.label).joinToString(" · "),
                style = MaterialTheme.typography.bodyMedium, color = colors.text,
            )
            Text(
                buildString {
                    append("×${entry.quantity}")
                    entry.latestPriceCents?.let { append(" · ${formatMoney(it, entry.latestPriceCurrency ?: "EUR")} each") }
                },
                style = MaterialTheme.typography.bodySmall, color = colors.mutedText,
            )
        }
        Icon(Icons.Filled.KeyboardArrowRight, contentDescription = null, tint = colors.mutedText)
    }
}

@Composable
private fun PendingRow(scan: PendingScanEntity, onOpen: (Long) -> Unit, onRetry: (Long) -> Unit, onDiscard: (Long) -> Unit) {
    val colors = SlablessTheme.colors
    val label = listOfNotNull(
        scan.collectorNumber?.let { n -> scan.printedTotal?.let { "$n/$it" } ?: n },
        scan.nameGuess,
    ).joinToString(" · ").ifBlank { "Scan" }
    val ready = scan.status == PendingScanStatus.READY
    SlablessCard(Modifier.fillMaxWidth(), onClick = if (ready) ({ onOpen(scan.id) }) else null) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(label, style = MaterialTheme.typography.titleMedium, color = colors.text)
            val (status, color) = when (scan.status) {
                PendingScanStatus.PENDING -> "Waiting for a connection" to colors.mutedText
                PendingScanStatus.READY -> "Found ${scan.candidates.size} " +
                    (if (scan.candidates.size == 1) "match" else "matches") + " · tap to choose" to colors.successText
                PendingScanStatus.NO_MATCH -> "No matching card found" to colors.warningText
            }
            Text(status, style = MaterialTheme.typography.bodySmall, color = color)
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                if (scan.status == PendingScanStatus.NO_MATCH) {
                    TextButton(onClick = { onRetry(scan.id) }) { Text("Try again", color = colors.accentText) }
                }
                TextButton(onClick = { onDiscard(scan.id) }) { Text("Discard", color = colors.accentText) }
            }
        }
    }
}

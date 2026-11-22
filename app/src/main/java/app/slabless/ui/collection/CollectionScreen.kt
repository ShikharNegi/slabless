package app.slabless.ui.collection

import androidx.compose.foundation.background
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
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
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

@Composable
fun CollectionScreen(
    onScan: () -> Unit,
    onOpenPending: (Long) -> Unit,
    viewModel: CollectionViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    state?.let {
        CollectionContent(it, onScan, onOpenPending, viewModel::retryPending, viewModel::discardPending)
    }
}

@Composable
fun CollectionContent(
    state: CollectionUiState,
    onScan: () -> Unit,
    onOpenPending: (Long) -> Unit,
    onRetry: (Long) -> Unit,
    onDiscard: (Long) -> Unit,
) {
    val colors = SlablessTheme.colors
    if (state.cards.isEmpty() && state.pending.isEmpty()) {
        Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
            EmptyState(
                icon = SlablessIcons.Collection,
                title = "Your collection is empty",
                message = "Scan a card to add it. Its price comes along automatically.",
                modifier = Modifier.weight(1f),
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
            Text(
                "Collection", style = MaterialTheme.typography.headlineSmall, color = colors.text,
                modifier = Modifier.semantics { heading() },
            )
            Text(
                "${state.copyCount} ${if (state.copyCount == 1) "card" else "cards"}",
                style = MaterialTheme.typography.bodyMedium, color = colors.mutedText,
            )
        }
        if (state.pending.isNotEmpty()) {
            item { SectionTitle("Waiting (${state.pending.size})") }
            items(state.pending, key = { "p${it.id}" }) { PendingRow(it, onOpenPending, onRetry, onDiscard) }
            if (state.cards.isNotEmpty()) item { SectionTitle("Your cards") }
        }
        items(state.cards, key = { "c${it.itemId}" }) { OwnedCardRow(it) }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text, style = MaterialTheme.typography.titleMedium, color = SlablessTheme.colors.text,
        modifier = Modifier.padding(top = 8.dp).semantics { heading() },
    )
}

@Composable
private fun OwnedCardRow(card: OwnedCard) {
    val colors = SlablessTheme.colors
    SlablessCard(Modifier.fillMaxWidth()) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            val thumb = Modifier.width(48.dp).aspectRatio(63f / 88f).clip(RoundedCornerShape(5.dp))
            if (card.imageUrl != null) {
                AsyncImage(card.imageUrl, contentDescription = null, contentScale = ContentScale.Crop, modifier = thumb)
            } else {
                Box(thumb.background(colors.border))
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(card.name, style = MaterialTheme.typography.titleMedium, color = colors.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    listOfNotNull(card.setCode ?: card.setName, card.displayNumber).joinToString(" "),
                    style = MaterialTheme.typography.bodySmall, color = colors.mutedText, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                Text(card.condition.label, style = MaterialTheme.typography.bodySmall, color = colors.mutedText)
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    card.latestPriceCents?.let { formatMoney(it, card.latestPriceCurrency ?: "EUR") } ?: "No price",
                    style = MaterialTheme.typography.labelLarge,
                    color = if (card.latestPriceCents != null) colors.accentText else colors.mutedText,
                )
                if (card.quantity > 1) {
                    Text("×${card.quantity}", style = MaterialTheme.typography.bodySmall, color = colors.text)
                }
            }
        }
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


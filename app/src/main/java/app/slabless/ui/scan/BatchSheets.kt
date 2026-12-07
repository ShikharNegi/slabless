package app.slabless.ui.scan

import app.slabless.ui.components.CardPicture
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.slabless.data.batch.BatchEntry
import app.slabless.data.cards.CardMatch
import app.slabless.theme.SlablessTheme
import app.slabless.ui.components.formatMoney
import app.slabless.ui.components.ControlShape

/** A tray row's sheet: pick its version, or remove it. Shared by the scan and review screens. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BatchEntrySheet(
    entry: BatchEntry,
    onDismiss: () -> Unit,
    onPick: (cardId: String) -> Unit,
    onSearch: () -> Unit,
    onRemove: () -> Unit,
    onRemoveOne: () -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = SlablessTheme.colors.surface) {
        if (entry.closest != null || entry.candidates.size > PickByPicture.GRID_FROM) {
            PickByPictureContent(entry, onPick = onPick, onSearch = onSearch, onRemove = onRemove)
        } else if (entry.candidates.size > 1) {
            PickVersionContent(entry, onPick = onPick, onSearch = onSearch, onRemove = onRemove)
        } else {
            TrayItemContent(entry, onRemove = onRemove, onRemoveOne = onRemoveOne)
        }
    }
}

/** "Which one is it?": the printings a scan matched, as a radio list. */
@Composable
fun PickVersionContent(
    entry: BatchEntry,
    onPick: (cardId: String) -> Unit,
    onSearch: () -> Unit,
    onRemove: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = SlablessTheme.colors
    var selected by rememberSaveable(entry.id) {
        mutableStateOf(entry.item.cardId ?: entry.candidates.firstOrNull()?.card?.id)
    }
    Column(
        modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 16.dp).navigationBarsPadding(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            "Which ${entry.title} is it?", style = MaterialTheme.typography.titleLarge, color = colors.text,
            modifier = Modifier.semantics { heading() },
        )
        val number = entry.reading.collectorNumber
        Text(
            (if (number != null) "$number is printed in ${entry.candidates.size} sets. " else "${entry.candidates.size} cards have this name. ") +
                "Pick the one that looks like yours: compare the set symbol and code printed near the number.",
            style = MaterialTheme.typography.bodyMedium, color = colors.mutedText,
        )
        Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            entry.candidates.forEach { match ->
                VersionRow(match, match.card.id == selected) { selected = match.card.id }
            }
        }
        Button(
            shape = ControlShape,
            onClick = { selected?.let(onPick) },
            enabled = selected != null,
            modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
            colors = ButtonDefaults.buttonColors(containerColor = colors.primary, contentColor = colors.onPrimary),
        ) { Text("Use this version") }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            TextButton(onClick = onSearch) { Text("Search instead", color = colors.accentText) }
            TextButton(onClick = onRemove) { Text("Remove from batch", color = colors.accentText) }
        }
    }
}

@Composable
private fun VersionRow(match: CardMatch, selected: Boolean, onClick: () -> Unit) {
    val colors = SlablessTheme.colors
    val card = match.card
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = colors.background,
        border = BorderStroke(if (selected) 2.dp else 1.dp, if (selected) colors.accent else colors.border),
        modifier = Modifier.fillMaxWidth().selectable(selected = selected, role = Role.RadioButton, onClick = onClick),
    ) {
        Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
            CardThumb(card.smallPicture, Modifier.width(44.dp))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(card.setName, style = MaterialTheme.typography.titleSmall, color = colors.text, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(
                    listOfNotNull(card.setCode?.let { "Code $it" }, card.rarity).joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall, color = colors.mutedText,
                )
            }
            Spacer(Modifier.width(8.dp))
            val price = matchPriceText(match)
            Text(price ?: "No price", style = MaterialTheme.typography.labelLarge, color = if (price != null) colors.text else colors.mutedText)
            if (selected) {
                Spacer(Modifier.width(8.dp))
                Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = colors.accent, modifier = Modifier.size(22.dp))
            }
        }
    }
}

/** A recognised card in the tray: remove it, or one of its copies. */
@Composable
fun TrayItemContent(entry: BatchEntry, onRemove: () -> Unit, onRemoveOne: () -> Unit, modifier: Modifier = Modifier) {
    val colors = SlablessTheme.colors
    Column(
        modifier.padding(horizontal = 20.dp).padding(bottom = 16.dp).navigationBarsPadding(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            CardThumb((entry.chosen ?: entry.candidates.firstOrNull())?.card?.smallPicture, Modifier.width(48.dp))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(entry.title, style = MaterialTheme.typography.titleLarge, color = colors.text, modifier = Modifier.semantics { heading() })
                Text(
                    listOfNotNull(entry.chosen?.card?.setName, entry.displayNumber, if (entry.quantity > 1) "${entry.quantity} copies" else null)
                        .joinToString(" · "),
                    style = MaterialTheme.typography.bodyMedium, color = colors.mutedText,
                )
            }
        }
        Text(
            "Quantity, condition, variant and price paid are set on the review screen.",
            style = MaterialTheme.typography.bodyMedium, color = colors.mutedText,
        )
        if (entry.quantity > 1) {
            OutlinedButton(
                shape = ControlShape,
                onClick = onRemoveOne,
                border = BorderStroke(1.dp, colors.mutedText),
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            ) { Text("Remove one copy", color = colors.text) }
        }
        OutlinedButton(
            shape = ControlShape,
            onClick = onRemove,
            border = BorderStroke(1.dp, colors.mutedText),
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
        ) { Text(if (entry.quantity > 1) "Remove all ${entry.quantity}" else "Remove from batch", color = colors.text) }
    }
}

@Composable
fun CardThumb(url: String?, modifier: Modifier = Modifier) {
    CardPicture(url, RoundedCornerShape(5.dp), modifier.aspectRatio(63f / 88f))
}

/** A candidate's usual-variant price: Cardmarket EUR if known, else TCGplayer USD. */
fun matchPriceText(match: CardMatch): String? =
    match.defaultVariant?.let(::variantPriceText)
        ?: match.cardmarketEurCents?.let { formatMoney(it, "EUR") }
        ?: match.tcgplayerUsdCents?.let { formatMoney(it, "USD") }

/** "Worth about €4.90", or null when nothing in the batch has a Cardmarket price yet. */
fun worthText(eurCents: Long): String? = if (eurCents > 0) "Worth about ${formatMoney(eurCents, "EUR")}" else null

fun cardsText(n: Int) = if (n == 1) "1 card" else "$n cards"

/** Small bold "×2" badge. */
@Composable
fun QuantityBadge(quantity: Int) {
    val colors = SlablessTheme.colors
    Text(
        "×$quantity",
        style = MaterialTheme.typography.labelMedium,
        fontWeight = FontWeight.Bold,
        color = colors.onPrimary,
        modifier = Modifier.background(colors.primary, RoundedCornerShape(6.dp)).padding(horizontal = 6.dp, vertical = 1.dp),
    )
}

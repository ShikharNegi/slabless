package app.slabless.ui.scan

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.slabless.data.cards.CardMatch
import app.slabless.data.cards.CollectorNumberFormat
import app.slabless.data.db.entity.CardCondition
import app.slabless.data.db.entity.CardVariantEntity
import app.slabless.ui.binders.BinderSlot
import app.slabless.theme.SlablessTheme
import app.slabless.ui.components.CardShape
import app.slabless.ui.components.formatMoney
import coil3.compose.AsyncImage
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue

/**
 * Pick the right card and enter its details on one screen. The best match is selected up
 * front; the Add button is pinned to the bottom (and rides above the keyboard).
 */
@Composable
fun MatchPicker(
    title: String,
    subtitle: String?,
    matches: List<CardMatch>,
    onAdd: (CardMatch, variantId: String?, quantity: Int, condition: CardCondition, purchasePriceCents: Long?, binderId: Long?) -> Unit,
    modifier: Modifier = Modifier,
    binderSlot: BinderSlot? = null,
    footer: @Composable () -> Unit = {},
) {
    val colors = SlablessTheme.colors
    // Keyed by the match list so a new scan starts fresh.
    val key = matches.map { it.card.id }
    var selectedId by rememberSaveable(key) { mutableStateOf(matches.firstOrNull()?.card?.id) }
    val details = rememberAddDetails(key)
    val selected = matches.firstOrNull { it.card.id == selectedId }
    // Variant choice resets to the plain variant whenever a different card is selected.
    var variantId by rememberSaveable(key, selectedId) { mutableStateOf(selected?.defaultVariant?.variantId) }

    Column(modifier.fillMaxSize().imePadding()) {
        LazyColumn(
            modifier = Modifier.weight(1f).selectableGroup(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item {
                Text(
                    title, style = MaterialTheme.typography.titleLarge, color = colors.text,
                    modifier = Modifier.semantics { heading() },
                )
                if (subtitle != null) {
                    Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = colors.mutedText)
                }
                if (matches.size > 1) {
                    Text("Tap the one that matches your card.", style = MaterialTheme.typography.bodyMedium, color = colors.mutedText)
                }
            }
            items(matches, key = { it.card.id }) { match ->
                MatchRow(
                    match = match,
                    selected = match.card.id == selectedId,
                    showSelection = matches.size > 1,
                    onClick = { selectedId = match.card.id },
                )
            }
            item {
                Text(
                    "Your copy", style = MaterialTheme.typography.titleMedium, color = colors.text,
                    modifier = Modifier.padding(top = 8.dp).semantics { heading() },
                )
            }
            if (selected != null && selected.variants.size > 1) {
                item { VariantSelector(selected.variants, variantId, onSelect = { variantId = it }) }
            }
            item { AddDetailsForm(details, binderSlot = binderSlot) }
            item { footer() }
        }
        HorizontalDivider(color = colors.border)
        Surface(color = colors.surface) {
            Button(
                onClick = { selected?.let { onAdd(it, variantId, details.quantity, details.condition, details.purchasePriceCents, details.binderId) } },
                enabled = selected != null && !details.priceError,
                modifier = Modifier.fillMaxWidth().padding(16.dp).heightIn(min = 52.dp),
                colors = ButtonDefaults.buttonColors(containerColor = colors.primary, contentColor = colors.onPrimary),
            ) {
                Icon(Icons.Filled.Add, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text(
                    if (details.quantity > 1) "Add ${details.quantity} to collection" else "Add to collection",
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun MatchRow(match: CardMatch, selected: Boolean, showSelection: Boolean, onClick: () -> Unit) {
    val colors = SlablessTheme.colors
    val card = match.card
    val highlighted = selected && showSelection
    Surface(
        shape = CardShape,
        color = colors.surface,
        border = BorderStroke(if (highlighted) 2.dp else 1.dp, if (highlighted) colors.accent else colors.border),
        modifier = Modifier
            .fillMaxWidth()
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick),
    ) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            val thumb = Modifier.width(64.dp).aspectRatio(63f / 88f).clip(RoundedCornerShape(6.dp))
            if (card.imageSmallUrl != null) {
                AsyncImage(card.imageSmallUrl, contentDescription = null, contentScale = ContentScale.Crop, modifier = thumb)
            } else {
                Box(thumb.background(colors.border))
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(card.name, style = MaterialTheme.typography.titleMedium, color = colors.text, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(
                    listOfNotNull(card.setName, card.setCode).joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall, color = colors.mutedText,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                Text(
                    listOfNotNull(CollectorNumberFormat.display(card.number, card.setPrintedTotal), card.rarity).joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall, color = colors.mutedText,
                )
                Spacer(Modifier.height(2.dp))
                PriceLine(match)
            }
            if (highlighted) {
                Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = colors.accent, modifier = Modifier.size(24.dp))
            }
        }
    }
}

/**
 * Printing variants as a radio list (labels can be long, e.g. "Reverse holo · Cosmos
 * pattern"), each with its own price, since they can differ a lot.
 */
@Composable
fun VariantSelector(variants: List<CardVariantEntity>, selectedId: String?, onSelect: (String) -> Unit) {
    val colors = SlablessTheme.colors
    Column(Modifier.selectableGroup()) {
        Text("Variant", style = MaterialTheme.typography.bodyLarge, color = colors.text)
        variants.forEach { v ->
            val selected = v.variantId == selectedId
            Row(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .selectable(selected = selected, role = Role.RadioButton, onClick = { onSelect(v.variantId) }),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RadioButton(
                    selected = selected,
                    onClick = null, // the whole row is clickable
                    colors = RadioButtonDefaults.colors(selectedColor = colors.accent, unselectedColor = colors.mutedText),
                )
                Spacer(Modifier.width(8.dp))
                Text(v.label, style = MaterialTheme.typography.bodyMedium, color = colors.text, modifier = Modifier.weight(1f))
                Text(
                    variantPriceText(v) ?: "No price",
                    style = MaterialTheme.typography.labelLarge,
                    color = if (variantPriceText(v) != null) colors.accentText else colors.mutedText,
                )
            }
        }
    }
}

fun variantPriceText(v: CardVariantEntity): String? = when {
    v.cardmarketEurCents != null -> formatMoney(v.cardmarketEurCents, "EUR")
    v.tcgplayerUsdCents != null -> formatMoney(v.tcgplayerUsdCents, "USD")
    else -> null
}

@Composable
fun PriceLine(match: CardMatch) {
    val colors = SlablessTheme.colors
    val (text, color) = when {
        match.cardmarketEurCents != null ->
            "${formatMoney(match.cardmarketEurCents, "EUR")} · Cardmarket" to colors.accentText
        match.tcgplayerUsdCents != null ->
            "${formatMoney(match.tcgplayerUsdCents, "USD")} · TCGplayer" to colors.accentText
        else -> "No price available" to colors.mutedText
    }
    Text(text, style = MaterialTheme.typography.labelLarge, color = color)
}

package app.slabless.ui.scan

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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.slabless.data.cards.CardMatch
import app.slabless.data.cards.CollectorNumberFormat
import app.slabless.theme.SlablessTheme
import app.slabless.ui.components.SlablessCard
import app.slabless.ui.components.formatMoney
import coil3.compose.AsyncImage

/** List of candidate cards; tapping one starts "add to collection". */
@Composable
fun MatchesList(
    title: String,
    subtitle: String?,
    matches: List<CardMatch>,
    onPick: (CardMatch) -> Unit,
    modifier: Modifier = Modifier,
    footer: @Composable () -> Unit = {},
) {
    val colors = SlablessTheme.colors
    LazyColumn(
        modifier = modifier.fillMaxSize(),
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
        }
        items(matches, key = { it.card.id }) { match -> MatchRow(match, onClick = { onPick(match) }) }
        item { footer() }
    }
}

@Composable
private fun MatchRow(match: CardMatch, onClick: () -> Unit) {
    val colors = SlablessTheme.colors
    val card = match.card
    SlablessCard(Modifier.fillMaxWidth(), onClick = onClick) {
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
        }
    }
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

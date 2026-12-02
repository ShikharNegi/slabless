package app.slabless.ui.sets

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.slabless.data.sets.SetProgressRow
import app.slabless.theme.SlablessTheme
import app.slabless.theme.mono
import app.slabless.ui.components.formatMoney
import java.time.LocalDate
import java.time.format.DateTimeFormatter

/** "34 / 197" for a set with a printed total, else "6 cards". */
fun SetProgressRow.countText(): String = if (hasTotal) "$owned / $printedTotal" else "$owned ${if (owned == 1) "card" else "cards"}"

/** "17%", "Complete", or "no printed total" (promos). */
fun SetProgressRow.percentText(): String = when {
    complete -> "Complete"
    hasTotal -> "$percent%"
    else -> "no printed total"
}

/** "+2 above 197": numbers owned outside the printed total; "" when none. */
fun SetProgressRow.extraText(): String = if (extra > 0 && hasTotal) "+$extra above $printedTotal" else ""

/**
 * One set on Collection's "By set" view (approved mockup): code, name, what your cards of it are worth, a progress bar
 * (green when complete) and the count. Tap opens the set's page.
 */
@Composable
fun SetProgressRowItem(row: SetProgressRow, onClick: () -> Unit) {
    val colors = SlablessTheme.colors
    val summary = row.name + ", " + (if (row.hasTotal) "${row.owned} of ${row.printedTotal}, ${row.percentText()}" else row.countText()) +
        (if (row.extraText().isNotEmpty()) ", ${row.extraText()}" else "") +
        (if (row.valueEurCents > 0) ", worth ${formatMoney(row.valueEurCents, "EUR")}" else "")
    Column {
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable(onClickLabel = "Open the set", role = Role.Button, onClick = onClick)
                .heightIn(min = 64.dp).padding(vertical = 12.dp)
                .clearAndSetSemantics { contentDescription = summary; role = Role.Button },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier.width(48.dp).height(32.dp).clip(RoundedCornerShape(8.dp)).background(colors.surface),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    row.code ?: row.name.take(3).uppercase(), style = MaterialTheme.typography.labelMedium.mono().copy(fontWeight = FontWeight.SemiBold),
                    color = colors.mutedText, maxLines = 1, textAlign = TextAlign.Center,
                )
            }
            Column(Modifier.weight(1f).padding(start = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        row.name, style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium), color = colors.text,
                        maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
                    )
                    if (row.valueEurCents > 0) {
                        Text(
                            formatMoney(row.valueEurCents, "EUR"), style = MaterialTheme.typography.bodyMedium.mono(), color = colors.mutedText,
                            modifier = Modifier.padding(start = 8.dp),
                        )
                    }
                }
                if (row.hasTotal) ProgressBar(row.share, row.complete, 6.dp)
                Row {
                    Text(row.countText(), style = MaterialTheme.typography.bodySmall.mono(), color = colors.text)
                    Text(" · ${row.percentText()}", style = MaterialTheme.typography.bodySmall, color = colors.mutedText, modifier = Modifier.weight(1f))
                    Text(row.extraText(), style = MaterialTheme.typography.bodySmall, color = colors.mutedText)
                }
            }
        }
        HorizontalDivider(color = colors.border.copy(alpha = 0.5f))
    }
}

/** A rounded bar: the accent while collecting, the success colour once complete. */
@Composable
fun ProgressBar(share: Float, complete: Boolean, height: Dp) {
    val colors = SlablessTheme.colors
    Box(Modifier.fillMaxWidth().height(height).clip(RoundedCornerShape(height / 2)).background(colors.border)) {
        if (share > 0f) {
            Box(
                Modifier.fillMaxHeight().fillMaxWidth(share.coerceIn(0.02f, 1f)).clip(RoundedCornerShape(height / 2))
                    .background(if (complete) colors.success else colors.accent),
            )
        }
    }
}

/** "14 Mar 2026" from TCGdex's "2026-03-14"; null if it can't be read. */
fun releaseText(date: String?): String? = date?.let {
    runCatching { LocalDate.parse(it).format(DateTimeFormatter.ofPattern("d MMM yyyy")) }.getOrNull()
}

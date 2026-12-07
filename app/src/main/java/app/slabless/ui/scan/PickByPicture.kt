package app.slabless.ui.scan

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.slabless.data.batch.BatchEntry
import app.slabless.data.cards.CardMatch
import app.slabless.theme.SlablessTheme
import app.slabless.theme.mono
import app.slabless.ui.components.ControlShape

/** Which printings a filter text keeps: every word must start a word of the set's name, or be its code or number. */
object PickByPicture {
    /** More printings than this are shown as pictures (a list of 40 set names doesn't help). */
    const val GRID_FROM = 8

    fun filter(candidates: List<CardMatch>, query: String): List<CardMatch> {
        val words = query.lowercase().split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (words.isEmpty()) return candidates
        return candidates.filter { m ->
            val card = m.card
            val setWords = card.setName.lowercase().split(Regex("[^\\p{L}\\p{N}]+"))
            val code = card.setCode.orEmpty().lowercase()
            val number = card.number.lowercase()
            words.all { w ->
                setWords.any { it.startsWith(w) } || code == w || number == w || number.trimStart('0') == w.trimStart('0')
            }
        }
    }

    /** "PAL 045", or the number alone when the set has no code. */
    fun label(match: CardMatch): String = listOfNotNull(match.card.setCode, match.card.number).joinToString(" ")
}

/**
 * Pick version as pictures (mockup approved Dec 2026): no number was read and only the name fits, so every printing
 * of the name is offered; the ones something else read fits (HP, an attack) under "Closest", the rest newest first,
 * with a filter by set name, code or number. Prices come once one is chosen.
 */
@Composable
fun PickByPictureContent(
    entry: BatchEntry,
    onPick: (cardId: String) -> Unit,
    onSearch: () -> Unit,
    onRemove: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = SlablessTheme.colors
    var selected by rememberSaveable(entry.id) { mutableStateOf(entry.item.cardId) }
    var query by rememberSaveable(entry.id) { mutableStateOf("") }
    val closestCount = entry.closest ?: 0
    val closest = PickByPicture.filter(entry.candidates.take(closestCount), query)
    val rest = PickByPicture.filter(entry.candidates.drop(closestCount), query)
    Column(modifier.fillMaxHeight(0.92f).navigationBarsPadding()) {
        Column(Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                "Which ${entry.title} is it?", style = MaterialTheme.typography.titleLarge, color = colors.text,
                modifier = Modifier.semantics { heading() },
            )
            Text(
                (if (entry.reading.collectorNumber == null) "No number was read, and " else "") +
                    "${entry.candidates.size} cards have this name. Tap the one that looks like yours" +
                    (if (entry.reading.collectorNumber == null) ", or show the card's number to the camera." else "."),
                style = MaterialTheme.typography.bodyMedium, color = colors.mutedText,
            )
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text("Filter by set, code or number") },
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null, tint = colors.mutedText) },
                singleLine = true,
                shape = ControlShape,
                modifier = Modifier.fillMaxWidth(),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = colors.text, unfocusedTextColor = colors.text,
                    focusedBorderColor = colors.accent, unfocusedBorderColor = colors.border,
                    focusedPlaceholderColor = colors.mutedText, unfocusedPlaceholderColor = colors.mutedText,
                    cursorColor = colors.accent,
                ),
            )
        }
        LazyVerticalGrid(
            columns = GridCells.Fixed(3),
            modifier = Modifier.weight(1f).fillMaxWidth(),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 20.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (closest.isNotEmpty()) {
                section("Closest · fits more than the name")
                items(closest, key = { "c" + it.card.id }) { m -> PictureTile(m, m.card.id == selected) { selected = m.card.id } }
            }
            if (rest.isNotEmpty()) {
                section(if (closest.isEmpty() && query.isBlank()) "All ${rest.size} · newest first" else "Others · newest first")
                items(rest, key = { "r" + it.card.id }) { m -> PictureTile(m, m.card.id == selected) { selected = m.card.id } }
            }
            if (closest.isEmpty() && rest.isEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Text("No set matches \"$query\".", style = MaterialTheme.typography.bodyMedium, color = colors.mutedText)
                }
            }
        }
        HorizontalDivider(color = colors.border)
        Column(Modifier.padding(horizontal = 20.dp).padding(top = 10.dp, bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            val chosen = entry.candidates.firstOrNull { it.card.id == selected }
            Text(
                chosen?.let { "Chosen: ${PickByPicture.label(it)} · ${it.card.setName}" } ?: "Nothing chosen yet",
                style = MaterialTheme.typography.bodySmall, color = colors.mutedText, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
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
}

private fun LazyGridScope.section(title: String) {
    item(span = { GridItemSpan(maxLineSpan) }) {
        Text(
            title, style = MaterialTheme.typography.labelLarge, color = SlablessTheme.colors.mutedText,
            modifier = Modifier.padding(top = 4.dp).semantics { heading() },
        )
    }
}

@Composable
private fun PictureTile(match: CardMatch, selected: Boolean, onClick: () -> Unit) {
    val colors = SlablessTheme.colors
    val label = PickByPicture.label(match)
    Column(
        Modifier
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .semantics { contentDescription = "$label, ${match.card.setName}" },
    ) {
        Box {
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = Color.Transparent,
                border = BorderStroke(2.dp, if (selected) colors.accent else Color.Transparent),
            ) {
                CardThumb(match.card.smallPicture, Modifier.fillMaxWidth().padding(2.dp))
            }
            if (selected) {
                Icon(
                    Icons.Filled.CheckCircle, contentDescription = null, tint = colors.accent,
                    modifier = Modifier.align(Alignment.TopEnd).padding(6.dp).size(22.dp),
                )
            }
        }
        Text(label, style = MaterialTheme.typography.bodySmall.mono(), color = colors.text, maxLines = 1, modifier = Modifier.padding(top = 4.dp))
        Text(match.card.setName, style = MaterialTheme.typography.bodySmall, color = colors.mutedText, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

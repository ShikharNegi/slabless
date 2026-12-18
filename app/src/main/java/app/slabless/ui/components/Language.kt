package app.slabless.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.slabless.data.db.entity.CardLanguage
import app.slabless.theme.SlablessTheme
import app.slabless.theme.mono

/** The small framed "DE" beside a name or version. Nothing for English: only other languages are marked. */
@Composable
fun LanguageChip(language: CardLanguage, modifier: Modifier = Modifier) {
    val chip = language.chip ?: return
    val colors = SlablessTheme.colors
    Text(
        chip, style = MaterialTheme.typography.labelSmall.mono(), color = colors.text, maxLines = 1,
        modifier = modifier
            .border(1.dp, colors.mutedText, RoundedCornerShape(5.dp))
            .padding(horizontal = 5.dp, vertical = 1.dp)
            .semantics { contentDescription = language.label },
    )
}

/** Full-width "Language: German", opening the list of languages. */
@Composable
fun LanguageField(
    language: CardLanguage,
    onSelect: (CardLanguage) -> Unit,
    modifier: Modifier = Modifier,
    options: List<CardLanguage> = listOf(CardLanguage.ENGLISH) + CardLanguage.TRANSLATIONS,
) {
    val colors = SlablessTheme.colors
    var open by remember { mutableStateOf(false) }
    Box(modifier) {
        OutlinedButton(
            shape = ControlShape,
            onClick = { open = true },
            modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
            border = BorderStroke(1.dp, colors.mutedText),
        ) {
            Text("Language: ${language.label}", color = colors.text, modifier = Modifier.weight(1f))
            Icon(Icons.Filled.ArrowDropDown, contentDescription = null, tint = colors.text)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }, containerColor = colors.surface) {
            options.forEach { option ->
                DropdownMenuItem(text = { Text(option.label, color = colors.text) }, onClick = { open = false; onSelect(option) })
            }
        }
    }
}

package app.slabless.ui.binders

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.slabless.data.collection.BinderRepository
import app.slabless.data.db.entity.BinderColors
import app.slabless.data.db.entity.BinderEntity
import app.slabless.theme.SlablessTheme
import app.slabless.theme.toColor
import app.slabless.ui.components.ControlShape

const val UNSORTED_LABEL = "Unsorted"

/** Binder colour dot. The outline keeps it visible on any theme's background. */
@Composable
fun BinderDot(colorKey: String?, modifier: Modifier = Modifier, size: Dp = 12.dp) {
    val outline = SlablessTheme.colors.mutedText
    if (colorKey == null) {
        // Unsorted: an empty ring.
        Box(modifier.size(size).border(1.5.dp, outline, CircleShape))
    } else {
        Box(modifier.size(size).background(BinderColors.rgb(colorKey).toColor(), CircleShape).border(1.dp, outline, CircleShape))
    }
}

/** "Binder: Trade ▾" button with a menu of binders and "New binder…". */
@Composable
fun BinderDropdown(
    binders: List<BinderEntity>,
    selectedId: Long?,
    onSelect: (Long?) -> Unit,
    onNewBinder: () -> Unit,
    modifier: Modifier = Modifier,
    label: String = "Binder",
) {
    val colors = SlablessTheme.colors
    var open by rememberSaveable { mutableStateOf(false) }
    val selected = binders.firstOrNull { it.id == selectedId }
    Box(modifier) {
        OutlinedButton(
            shape = ControlShape,
            onClick = { open = true },
            modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
            border = BorderStroke(1.dp, colors.mutedText),
        ) {
            BinderDot(selected?.color)
            Spacer(Modifier.width(10.dp))
            Text("$label: ${selected?.name ?: UNSORTED_LABEL}", color = colors.text, modifier = Modifier.weight(1f))
            Icon(Icons.Filled.ArrowDropDown, contentDescription = null, tint = colors.text)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }, containerColor = colors.surface) {
            DropdownMenuItem(
                text = { Text(UNSORTED_LABEL, color = colors.text) },
                leadingIcon = { BinderDot(null) },
                trailingIcon = { if (selectedId == null) Icon(Icons.Filled.Check, contentDescription = "Selected", tint = colors.accentText) },
                onClick = { onSelect(null); open = false },
            )
            binders.forEach { b ->
                DropdownMenuItem(
                    text = { Text(b.name, color = colors.text) },
                    leadingIcon = { BinderDot(b.color) },
                    trailingIcon = { if (b.id == selectedId) Icon(Icons.Filled.Check, contentDescription = "Selected", tint = colors.accentText) },
                    onClick = { onSelect(b.id); open = false },
                )
            }
            HorizontalDivider(color = colors.border)
            DropdownMenuItem(
                text = { Text("New binder…", color = colors.accentText) },
                leadingIcon = { Icon(Icons.Filled.Add, contentDescription = null, tint = colors.accentText) },
                onClick = { open = false; onNewBinder() },
            )
        }
    }
}

/** Name + colour form for creating or editing a binder. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BinderEditSheet(
    title: String,
    initialName: String,
    initialColor: String,
    error: String?,
    onSave: (name: String, color: String) -> Unit,
    onDismiss: () -> Unit,
    onDelete: (() -> Unit)? = null,
) {
    val colors = SlablessTheme.colors
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = colors.surface) {
        BinderEditForm(title, initialName, initialColor, error, onSave, onDelete, Modifier.navigationBarsPadding())
    }
}

@Composable
fun BinderEditForm(
    title: String,
    initialName: String,
    initialColor: String,
    error: String?,
    onSave: (name: String, color: String) -> Unit,
    onDelete: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val colors = SlablessTheme.colors
    var name by rememberSaveable { mutableStateOf(initialName) }
    var color by rememberSaveable { mutableStateOf(initialColor) }
    // An error belongs to the name that was submitted; hide it once the name is edited.
    var showError by rememberSaveable(error) { mutableStateOf(true) }
    Column(modifier.padding(horizontal = 20.dp).padding(bottom = 20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text(title, style = MaterialTheme.typography.titleLarge, color = colors.text)
        OutlinedTextField(
            value = name,
            onValueChange = { if (it.length <= BinderRepository.MAX_NAME) { name = it; showError = false } },
            label = { Text("Name") },
            singleLine = true,
            isError = error != null && showError,
            supportingText = error?.takeIf { showError }?.let { { Text(it) } },
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
            modifier = Modifier.fillMaxWidth(),
        )
        Text("Colour", style = MaterialTheme.typography.bodyLarge, color = colors.text)
        FlowRow(Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            BinderColors.all.forEach { (key, rgb) ->
                val selected = key == color
                Box(
                    Modifier
                        // a 48 dp touch target (the guideline's minimum) around a 40 dp swatch
                        .size(48.dp)
                        .clip(CircleShape)
                        .selectable(selected = selected, role = Role.RadioButton, onClick = { color = key })
                        .semantics { contentDescription = "$key colour" }
                        .padding(4.dp)
                        .background(rgb.toColor(), CircleShape)
                        .border(if (selected) 3.dp else 1.dp, if (selected) colors.text else colors.mutedText, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    if (selected) {
                        // Black or white check, whichever stands out on this swatch.
                        val luminance = app.slabless.theme.ColorMath.relativeLuminance(rgb)
                        Icon(Icons.Filled.Check, contentDescription = null, tint = if (luminance > 0.4) Color.Black else Color.White)
                    }
                }
            }
        }
        Button(
            shape = ControlShape,
            onClick = { onSave(name, color) },
            enabled = name.isNotBlank(),
            modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
            colors = ButtonDefaults.buttonColors(containerColor = colors.primary, contentColor = colors.onPrimary),
        ) { Text("Save") }
        if (onDelete != null) {
            TextButton(onClick = onDelete, modifier = Modifier.heightIn(min = 48.dp)) {
                Text("Delete binder (cards move to $UNSORTED_LABEL)", color = colors.warningText)
            }
        }
    }
}

/** Readable message for a refused name. */
fun binderNameMessage(problem: app.slabless.data.collection.BinderNameProblem): String = when (problem) {
    app.slabless.data.collection.BinderNameProblem.BLANK -> "Enter a name"
    app.slabless.data.collection.BinderNameProblem.TOO_LONG -> "Use at most ${BinderRepository.MAX_NAME} characters"
    app.slabless.data.collection.BinderNameProblem.TAKEN -> "You already have a binder with this name"
}


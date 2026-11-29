package app.slabless.ui.settings

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import kotlin.math.roundToInt
import app.slabless.ui.components.ControlShape
import app.slabless.ui.components.CardShape
import app.slabless.theme.mono
import app.slabless.data.backup.ExportSizes
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.graphics.Color
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.material3.Surface
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.RadioButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Button
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.ui.Alignment
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.slabless.theme.SlablessTheme
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/**
 * Export/restore buttons. The launchers open Android's system file picker ("Save as" /
 * "Open"), which hands back a Uri; no storage permission is needed.
 */
@Composable
fun BackupSection(
    state: BackupUiState,
    backupFileName: (withPictures: Boolean) -> String,
    csvFileName: String,
    onOpenExport: () -> Unit,
    onCloseExport: () -> Unit,
    onExport: (android.net.Uri, withPictures: Boolean) -> Unit,
    onExportCsv: (android.net.Uri) -> Unit,
    onPickRestore: (android.net.Uri) -> Unit,
    onConfirmRestore: () -> Unit,
    onCancelRestore: () -> Unit,
) {
    // one "Save as" per kind, so the file gets the right type (.json, or .zip with pictures)
    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        uri?.let { onExport(it, false) }
    }
    val zipLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        uri?.let { onExport(it, true) }
    }
    val csvLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
        uri?.let(onExportCsv)
    }
    val restoreLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let(onPickRestore)
    }
    BackupSectionContent(
        state = state,
        onExport = onOpenExport,
        onExportChoice = { withPictures ->
            if (withPictures) zipLauncher.launch(backupFileName(true)) else exportLauncher.launch(backupFileName(false))
        },
        onCloseExport = onCloseExport,
        onExportCsv = { csvLauncher.launch(csvFileName) },
        // Some file managers label .json files as text or binary, so accept those too.
        onRestore = {
            restoreLauncher.launch(arrayOf("application/json", "application/zip", "text/plain", "application/octet-stream"))
        },
        onConfirmRestore = onConfirmRestore,
        onCancelRestore = onCancelRestore,
    )
}

@Composable
fun BackupSectionContent(
    state: BackupUiState,
    onExport: () -> Unit,
    onExportCsv: () -> Unit,
    onRestore: () -> Unit,
    onConfirmRestore: () -> Unit,
    onCancelRestore: () -> Unit,
    onExportChoice: (withPictures: Boolean) -> Unit = {},
    onCloseExport: () -> Unit = {},
) {
    val colors = SlablessTheme.colors
    state.exportChoice?.let { sizes -> ExportChoiceSheet(sizes, onExport = onExportChoice, onDismiss = onCloseExport) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            "Your collection is stored only on this phone. Save a backup file somewhere safe (Downloads, Google Drive…) " +
                "and restore it on a new phone or after reinstalling.",
            style = MaterialTheme.typography.bodyMedium, color = colors.text,
        )
        if (state.busy) LinearProgressIndicator(color = colors.accent, trackColor = colors.border, modifier = Modifier.fillMaxWidth())
        Column {
        DataButton("Export backup", enabled = !state.busy, onClick = onExport)
        DataButton("Restore from backup", enabled = !state.busy, onClick = onRestore)
        DataButton("Export as spreadsheet (CSV)", enabled = !state.busy, onClick = onExportCsv)
        }
        Text(
            "Android can also back Slabless up to your Google account automatically if backup is turned on in your phone's settings.",
            style = MaterialTheme.typography.bodySmall, color = colors.mutedText,
        )
    }

    state.preview?.let { preview ->
        val s = preview.summary
        val date = Instant.ofEpochMilli(s.exportedAt).atZone(ZoneId.systemDefault()).toLocalDate()
            .format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM))
        AlertDialog(
            onDismissRequest = onCancelRestore,
            containerColor = colors.surface,
            title = { Text("Replace your collection?", color = colors.text) },
            text = {
                Text(
                    "This backup from $date has ${s.distinctCards} ${if (s.distinctCards == 1) "card" else "cards"} " +
                        "(${s.totalCopies} ${if (s.totalCopies == 1) "copy" else "copies"})" +
                        (if (s.pendingScans > 0) " and ${s.pendingScans} waiting ${if (s.pendingScans == 1) "scan" else "scans"}" else "") +
                        (if (s.preGrades > 0) "; ${s.preGrades} ${if (s.preGrades == 1) "pre-grade" else "pre-grades"}" else "") +
                        (if (s.preGradesWithPictures > 0) ", ${s.preGradesWithPictures} with pictures" else "") +
                        ". Your current collection will be replaced. You can undo this right after.",
                    color = colors.text,
                )
            },
            confirmButton = { TextButton(onClick = onConfirmRestore) { Text("Replace", color = colors.warningText) } },
            dismissButton = { TextButton(onClick = onCancelRestore) { Text("Cancel", color = colors.accentText) } },
        )
    }
}

/** A plain row with an arrow, not a boxed button: three in a row read as a list, not a wall of buttons. */
@Composable
private fun DataButton(text: String, enabled: Boolean, onClick: () -> Unit) {
    val colors = SlablessTheme.colors
    Column {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 52.dp).clickable(enabled = enabled, role = Role.Button, onClick = onClick),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(text, style = MaterialTheme.typography.bodyLarge, color = if (enabled) colors.text else colors.mutedText, modifier = Modifier.weight(1f))
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = colors.mutedText)
        }
        HorizontalDivider(color = colors.border)
    }
}

/**
 * Export choice (mockup approved): the whole collection with the pre-grade pictures (a zip; the default, since only it
 * restores everything after a reinstall), or the collection alone (the small JSON file). Sizes are what's on the
 * phone now.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExportChoiceSheet(sizes: ExportSizes, onExport: (withPictures: Boolean) -> Unit, onDismiss: () -> Unit) {
    val colors = SlablessTheme.colors
    var withPictures by rememberSaveable { mutableStateOf(true) }
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = colors.surface) {
        Column(
            // scrolls on short screens, so Export and Cancel can always be reached
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, bottom = 24.dp).selectableGroup(),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Export backup", style = MaterialTheme.typography.titleLarge, color = colors.text)
                Text("One file, saved wherever you choose next.", style = MaterialTheme.typography.bodyMedium, color = colors.mutedText)
            }
            val n = sizes.preGradesWithPictures
            ExportOption(
                title = "Collection and pictures",
                size = formatSize(sizes.dataBytes + sizes.pictureBytes),
                detail = if (n > 0) {
                    "Cards, binders, prices, waiting scans and $n ${if (n == 1) "pre-grade" else "pre-grades"} with their pictures. " +
                        "Restores everything, even on a new phone."
                } else {
                    "Cards, binders, prices and waiting scans. No pre-grade pictures on this phone yet."
                },
                selected = withPictures,
                onClick = { withPictures = true },
            )
            ExportOption(
                title = "Collection only",
                size = formatSize(sizes.dataBytes),
                detail = "Everything except the pre-grade pictures. A small file to send yourself or keep many copies of.",
                selected = !withPictures,
                onClick = { withPictures = false },
            )
            if (!withPictures && n > 0) {
                Text(
                    "After a reinstall or on a new phone, pre-grades from this file come back without their pictures.",
                    style = MaterialTheme.typography.bodyMedium, color = colors.mutedText,
                )
            }
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Button(
                    onClick = { onExport(withPictures) },
                    shape = ControlShape,
                    colors = ButtonDefaults.buttonColors(containerColor = colors.primary, contentColor = colors.onPrimary),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                ) { Text("Export (${formatSize(if (withPictures) sizes.dataBytes + sizes.pictureBytes else sizes.dataBytes)})") }
                TextButton(onClick = onDismiss, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                    Text("Cancel", color = colors.mutedText)
                }
            }
        }
    }
}

@Composable
private fun ExportOption(title: String, size: String, detail: String, selected: Boolean, onClick: () -> Unit) {
    val colors = SlablessTheme.colors
    Surface(
        shape = CardShape,
        color = if (selected) colors.background else Color.Transparent,
        border = BorderStroke(if (selected) 1.5.dp else 1.dp, if (selected) colors.accent else colors.border),
        modifier = Modifier.fillMaxWidth().selectable(selected = selected, role = Role.RadioButton, onClick = onClick),
    ) {
        Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            RadioButton(
                selected = selected, onClick = null,
                colors = RadioButtonDefaults.colors(selectedColor = colors.accent, unselectedColor = colors.mutedText),
            )
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(title, style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium), color = colors.text, modifier = Modifier.weight(1f))
                    Text(size, style = MaterialTheme.typography.bodyMedium.mono(), color = colors.text)
                }
                Text(detail, style = MaterialTheme.typography.bodyMedium, color = colors.mutedText)
            }
        }
    }
}

/** "≈ 240 KB", "≈ 1.4 MB", "≈ 18 MB": a rough size, as shown on the export choice. */
fun formatSize(bytes: Long): String {
    val kb = bytes / 1024.0
    val mb = kb / 1024.0
    return when {
        mb >= 10 -> "≈ %d MB".format(mb.roundToInt())
        mb >= 1 -> "≈ %.1f MB".format(java.util.Locale.ROOT, mb)
        else -> "≈ %d KB".format(maxOf(1, kb.roundToInt()))
    }
}

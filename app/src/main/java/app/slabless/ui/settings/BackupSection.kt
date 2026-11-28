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
    backupFileName: String,
    csvFileName: String,
    onExport: (android.net.Uri) -> Unit,
    onExportCsv: (android.net.Uri) -> Unit,
    onPickRestore: (android.net.Uri) -> Unit,
    onConfirmRestore: () -> Unit,
    onCancelRestore: () -> Unit,
) {
    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        uri?.let(onExport)
    }
    val csvLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
        uri?.let(onExportCsv)
    }
    val restoreLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let(onPickRestore)
    }
    BackupSectionContent(
        state = state,
        onExport = { exportLauncher.launch(backupFileName) },
        onExportCsv = { csvLauncher.launch(csvFileName) },
        // Some file managers label .json files as text or binary, so accept those too.
        onRestore = { restoreLauncher.launch(arrayOf("application/json", "text/plain", "application/octet-stream")) },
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
) {
    val colors = SlablessTheme.colors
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

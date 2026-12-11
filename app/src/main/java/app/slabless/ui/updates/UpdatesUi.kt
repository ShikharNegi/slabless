package app.slabless.ui.updates

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import app.slabless.theme.SlablessTheme
import app.slabless.ui.components.CardShape
import app.slabless.ui.components.ControlShape

@Composable
fun UpdateBanner(onUpdate: () -> Unit, onLater: () -> Unit) {
    val colors = SlablessTheme.colors
    Surface(Modifier.fillMaxWidth(), shape = CardShape, color = colors.surface, border = BorderStroke(1.dp, colors.accent)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("Update available", style = MaterialTheme.typography.titleMedium, color = colors.text)
            Text("See what's changed and update on Google Play.", style = MaterialTheme.typography.bodyMedium, color = colors.mutedText)
            Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    shape = ControlShape, onClick = onUpdate, modifier = Modifier.heightIn(min = 48.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = colors.primary, contentColor = colors.onPrimary),
                ) { Text("Update") }
                TextButton(shape = ControlShape, onClick = onLater, modifier = Modifier.heightIn(min = 48.dp)) { Text("Later", color = colors.mutedText) }
            }
        }
    }
}

/** The app's page in the Play Store. */
fun openPlayStore(context: Context) {
    try {
        context.startActivity(Intent(Intent.ACTION_VIEW, "market://details?id=${context.packageName}".toUri()))
    } catch (e: ActivityNotFoundException) {
        // no Play Store: the banner only shows when Play said there's an update
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WhatsNewSheet(releases: List<Release>, onDismiss: () -> Unit) {
    ModalBottomSheet(
        onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = SlablessTheme.colors.surface,
    ) { WhatsNewContent(releases, onDismiss) }
}

/** The sheet's content (public so screen tests can show it without the sheet). */
@Composable
fun WhatsNewContent(releases: List<Release>, onDismiss: () -> Unit) {
    val colors = SlablessTheme.colors
    Column(Modifier.padding(start = 20.dp, end = 20.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("What's new", style = MaterialTheme.typography.titleLarge, color = colors.text, modifier = Modifier.semantics { heading() })
            releases.forEach { release ->
                Text("Version ${release.versionName}", style = MaterialTheme.typography.bodyMedium, color = colors.mutedText)
                listOf("New" to release.new, "Better" to release.better, "Fixed" to release.fixed).filter { it.second.isNotEmpty() }.forEach { (title, lines) ->
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(title, style = MaterialTheme.typography.titleSmall, color = colors.text, modifier = Modifier.semantics { heading() })
                        lines.forEach { Text(it, style = MaterialTheme.typography.bodyMedium, color = colors.text) }
                    }
                }
            }
        }
        Button(
            shape = ControlShape, onClick = onDismiss, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
            colors = ButtonDefaults.buttonColors(containerColor = colors.primary, contentColor = colors.onPrimary),
        ) { Text("Got it") }
    }
}

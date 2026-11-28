package app.slabless.ui.grades

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.slabless.data.settings.SettingsRepository
import app.slabless.theme.SlablessTheme
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import app.slabless.ui.components.ControlShape

/** Whether the app has asked (once) about notifications for background analyses. */
@HiltViewModel
class NotificationAskViewModel @Inject constructor(private val settings: SettingsRepository) : ViewModel() {
    val asked: StateFlow<Boolean?> = settings.settings.map { it.notificationsAsked }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun markAsked() {
        viewModelScope.launch { settings.setNotificationsAsked() }
    }
}

/**
 * Asked once, the first time a detailed check is chosen (that's what runs in the background), before
 * Android's own permission prompt: why the app wants to notify, and that it's only about pre-grades.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NotificationAskSheet(onAllow: () -> Unit, onNotNow: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onNotNow, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = SlablessTheme.colors.surface) {
        NotificationAskContent(onAllow, onNotNow)
    }
}

@Composable
fun NotificationAskContent(onAllow: () -> Unit, onNotNow: () -> Unit) {
    val colors = SlablessTheme.colors
    Column(Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Box(Modifier.size(52.dp).background(colors.background, RoundedCornerShape(16.dp)), contentAlignment = Alignment.Center) {
            Icon(Icons.Filled.Notifications, contentDescription = null, tint = colors.accentText, modifier = Modifier.size(28.dp))
        }
        Text(
            "Get a notification when it's ready?",
            style = MaterialTheme.typography.headlineSmall, color = colors.text, modifier = Modifier.semantics { heading() },
        )
        Text(
            "The analysis runs in the background and takes a few minutes for a detailed check. A notification tells you " +
                "when the estimate is ready, so you don't have to wait on this screen.",
            style = MaterialTheme.typography.bodyLarge, color = colors.text,
        )
        Text("Only about your own pre-grades. Nothing else, no marketing.", style = MaterialTheme.typography.bodyMedium, color = colors.mutedText)
        Button(
            shape = ControlShape,
            onClick = onAllow,
            modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(top = 6.dp),
            colors = ButtonDefaults.buttonColors(containerColor = colors.primary, contentColor = colors.onPrimary),
        ) { Text("Allow notifications", style = MaterialTheme.typography.titleMedium) }
        TextButton(onClick = onNotNow, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
            Text("Not now", color = colors.accentText, style = MaterialTheme.typography.titleSmall)
        }
        Text(
            "Android asks you to confirm next. Without notifications you'll still find results under Grades.",
            style = MaterialTheme.typography.bodySmall, color = colors.mutedText, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth(),
        )
    }
}

package app.slabless.ui.pending

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.slabless.theme.SlablessTheme
import app.slabless.ui.components.EmptyState
import app.slabless.ui.components.SlablessIcons
import app.slabless.ui.binders.BinderField
import app.slabless.ui.scan.MatchPicker
import androidx.compose.runtime.getValue

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PendingScanScreen(onClose: () -> Unit, viewModel: PendingScanViewModel = hiltViewModel()) {
    val colors = SlablessTheme.colors
    val state by viewModel.state.collectAsStateWithLifecycle()
    LaunchedEffect(state?.finished) { if (state?.finished == true) onClose() }

    Scaffold(
        containerColor = colors.background,
        contentWindowInsets = WindowInsets(0),
        topBar = {
            TopAppBar(
                windowInsets = WindowInsets(0),
                title = { Text("Choose the card") },
                navigationIcon = {
                    IconButton(onClick = onClose) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = colors.background,
                    titleContentColor = colors.text,
                    navigationIconContentColor = colors.text,
                ),
            )
        },
    ) { padding ->
        val s = state ?: return@Scaffold
        if (s.matches.isEmpty()) {
            EmptyState(SlablessIcons.Collection, "Nothing to choose", "This scan has no cached matches.", Modifier.padding(padding))
            return@Scaffold
        }
        val scan = s.scan
        MatchPicker(
            title = if (s.matches.size == 1) "Is this your card?" else "Which card is it?",
            subtitle = scan?.let {
                listOfNotNull(it.collectorNumber?.let { n -> it.printedTotal?.let { t -> "$n/$t" } ?: n }, it.nameGuess, it.language.takeIf { l -> l.chip != null }?.label)
                    .joinToString(" · ").ifBlank { null }?.let { text -> "Scanned: $text" }
            },
            matches = s.matches,
            onAdd = viewModel::add,
            modifier = Modifier.padding(padding),
            binderSlot = { selected, onSelect -> BinderField(selected, onSelect) },
            footer = {
                Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                    TextButton(onClick = viewModel::discard) { Text("None of these, discard scan", color = colors.accentText) }
                }
            },
        )
    }
}

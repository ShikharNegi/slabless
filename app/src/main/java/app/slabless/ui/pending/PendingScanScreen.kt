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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.slabless.data.cards.CardMatch
import app.slabless.theme.SlablessTheme
import app.slabless.ui.components.EmptyState
import app.slabless.ui.components.SlablessIcons
import app.slabless.ui.scan.AddToCollectionSheet
import app.slabless.ui.scan.MatchesList

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PendingScanScreen(onClose: () -> Unit, viewModel: PendingScanViewModel = hiltViewModel()) {
    val colors = SlablessTheme.colors
    val state by viewModel.state.collectAsStateWithLifecycle()
    var picked by remember { mutableStateOf<CardMatch?>(null) }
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
        MatchesList(
            title = if (s.matches.size == 1) "Is this your card?" else "Which card is it?",
            subtitle = scan?.let { listOfNotNull(it.collectorNumber?.let { n -> it.printedTotal?.let { t -> "$n/$t" } ?: n }, it.nameGuess).joinToString(" · ") },
            matches = s.matches,
            onPick = { picked = it },
            modifier = Modifier.padding(padding),
            footer = {
                Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                    TextButton(onClick = viewModel::discard) { Text("None of these, discard scan", color = colors.accentText) }
                }
            },
        )
    }
    picked?.let { match ->
        AddToCollectionSheet(
            match = match,
            onDismiss = { picked = null },
            onAdd = { qty, condition, price -> picked = null; viewModel.add(match, qty, condition, price) },
        )
    }
}

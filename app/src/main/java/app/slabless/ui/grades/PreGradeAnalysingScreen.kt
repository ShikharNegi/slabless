package app.slabless.ui.grades

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import app.slabless.data.db.entity.PreGradeStatus
import app.slabless.data.grading.PreGradeAnalysisQueue
import app.slabless.data.grading.PreGradeAnalysisText
import app.slabless.data.grading.PreGradeNotifications
import app.slabless.data.grading.PreGradeRepository
import app.slabless.grading.CardFace
import app.slabless.theme.SlablessTheme
import app.slabless.ui.components.CardShape
import app.slabless.ui.navigation.PreGradeAnalysingRoute
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.Clock
import javax.inject.Inject
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import app.slabless.ui.components.ControlShape

/** What the progress screen shows for a pre-grade analysed in the background. */
data class AnalysingUi(
    val status: PreGradeStatus,
    val done: Int,
    val total: Int,
    /** Close-ups recorded per side (front first); empty once the videos are gone. */
    val closeUpsPerSide: List<Pair<CardFace, Int>>,
    val hasBack: Boolean,
    val minutesLeft: Int?,
)

sealed interface AnalysingState {
    data object Loading : AnalysingState
    data object Missing : AnalysingState
    data class Shown(val ui: AnalysingUi) : AnalysingState
}

@HiltViewModel
class PreGradeAnalysingViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val repository: PreGradeRepository,
    private val queue: PreGradeAnalysisQueue,
    private val notifications: PreGradeNotifications,
    private val clock: Clock,
) : ViewModel() {
    val id = savedStateHandle.toRoute<PreGradeAnalysingRoute>().id

    init {
        // the result opens on this screen when it's ready: no "ready" notification meanwhile
        notifications.watching += id
    }

    /** Ticks so "about N min left" counts down between progress updates. */
    private val ticks = flow {
        while (true) {
            emit(Unit)
            delay(15_000)
        }
    }

    val state: StateFlow<AnalysingState> = combine(repository.observe(id), ticks) { row, _ -> row }.map { row ->
        val p = row?.preGrade ?: return@map AnalysingState.Missing
        val perSide = repository.pendingCloseUps(p).groupBy { it.face }.map { (face, list) -> face to list.size }.sortedBy { it.first.ordinal }
        AnalysingState.Shown(
            AnalysingUi(
                status = p.status,
                done = p.analysisDone,
                total = p.analysisTotal,
                closeUpsPerSide = perSide,
                hasBack = p.hasBack,
                minutesLeft = PreGradeAnalysisText.estimateMinutes(p.analysisStartedAt, clock.millis(), p.analysisDone, p.analysisTotal),
            ),
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AnalysingState.Loading)

    /** "Try again" after the analysis failed 3 times (its videos are kept for 2 days). */
    fun retry() {
        viewModelScope.launch {
            repository.startAnalysis(id)
            queue.enqueue(id)
        }
    }

    fun delete(onDone: () -> Unit) {
        viewModelScope.launch {
            repository.delete(id)
            onDone()
        }
    }

    override fun onCleared() {
        notifications.watching -= id
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PreGradeAnalysingScreen(
    onDone: () -> Unit,
    onResult: (Long) -> Unit,
    onDeleted: () -> Unit,
    viewModel: PreGradeAnalysingViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val colors = SlablessTheme.colors
    val shown = (state as? AnalysingState.Shown)?.ui
    // done while the user watches: straight on to the result
    LaunchedEffect(shown?.status) { if (shown?.status == PreGradeStatus.READY) onResult(viewModel.id) }
    LaunchedEffect(state) { if (state == AnalysingState.Missing) onDeleted() }
    Scaffold(
        containerColor = colors.background,
        contentWindowInsets = WindowInsets(0),
        topBar = {
            TopAppBar(
                windowInsets = WindowInsets(0),
                title = { Text("Pre-grade") },
                navigationIcon = { IconButton(onClick = onDone) { Icon(Icons.Filled.Close, contentDescription = "Close") } },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = colors.background, titleContentColor = colors.text, navigationIconContentColor = colors.text,
                ),
            )
        },
    ) { padding ->
        if (shown != null && shown.status != PreGradeStatus.READY) {
            PreGradeAnalysingContent(
                shown, Modifier.padding(padding),
                onDone = onDone, onRetry = viewModel::retry, onDelete = { viewModel.delete(onDeleted) },
            )
        } else {
            Box(Modifier.padding(padding).fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = colors.accent) }
        }
    }
}

/** Stateless content, so tests can render every state. */
@Composable
fun PreGradeAnalysingContent(
    ui: AnalysingUi,
    modifier: Modifier = Modifier,
    onDone: () -> Unit = {},
    onRetry: () -> Unit = {},
    onDelete: () -> Unit = {},
) {
    val colors = SlablessTheme.colors
    var watching by rememberSaveable { mutableStateOf(false) }
    val failed = ui.status == PreGradeStatus.FAILED
    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        if (ui.closeUpsPerSide.isNotEmpty()) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                ui.closeUpsPerSide.forEach { (face, count) ->
                    Surface(shape = CardShape, color = colors.surface, border = BorderStroke(1.dp, colors.border), modifier = Modifier.weight(1f)) {
                        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = colors.success)
                            Text("${face.label} · $count close-up${if (count == 1) "" else "s"}", style = MaterialTheme.typography.labelLarge, color = colors.text)
                        }
                    }
                }
            }
        }
        if (failed) {
            Text("Couldn't finish", style = MaterialTheme.typography.headlineSmall, color = colors.text, modifier = Modifier.semantics { heading() })
            Text(
                "The analysis was tried 3 times and didn't finish. The videos are kept on this phone for 2 days so you can try again; " +
                    "after that, the centering measured from the full-card videos is kept on its own.",
                style = MaterialTheme.typography.bodyLarge, color = colors.text,
            )
        } else {
            Text("Analysing in the background", style = MaterialTheme.typography.headlineSmall, color = colors.text, modifier = Modifier.semantics { heading() })
            Text(
                "You don't need to wait here. Scan other cards, switch apps or lock your phone: you'll get a notification when the estimate is ready.",
                style = MaterialTheme.typography.bodyLarge, color = colors.text,
            )
            Steps(ui)
        }
        Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Icon(Icons.Filled.Lock, contentDescription = null, tint = colors.mutedText, modifier = Modifier.size(18.dp))
            Text(
                if (failed) "The videos stay on this phone. Delete removes them and this pre-grade."
                else "The videos stay on this phone and are deleted as soon as the analysis is done.",
                style = MaterialTheme.typography.bodySmall, color = colors.mutedText,
            )
        }
        if (failed) {
            Button(
                shape = ControlShape,
                onClick = onRetry, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                colors = ButtonDefaults.buttonColors(containerColor = colors.primary, contentColor = colors.onPrimary),
            ) { Text("Try again", style = MaterialTheme.typography.titleMedium) }
            OutlinedButton(shape = ControlShape, onClick = onDelete, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("Delete", color = colors.accentText) }
        } else if (!watching) {
            Button(
                shape = ControlShape,
                onClick = onDone, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                colors = ButtonDefaults.buttonColors(containerColor = colors.primary, contentColor = colors.onPrimary),
            ) { Text("Done", style = MaterialTheme.typography.titleMedium) }
            TextButton(onClick = { watching = true }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                Text("Stay and watch", color = colors.accentText, style = MaterialTheme.typography.titleSmall)
            }
        } else {
            Text(
                "The result opens here as soon as it's ready.",
                style = MaterialTheme.typography.bodyMedium, color = colors.mutedText,
                modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
            )
        }
    }
}

@Composable
private fun Steps(ui: AnalysingUi) {
    val colors = SlablessTheme.colors
    val closeUpsDone = ui.done >= ui.total
    val current = if (closeUpsDone) "Working out the estimate" else "Lining up close-ups"
    Surface(shape = CardShape, color = colors.surface, border = BorderStroke(1.dp, colors.border), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(current, style = MaterialTheme.typography.titleSmall, color = colors.text, modifier = Modifier.weight(1f))
                ui.minutesLeft?.let { Text(PreGradeAnalysisText.minutesLeft(it), style = MaterialTheme.typography.bodySmall, color = colors.mutedText) }
            }
            LinearProgressIndicator(
                progress = { if (ui.total == 0) 0f else ui.done.toFloat() / ui.total },
                modifier = Modifier.fillMaxWidth(),
                color = colors.accent, trackColor = colors.border,
            )
            Column(Modifier.semantics { liveRegion = LiveRegionMode.Polite }, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Step(StepState.DONE, "Card found, centering measured" + if (ui.hasBack) " (both sides)" else "")
                Step(if (closeUpsDone) StepState.DONE else StepState.RUNNING, "Close-ups lined up: ${ui.done} of ${ui.total}")
                Step(if (closeUpsDone) StepState.DONE else if (ui.done > 0) StepState.RUNNING else StepState.WAITING, "Corners, edges and surface")
                Step(if (closeUpsDone) StepState.RUNNING else StepState.WAITING, "Estimate")
            }
        }
    }
}

private enum class StepState { DONE, RUNNING, WAITING }

@Composable
private fun Step(state: StepState, text: String) {
    val colors = SlablessTheme.colors
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(Modifier.size(20.dp), contentAlignment = Alignment.Center) {
            when (state) {
                StepState.DONE -> Icon(Icons.Filled.CheckCircle, contentDescription = "Done", tint = colors.success, modifier = Modifier.size(20.dp))
                StepState.RUNNING -> CircularProgressIndicator(Modifier.size(16.dp), color = colors.accent, strokeWidth = 2.5.dp, trackColor = colors.border)
                StepState.WAITING -> Box(Modifier.size(14.dp).border(2.dp, colors.mutedText, CircleShape))
            }
        }
        Text(
            text, style = MaterialTheme.typography.bodyMedium,
            color = if (state == StepState.WAITING) colors.mutedText else colors.text,
        )
    }
}

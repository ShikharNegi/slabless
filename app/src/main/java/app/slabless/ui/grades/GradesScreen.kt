package app.slabless.ui.grades

import androidx.compose.foundation.background
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.material3.TextButton
import androidx.compose.ui.semantics.contentDescription
import app.slabless.data.db.entity.PreGradeStatus
import app.slabless.data.grading.PreGradeAnalysisQueue
import app.slabless.data.grading.PreGradeAnalysisText
import app.slabless.ui.components.CardShape
import java.time.Clock
import kotlinx.coroutines.launch
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.OutlinedButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import app.slabless.data.grading.PreGradeRepository
import app.slabless.data.grading.backCentering
import app.slabless.data.grading.frontCentering
import app.slabless.grading.CardFace
import app.slabless.data.grading.edgesUnclear
import app.slabless.theme.SlablessTheme
import app.slabless.ui.components.EmptyState
import app.slabless.ui.components.SlablessCard
import androidx.compose.ui.text.font.FontWeight
import app.slabless.ui.components.NewMark
import app.slabless.ui.components.GradeSlab
import app.slabless.ui.components.SlablessIcons
import dagger.hilt.android.lifecycle.HiltViewModel
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import app.slabless.ui.components.ControlShape

data class PreGradeListItem(
    val id: Long,
    val title: String,
    val createdAt: Long,
    val thumbnail: File?,
    val summary: String,
    val gradeRange: String?,
    val status: PreGradeStatus = PreGradeStatus.READY,
    /** Finished in the background and not opened yet. */
    val isNew: Boolean = false,
    /** While analysing: "Close-ups 5 of 8 · about 1 min left". */
    val progress: String? = null,
)

@HiltViewModel
class GradesViewModel @Inject constructor(
    private val repository: PreGradeRepository,
    private val queue: PreGradeAnalysisQueue,
    private val clock: Clock,
) : ViewModel() {
    /** "Try again" on an analysis that failed 3 times. */
    fun retry(id: Long) {
        viewModelScope.launch {
            repository.startAnalysis(id)
            queue.enqueue(id)
        }
    }

    fun delete(id: Long) {
        viewModelScope.launch { repository.delete(id) }
    }

    val items: StateFlow<List<PreGradeListItem>?> = repository.observeAll().map { rows ->
        rows.map { row ->
            val p = row.preGrade
            val front = p.frontCentering()
            val back = p.backCentering()
            PreGradeListItem(
                id = p.id,
                title = row.card?.name ?: "Pre-grade",
                createdAt = p.createdAt,
                thumbnail = repository.sideImage(p, back = false)?.file,
                summary = listOfNotNull(
                    front?.let { "Front ${ratioText(it.leftRightPercent)} · ${ratioText(it.topBottomPercent)}" + unclear(p, CardFace.FRONT) },
                    back?.let { "Back ${ratioText(it.leftRightPercent)} · ${ratioText(it.topBottomPercent)}" + unclear(p, CardFace.BACK) },
                ).joinToString("\n").ifBlank { "Centering not measured" } + if (p.fromPhoto) "\nPhoto check: centering only" else "",
                gradeRange = if (p.gradeLow != null && p.gradeHigh != null) {
                    if (p.gradeLow == p.gradeHigh) "${p.gradeLow}" else "${p.gradeLow}–${p.gradeHigh}"
                } else {
                    null
                },
                status = p.status,
                isNew = p.status == PreGradeStatus.READY && !p.seen,
                progress = if (p.status != PreGradeStatus.ANALYSING) null else buildString {
                    append("Close-ups ${p.analysisDone} of ${p.analysisTotal}")
                    PreGradeAnalysisText.estimateMinutes(p.analysisStartedAt, clock.millis(), p.analysisDone, p.analysisTotal)
                        ?.let { append(" · ").append(PreGradeAnalysisText.minutesLeft(it)) }
                },
            )
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
}

@Composable
fun GradesScreen(
    onNew: () -> Unit,
    onOpen: (Long) -> Unit,
    /** A pre-grade still analysing (or failed): its progress screen. */
    onOpenAnalysis: (Long) -> Unit = {},
    onPhotoCheck: () -> Unit = {},
    viewModel: GradesViewModel = hiltViewModel(),
) {
    val items by viewModel.items.collectAsStateWithLifecycle()
    items?.let { GradesContent(it, onNew, onOpen, onOpenAnalysis, viewModel::retry, viewModel::delete, onPhotoCheck) }
}

@Composable
fun GradesContent(
    items: List<PreGradeListItem>,
    onNew: () -> Unit,
    onOpen: (Long) -> Unit,
    onOpenAnalysis: (Long) -> Unit = {},
    onRetry: (Long) -> Unit = {},
    onDelete: (Long) -> Unit = {},
    onPhotoCheck: () -> Unit = {},
) {
    val colors = SlablessTheme.colors
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Text("Pre-grades", style = MaterialTheme.typography.headlineSmall, color = colors.text, modifier = Modifier.semantics { heading() })
            Text(
                "Record a short video of a card to estimate its centering and condition. Estimates only, never an official grade.",
                style = MaterialTheme.typography.bodyMedium, color = colors.mutedText,
            )
        }
        item {
            Button(
                shape = ControlShape,
                onClick = onNew,
                modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                colors = ButtonDefaults.buttonColors(containerColor = colors.primary, contentColor = colors.onPrimary),
            ) {
                Icon(Icons.Filled.Add, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text("New pre-grade")
            }
        }
        item {
            OutlinedButton(
                shape = ControlShape,
                onClick = onPhotoCheck,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                border = BorderStroke(1.dp, colors.border),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = colors.text),
            ) { Text("Check a photo instead") }
        }
        if (items.isEmpty()) {
            item { EmptyState(SlablessIcons.Grade, "No pre-grades yet", "Your results will appear here.", Modifier.heightIn(max = 320.dp)) }
        }
        items(items, key = { it.id }) { item ->
            when (item.status) {
                PreGradeStatus.READY -> GradeRow(item, onClick = { onOpen(item.id) })
                PreGradeStatus.ANALYSING -> AnalysingRow(item, onClick = { onOpenAnalysis(item.id) })
                PreGradeStatus.FAILED -> FailedRow(onClick = { onOpenAnalysis(item.id) }, onRetry = { onRetry(item.id) }, onDelete = { onDelete(item.id) })
            }
        }
    }
}

@Composable
private fun GradeRow(item: PreGradeListItem, onClick: () -> Unit) {
    val colors = SlablessTheme.colors
    SlablessCard(Modifier.fillMaxWidth(), onClick = onClick) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            val thumb = Modifier.width(52.dp).aspectRatio(63f / 88f).clip(RoundedCornerShape(5.dp))
            if (item.thumbnail != null) {
                coil3.compose.AsyncImage(item.thumbnail, contentDescription = null, contentScale = ContentScale.Crop, modifier = thumb)
            } else {
                Box(thumb.background(colors.border))
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(item.title, style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium), color = colors.text)
                    if (item.isNew) NewBadge()
                }
                Text(
                    Instant.ofEpochMilli(item.createdAt).atZone(ZoneId.systemDefault()).toLocalDate().format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)),
                    style = MaterialTheme.typography.bodySmall, color = colors.mutedText,
                )
                Text(item.summary, style = MaterialTheme.typography.bodySmall, color = colors.mutedText)
            }
            item.gradeRange?.let {
                Spacer(Modifier.width(12.dp))
                GradeSlab(it)
            }
        }
    }
}

/** "New": a result that finished in the background and hasn't been opened yet. */
@Composable
private fun NewBadge() = NewMark(Modifier.semantics { contentDescription = "New result" })

@Composable
private fun AnalysingRow(item: PreGradeListItem, onClick: () -> Unit) {
    val colors = SlablessTheme.colors
    SlablessCard(Modifier.fillMaxWidth(), onClick = onClick) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.width(52.dp).aspectRatio(63f / 88f).clip(RoundedCornerShape(5.dp)).background(colors.border), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(Modifier.size(22.dp), color = colors.accent, strokeWidth = 2.5.dp)
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("Analysing…", style = MaterialTheme.typography.titleMedium, color = colors.text)
                Text(
                    Instant.ofEpochMilli(item.createdAt).atZone(ZoneId.systemDefault())
                        .format(DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT)),
                    style = MaterialTheme.typography.bodySmall, color = colors.mutedText,
                )
                item.progress?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = colors.text) }
            }
        }
    }
}

@Composable
private fun FailedRow(onClick: () -> Unit, onRetry: () -> Unit, onDelete: () -> Unit) {
    val colors = SlablessTheme.colors
    Surface(onClick = onClick, shape = CardShape, color = colors.surface, border = BorderStroke(1.dp, colors.warning), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Filled.Warning, contentDescription = null, tint = colors.warning)
                Text("Couldn't finish", style = MaterialTheme.typography.titleMedium, color = colors.text)
            }
            Text(
                "Tried 3 times. The videos are kept for 2 days so you can try again.",
                style = MaterialTheme.typography.bodySmall, color = colors.text,
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = onDelete, modifier = Modifier.heightIn(min = 48.dp)) { Text("Delete", color = colors.accentText) }
                TextButton(onClick = onRetry, modifier = Modifier.heightIn(min = 48.dp)) { Text("Try again", color = colors.accentText) }
            }
        }
    }
}

/** Marks a side whose centering isn't counted because its edges were unclear against the surface. */
private fun unclear(p: app.slabless.data.db.entity.PreGradeEntity, face: CardFace) =
    if (p.edgesUnclear(face) != null) " (edges unclear)" else ""

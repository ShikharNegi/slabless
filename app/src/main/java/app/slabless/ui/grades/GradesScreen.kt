package app.slabless.ui.grades

import androidx.compose.foundation.background
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.material3.TextButton
import androidx.compose.ui.semantics.contentDescription
import app.slabless.data.db.entity.PreGradeStatus
import app.slabless.data.cards.CollectorNumberFormat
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
import app.slabless.data.grading.frontCenteringGraded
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
import app.slabless.ui.components.LocalBottomBarSpace
import app.slabless.theme.mono
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.layout.widthIn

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
    /** The kind of check, under the date on its tile: "Detailed check", "Quick check", "Photo · centering only". */
    val kind: String = "",
    /** What Grades search looks in ([GradeSearch]): card, set, number, grade, date, kind of check, reasons. */
    val searchText: String = "",
    /** The user has to say which card it is. */
    val needsCard: Boolean = false,
)

/** The date as the list shows it. */
internal fun listDate(createdAt: Long): String =
    Instant.ofEpochMilli(createdAt).atZone(ZoneId.systemDefault()).toLocalDate().format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM))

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
            val front = p.frontCenteringGraded()
            val back = p.backCentering()
            val card = row.card
            val range = if (p.gradeLow != null && p.gradeHigh != null) {
                if (p.gradeLow == p.gradeHigh) "${p.gradeLow}" else "${p.gradeLow}–${p.gradeHigh}"
            } else {
                null
            }
            val reasons = if (p.status == PreGradeStatus.READY) repository.estimate(p)?.reasons?.map { it.text }.orEmpty() else emptyList()
            PreGradeListItem(
                id = p.id,
                title = row.card?.name ?: "Pre-grade",
                createdAt = p.createdAt,
                thumbnail = repository.sideImage(p, back = false)?.file,
                summary = listOfNotNull(
                    front?.let { "Front ${ratioText(it.leftRightPercent)} · ${ratioText(it.topBottomPercent)}" + unclear(p, CardFace.FRONT) },
                    back?.let { "Back ${ratioText(it.leftRightPercent)} · ${ratioText(it.topBottomPercent)}" + unclear(p, CardFace.BACK) },
                ).joinToString("\n").ifBlank { "Centering not measured" } + if (p.fromPhoto) "\nPhoto check: centering only" else "",
                gradeRange = range,
                kind = when {
                    p.fromPhoto -> "Photo · centering only"
                    p.closeUps != null -> "Detailed check"
                    else -> "Quick check"
                },
                status = p.status,
                isNew = p.status == PreGradeStatus.READY && !p.seen,
                needsCard = p.status == PreGradeStatus.READY && p.linkStatus?.needsCard == true,
                progress = if (p.status != PreGradeStatus.ANALYSING) null else buildString {
                    append("Close-ups ${p.analysisDone} of ${p.analysisTotal}")
                    PreGradeAnalysisText.estimateMinutes(p.analysisStartedAt, clock.millis(), p.analysisDone, p.analysisTotal)
                        ?.let { append(" · ").append(PreGradeAnalysisText.minutesLeft(it)) }
                },
                searchText = GradeSearch.haystack(
                    card?.name, card?.setName, card?.setCode,
                    card?.let { CollectorNumberFormat.display(it.number, it.setPrintedTotal) },
                    card?.number?.let(GradeSearch::numberWithoutZeros),
                    range, listDate(p.createdAt),
                    when {
                        p.fromPhoto -> "photo check"
                        p.closeUps != null -> "detailed check"
                        else -> "quick check"
                    },
                    *reasons.toTypedArray(),
                ),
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun GradesContent(
    items: List<PreGradeListItem>,
    onNew: () -> Unit,
    onOpen: (Long) -> Unit,
    onOpenAnalysis: (Long) -> Unit = {},
    onRetry: (Long) -> Unit = {},
    onDelete: (Long) -> Unit = {},
    onPhotoCheck: () -> Unit = {},
    /** For tests and screenshots. */
    initialQuery: String = "",
) {
    val colors = SlablessTheme.colors
    var query by rememberSaveable { mutableStateOf(initialQuery) }
    val shown = remember(items, query) { GradeSearch.filter(items, query) }
    val focus = LocalFocusManager.current
    // Two pre-grades a row (approved mockup, Dec 2026): your picture of the card with its estimate in the corner.
    val latestReady = items.firstOrNull { it.status == PreGradeStatus.READY && it.gradeRange != null }?.id
    LazyVerticalGrid(
        columns = GridCells.Fixed(2),
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, top = 16.dp, end = 16.dp, bottom = 16.dp + LocalBottomBarSpace.current),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            Column {
                Text("Pre-grades", style = MaterialTheme.typography.headlineSmall, color = colors.text, modifier = Modifier.semantics { heading() })
                Text(
                    "Estimates only, never an official grade.",
                    style = MaterialTheme.typography.bodyMedium, color = colors.mutedText,
                )
            }
        }
        item(span = { GridItemSpan(maxLineSpan) }) {
            // side by side; under each other at the largest text sizes
            FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(
                    shape = ControlShape,
                    onClick = onNew,
                    modifier = Modifier.weight(1f).widthIn(min = 150.dp).heightIn(min = 48.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = colors.primary, contentColor = colors.onPrimary),
                ) {
                    Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("New pre-grade")
                }
                OutlinedButton(
                    shape = ControlShape,
                    onClick = onPhotoCheck,
                    modifier = Modifier.weight(1f).widthIn(min = 150.dp).heightIn(min = 48.dp),
                    border = BorderStroke(1.dp, colors.border),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = colors.text),
                ) { Text("Check a photo") }
            }
        }
        if (items.isEmpty()) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                EmptyState(SlablessIcons.Grade, "No pre-grades yet", "Your results will appear here.", Modifier.heightIn(max = 320.dp))
            }
        }
        // Grades search (approved mockup): filters as you type, on the phone; shown once the list is long enough
        if (items.size >= GradeSearch.SHOW_FROM || query.isNotEmpty()) {
            item(key = "search", span = { GridItemSpan(maxLineSpan) }) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    singleLine = true,
                    placeholder = { Text("Search by card, set, number, grade or problem") },
                    leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                    trailingIcon = {
                        if (query.isNotEmpty()) {
                            IconButton(onClick = { query = "" }) { Icon(Icons.Filled.Clear, contentDescription = "Clear search") }
                        }
                    },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }),
                    shape = ControlShape,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = colors.text, unfocusedTextColor = colors.text,
                        focusedContainerColor = colors.surface, unfocusedContainerColor = colors.surface,
                        focusedBorderColor = colors.mutedText, unfocusedBorderColor = colors.border,
                        focusedLeadingIconColor = colors.text, unfocusedLeadingIconColor = colors.text,
                        focusedTrailingIconColor = colors.mutedText, unfocusedTrailingIconColor = colors.mutedText,
                        focusedPlaceholderColor = colors.mutedText, unfocusedPlaceholderColor = colors.mutedText,
                        cursorColor = colors.text,
                    ),
                    modifier = Modifier.fillMaxWidth().semantics { contentDescription = "Search your pre-grades" },
                )
            }
            if (query.isNotBlank()) {
                item(key = "count", span = { GridItemSpan(maxLineSpan) }) {
                    Text(
                        "${shown.size} of ${items.size} pre-grades",
                        style = MaterialTheme.typography.bodyMedium, color = colors.mutedText,
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    )
                }
                if (shown.isEmpty()) {
                    item(key = "none", span = { GridItemSpan(maxLineSpan) }) {
                        Column(Modifier.fillMaxWidth().padding(vertical = 24.dp, horizontal = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("No pre-grades match “${query.trim()}”", style = MaterialTheme.typography.titleSmall, color = colors.text, textAlign = TextAlign.Center)
                            Text(
                                "Pre-grades not linked to a card can be found by their date or grade.",
                                style = MaterialTheme.typography.bodyMedium, color = colors.mutedText, textAlign = TextAlign.Center,
                            )
                        }
                    }
                }
            }
        }
        items(shown, key = { it.id }) { item ->
            GradeTile(
                item = item,
                latest = item.id == latestReady,
                onClick = { if (item.status == PreGradeStatus.READY) onOpen(item.id) else onOpenAnalysis(item.id) },
                onRetry = { onRetry(item.id) },
            )
        }
    }
}

/**
 * One pre-grade in the grid: the saved picture of the card (on the table it was filmed on), the estimate's slab in the
 * corner (accent frame on the latest), name with New, date and kind of check. Analysing: progress over the picture;
 * failed: faded, with Try again (Delete is on the screen it opens).
 */
@Composable
private fun GradeTile(item: PreGradeListItem, latest: Boolean, onClick: () -> Unit, onRetry: () -> Unit) {
    val colors = SlablessTheme.colors
    val failed = item.status == PreGradeStatus.FAILED
    val analysing = item.status == PreGradeStatus.ANALYSING
    SlablessCard(Modifier.fillMaxWidth(), onClick = onClick) {
        Column {
            Box(Modifier.fillMaxWidth().height(176.dp).background(PICTURE_GROUND), contentAlignment = Alignment.Center) {
                if (item.thumbnail != null) {
                    coil3.compose.AsyncImage(
                        item.thumbnail, contentDescription = null, contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize().alpha(if (failed) 0.45f else 1f),
                    )
                }
                if (analysing) {
                    Column(
                        Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.62f)),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        CircularProgressIndicator(Modifier.size(36.dp), color = Color.White, trackColor = Color.White.copy(alpha = 0.3f), strokeWidth = 4.dp)
                        Spacer(Modifier.height(8.dp))
                        Text("Analysing…", style = MaterialTheme.typography.titleSmall, color = Color.White)
                        item.progress?.let {
                            Text(
                                it.substringBefore(" · "), style = MaterialTheme.typography.bodySmall.mono(), color = Color.White,
                                textAlign = TextAlign.Center, modifier = Modifier.padding(horizontal = 8.dp),
                            )
                        }
                    }
                }
                if (item.status == PreGradeStatus.READY) {
                    item.gradeRange?.let { GradeSlab(it, Modifier.align(Alignment.BottomEnd).padding(8.dp), highlighted = latest) }
                }
            }
            Column(Modifier.padding(start = 12.dp, top = 10.dp, end = 12.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        item.title, style = MaterialTheme.typography.titleSmall, color = colors.text,
                        maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false),
                    )
                    if (item.isNew) NewBadge()
                }
                Text(listDate(item.createdAt), style = MaterialTheme.typography.bodySmall, color = colors.mutedText)
                when {
                    failed -> {
                        Text("Couldn't finish", style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold), color = colors.warningText)
                        TextButton(onClick = onRetry, contentPadding = PaddingValues(0.dp), modifier = Modifier.heightIn(min = 40.dp)) {
                            Text("Try again", color = colors.accentText)
                        }
                    }
                    analysing -> item.progress?.substringAfter(" · ", "")?.takeIf { it.isNotEmpty() }?.let {
                        Text(it, style = MaterialTheme.typography.bodySmall, color = colors.mutedText)
                    }
                    else -> {
                        Text(item.kind, style = MaterialTheme.typography.bodySmall, color = colors.mutedText, maxLines = 2)
                        if (item.needsCard) {
                            Text("Pick your card", style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold), color = colors.warningText)
                        }
                    }
                }
            }
        }
    }
}

/** Behind a tile's picture (letterboxing a picture that isn't the tile's shape): dark, like the mats cards are filmed on. */
private val PICTURE_GROUND = Color(0xFF2B2D33)

/** "New": a result that finished in the background and hasn't been opened yet. */
@Composable
private fun NewBadge() = NewMark(Modifier.semantics { contentDescription = "New result" })

/** Marks a side whose centering isn't counted because its edges were unclear against the surface. */
private fun unclear(p: app.slabless.data.db.entity.PreGradeEntity, face: CardFace) =
    if (p.edgesUnclear(face) != null) " (edges unclear)" else ""

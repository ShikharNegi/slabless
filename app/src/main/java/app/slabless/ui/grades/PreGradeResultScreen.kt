package app.slabless.ui.grades

import android.graphics.BitmapFactory
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import app.slabless.data.db.dao.PreGradeWithCard
import app.slabless.data.grading.PreGradeRepository
import app.slabless.data.grading.SideImage
import app.slabless.data.grading.backCentering
import app.slabless.data.grading.frontCentering
import app.slabless.grading.Centering
import app.slabless.theme.SlablessTheme
import app.slabless.ui.components.CardShape
import app.slabless.ui.components.EmptyState
import app.slabless.ui.components.SlablessCard
import app.slabless.ui.components.SlablessIcons
import app.slabless.ui.navigation.PreGradeResultRoute
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Everything the result screen shows for one side. */
data class SideUi(val image: SideImage?, val centering: Centering?, val bitmap: ImageBitmap? = null)

data class PreGradeResultUi(val row: PreGradeWithCard, val front: SideUi, val back: SideUi?)

sealed interface PreGradeResultState {
    data object Loading : PreGradeResultState
    data object Missing : PreGradeResultState
    data class Loaded(val ui: PreGradeResultUi) : PreGradeResultState
}

@HiltViewModel
class PreGradeResultViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val repository: PreGradeRepository,
) : ViewModel() {
    private val id = savedStateHandle.toRoute<PreGradeResultRoute>().id

    val state: StateFlow<PreGradeResultState> = repository.observe(id).map { row ->
        // Decoded once per change, off the main thread, for the corner and edge close-ups.
        suspend fun bitmap(image: SideImage?): ImageBitmap? = image?.let {
            withContext(Dispatchers.IO) { BitmapFactory.decodeFile(it.file.absolutePath)?.asImageBitmap() }
        }
        if (row == null) {
            PreGradeResultState.Missing
        } else {
            val p = row.preGrade
            PreGradeResultState.Loaded(
                PreGradeResultUi(
                    row = row,
                    front = repository.sideImage(p, back = false).let { SideUi(it, p.frontCentering(), bitmap(it)) },
                    back = if (p.hasBack) repository.sideImage(p, back = true).let { SideUi(it, p.backCentering(), bitmap(it)) } else null,
                ),
            )
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), PreGradeResultState.Loading)

    fun delete(onDone: () -> Unit) {
        viewModelScope.launch { repository.delete(id); onDone() }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PreGradeResultScreen(onClose: () -> Unit, onAdjust: (back: Boolean) -> Unit, viewModel: PreGradeResultViewModel = hiltViewModel()) {
    val colors = SlablessTheme.colors
    val state by viewModel.state.collectAsStateWithLifecycle()
    var confirmDelete by rememberSaveable { mutableStateOf(false) }
    Scaffold(
        containerColor = colors.background,
        contentWindowInsets = WindowInsets(0),
        topBar = {
            TopAppBar(
                windowInsets = WindowInsets(0),
                title = { Text("Pre-grade") },
                navigationIcon = { IconButton(onClick = onClose) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") } },
                actions = {
                    IconButton(onClick = { confirmDelete = true }) { Icon(Icons.Filled.Delete, contentDescription = "Delete pre-grade") }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = colors.background, titleContentColor = colors.text,
                    navigationIconContentColor = colors.text, actionIconContentColor = colors.text,
                ),
            )
        },
    ) { padding ->
        when (val s = state) {
            PreGradeResultState.Loading -> Unit
            PreGradeResultState.Missing -> EmptyState(SlablessIcons.Grade, "Not found", "This pre-grade was deleted.", Modifier.padding(padding))
            is PreGradeResultState.Loaded -> PreGradeResultContent(s.ui, Modifier.padding(padding), onAdjust)
        }
    }
    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            containerColor = colors.surface,
            title = { Text("Delete this pre-grade?", color = colors.text) },
            text = { Text("Its result and images are removed. Your cards are not affected.", color = colors.text) },
            confirmButton = { TextButton(onClick = { confirmDelete = false; viewModel.delete(onClose) }) { Text("Delete", color = colors.warningText) } },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel", color = colors.accentText) } },
        )
    }
}

@Composable
fun PreGradeResultContent(ui: PreGradeResultUi, modifier: Modifier = Modifier, onAdjust: (back: Boolean) -> Unit = {}) {
    val colors = SlablessTheme.colors
    val p = ui.row.preGrade
    LazyColumn(modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { EstimateWarning() }
        item {
            Text(
                ui.row.card?.name ?: "Pre-grade",
                style = MaterialTheme.typography.headlineSmall, color = colors.text, modifier = Modifier.semantics { heading() },
            )
            Text(
                Instant.ofEpochMilli(p.createdAt).atZone(ZoneId.systemDefault()).toLocalDate()
                    .format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)),
                style = MaterialTheme.typography.bodyMedium, color = colors.mutedText,
            )
        }
        item { SideSection("Front", ui.front) { onAdjust(false) } }
        ui.back?.let { item { SideSection("Back", it) { onAdjust(true) } } }
        val withPictures = listOfNotNull("Front" to ui.front, ui.back?.let { "Back" to it }).filter { it.second.bitmap != null }
        if (withPictures.isNotEmpty()) {
            item {
                Text("Corners", style = MaterialTheme.typography.titleMedium, color = colors.text, modifier = Modifier.semantics { heading() })
                Text(
                    "Close-ups from the video. A detailed check with close-ups of each quarter is coming next.",
                    style = MaterialTheme.typography.bodySmall, color = colors.mutedText,
                )
            }
            withPictures.forEach { (name, side) ->
                item {
                    SlablessCard(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("$name corners", style = MaterialTheme.typography.labelLarge, color = colors.mutedText)
                            CornerCrops(side.bitmap!!, side.image!!.margin, name)
                        }
                    }
                }
            }
            item { Text("Edges", style = MaterialTheme.typography.titleMedium, color = colors.text, modifier = Modifier.semantics { heading() }) }
            withPictures.forEach { (name, side) ->
                item {
                    SlablessCard(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("$name edges", style = MaterialTheme.typography.labelLarge, color = colors.mutedText)
                            EdgeStrips(side.bitmap!!, side.image!!.margin, name)
                        }
                    }
                }
            }
        }
    }
}

/** Shown on every pre-grade result. */
@Composable
fun EstimateWarning() {
    val colors = SlablessTheme.colors
    Surface(shape = CardShape, color = colors.surface, border = BorderStroke(1.dp, colors.warning)) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.Top) {
            Icon(Icons.Filled.Warning, contentDescription = null, tint = colors.warning)
            Spacer(Modifier.width(10.dp))
            Column {
                Text("Estimate only, not an official grade", style = MaterialTheme.typography.titleSmall, color = colors.warningText)
                Text(
                    "Measured from a phone video, so lighting and camera quality affect it. Professional grading can differ.",
                    style = MaterialTheme.typography.bodySmall, color = colors.text,
                )
            }
        }
    }
}

@Composable
private fun SideSection(title: String, side: SideUi, onAdjust: () -> Unit) {
    val colors = SlablessTheme.colors
    SlablessCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = colors.text, modifier = Modifier.semantics { heading() })
            CenteringView(side.image, side.centering, Modifier.fillMaxWidth(0.8f).align(Alignment.CenterHorizontally))
            val c = side.centering
            if (c == null) {
                Text("Centering couldn't be measured.", style = MaterialTheme.typography.bodyMedium, color = colors.mutedText)
            } else {
                Text("Centering", style = MaterialTheme.typography.labelLarge, color = colors.mutedText)
                Text(
                    "Left/right ${ratioText(c.leftRightPercent)} · Top/bottom ${ratioText(c.topBottomPercent)}",
                    style = MaterialTheme.typography.titleMedium, color = colors.text,
                )
                Text(
                    "Borders: left %.1f mm · right %.1f mm · top %.1f mm · bottom %.1f mm".format(c.leftMm, c.rightMm, c.topMm, c.bottomMm),
                    style = MaterialTheme.typography.bodySmall, color = colors.mutedText,
                )
                Text(
                    "Dashed lines: card edge. Solid lines: where the border ends.",
                    style = MaterialTheme.typography.bodySmall, color = colors.mutedText,
                )
            }
            if (side.image != null && c != null) {
                OutlinedButton(onClick = onAdjust, modifier = Modifier.heightIn(min = 48.dp)) {
                    Icon(Icons.Filled.Edit, contentDescription = null, tint = colors.accentText)
                    Spacer(Modifier.width(8.dp))
                    Text("Adjust lines", color = colors.accentText)
                }
            }
        }
    }
}

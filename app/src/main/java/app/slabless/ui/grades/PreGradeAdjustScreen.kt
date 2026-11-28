package app.slabless.ui.grades

import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import app.slabless.data.grading.PreGradeRepository
import app.slabless.data.grading.SideImage
import app.slabless.data.grading.backCentering
import app.slabless.data.grading.frontCentering
import app.slabless.grading.EdgeLine
import app.slabless.grading.EdgeLines
import app.slabless.theme.SlablessTheme
import app.slabless.ui.navigation.PreGradeAdjustRoute
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import app.slabless.ui.components.ControlShape

data class AdjustUi(
    val image: SideImage?,
    val original: EdgeLines,
    val lines: EdgeLines,
    val selected: EdgeLine,
    val saving: Boolean = false,
)

@HiltViewModel
class PreGradeAdjustViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val repository: PreGradeRepository,
) : ViewModel() {
    private val route = savedStateHandle.toRoute<PreGradeAdjustRoute>()
    val back: Boolean = route.back

    private val _state = MutableStateFlow<AdjustUi?>(null)
    val state: StateFlow<AdjustUi?> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            val p = repository.observe(route.id).first()?.preGrade ?: return@launch
            val centering = (if (back) p.backCentering() else p.frontCentering()) ?: return@launch
            val image = repository.sideImage(p, back)
            val lines = EdgeLines.of(centering, image?.margin ?: 0)
            _state.value = AdjustUi(image, lines, lines, EdgeLine.INNER_TOP)
        }
    }

    fun select(line: EdgeLine) = _state.update { it?.copy(selected = line) }

    /** Moves the selected line by [delta] picture units (10 units = 1 mm). */
    fun nudge(delta: Double) = _state.update { s -> s?.copy(lines = s.lines.moved(s.selected, s.lines[s.selected] + delta)) }

    /** Selects the line nearest to (x, y) in picture units; null when none is close enough. */
    fun pick(x: Double, y: Double, tolerance: Double): EdgeLine? {
        val line = _state.value?.lines?.nearest(x, y, tolerance) ?: return null
        select(line)
        return line
    }

    fun reset() = _state.update { it?.copy(lines = it.original) }

    fun save(onDone: () -> Unit) {
        val s = _state.value ?: return
        if (s.saving) return
        _state.value = s.copy(saving = true)
        viewModelScope.launch {
            repository.adjust(route.id, back, s.lines)
            onDone()
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PreGradeAdjustScreen(onClose: () -> Unit, viewModel: PreGradeAdjustViewModel = hiltViewModel()) {
    val colors = SlablessTheme.colors
    val state by viewModel.state.collectAsStateWithLifecycle()
    Scaffold(
        containerColor = colors.background,
        contentWindowInsets = WindowInsets(0),
        topBar = {
            TopAppBar(
                windowInsets = WindowInsets(0),
                title = { Text(if (viewModel.back) "Adjust back" else "Adjust front") },
                navigationIcon = { IconButton(onClick = onClose) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") } },
                actions = { TextButton(onClick = viewModel::reset) { Text("Reset", color = colors.accentText) } },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = colors.background, titleContentColor = colors.text,
                    navigationIconContentColor = colors.text, actionIconContentColor = colors.text,
                ),
            )
        },
    ) { padding ->
        state?.let { s ->
            AdjustContent(
                ui = s,
                onPick = viewModel::pick,
                onNudge = viewModel::nudge,
                onSave = { viewModel.save(onClose) },
                modifier = Modifier.padding(padding),
            )
        }
    }
}

@Composable
fun AdjustContent(
    ui: AdjustUi,
    onPick: (x: Double, y: Double, tolerance: Double) -> EdgeLine?,
    onNudge: (Double) -> Unit,
    onSave: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = SlablessTheme.colors
    val density = LocalDensity.current
    val lines = ui.lines
    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            "Drag the dashed lines onto the card's edges and the solid lines to where the border ends. Use the arrows for fine steps.",
            style = MaterialTheme.typography.bodyMedium, color = colors.text,
        )
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            EdgeLinesView(
                image = ui.image,
                lines = lines,
                selected = ui.selected,
                modifier = Modifier.fillMaxWidth()
                    .pointerInput(lines.margin) {
                        val unitsPerPx = lines.width / size.width
                        val tolerance = with(density) { 28.dp.toPx() } * unitsPerPx
                        var dragged: EdgeLine? = null
                        detectDragGestures(
                            onDragStart = { o -> dragged = onPick(o.x * unitsPerPx, o.y * unitsPerPx, tolerance) },
                            onDragEnd = { dragged = null },
                            onDragCancel = { dragged = null },
                        ) { change, drag ->
                            val line = dragged ?: return@detectDragGestures
                            change.consume()
                            // Moves by the finger's travel, so the finger doesn't hide the line.
                            onNudge((if (line.vertical) drag.x else drag.y) * unitsPerPx)
                        }
                    },
            )
        }
        SelectedLineRow(ui.selected, onNudge)
        val c = lines.centering()
        Text(
            "Left/right ${ratioText(c.leftRightPercent)} · Top/bottom ${ratioText(c.topBottomPercent)}",
            style = MaterialTheme.typography.titleMedium, color = colors.text,
        )
        Text(
            "Borders: left %.1f mm · right %.1f mm · top %.1f mm · bottom %.1f mm".format(c.leftMm, c.rightMm, c.topMm, c.bottomMm),
            style = MaterialTheme.typography.bodySmall, color = colors.mutedText,
        )
        Button(
            shape = ControlShape,
            onClick = onSave,
            enabled = !ui.saving,
            modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
            colors = ButtonDefaults.buttonColors(containerColor = colors.primary, contentColor = colors.onPrimary),
        ) { Text("Save") }
    }
}

@Composable
private fun SelectedLineRow(selected: EdgeLine, onNudge: (Double) -> Unit) {
    val colors = SlablessTheme.colors
    val step = 1.0 // 0.1 mm
    val iconColors = IconButtonDefaults.filledTonalIconButtonColors(containerColor = colors.surface, contentColor = colors.text)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("Selected", style = MaterialTheme.typography.labelMedium, color = colors.mutedText)
            Text(selected.label, style = MaterialTheme.typography.titleSmall, color = colors.text)
        }
        if (selected.vertical) {
            FilledTonalIconButton(onClick = { onNudge(-step) }, colors = iconColors) {
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = "Move left 0.1 mm")
            }
            Spacer(Modifier.padding(4.dp))
            FilledTonalIconButton(onClick = { onNudge(step) }, colors = iconColors) {
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = "Move right 0.1 mm")
            }
        } else {
            FilledTonalIconButton(onClick = { onNudge(-step) }, colors = iconColors) {
                Icon(Icons.Filled.KeyboardArrowUp, contentDescription = "Move up 0.1 mm")
            }
            Spacer(Modifier.padding(4.dp))
            FilledTonalIconButton(onClick = { onNudge(step) }, colors = iconColors) {
                Icon(Icons.Filled.KeyboardArrowDown, contentDescription = "Move down 0.1 mm")
            }
        }
    }
}

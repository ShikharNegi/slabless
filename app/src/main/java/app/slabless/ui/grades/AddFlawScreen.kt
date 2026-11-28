package app.slabless.ui.grades

import android.graphics.BitmapFactory
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import app.slabless.data.grading.PreGradeRepository
import app.slabless.grading.CardFace
import app.slabless.grading.CardGeometry
import app.slabless.grading.FlawPlace
import app.slabless.grading.FlawSeverity
import app.slabless.grading.FlawType
import app.slabless.grading.UserFlaw
import app.slabless.grading.UserFlawPicture
import app.slabless.grading.UserFlaws
import app.slabless.theme.SlablessTheme
import app.slabless.ui.navigation.PreGradeAddFlawRoute
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import app.slabless.ui.components.ControlShape

/** A side's saved picture and its margin (picture units of table around the card). */
class FlawPicture(val bitmap: ImageBitmap, val margin: Int)

data class AddFlawUi(
    val pictures: Map<CardFace, FlawPicture> = emptyMap(),
    val face: CardFace = CardFace.FRONT,
    /** Where the user tapped, in mm from that side's top-left corner. */
    val spot: Pair<Double, Double>? = null,
    val type: FlawType? = null,
    val severity: FlawSeverity = FlawSeverity.LIGHT,
    val saving: Boolean = false,
) {
    val flaw: UserFlaw? get() = spot?.let { (x, y) -> type?.let { UserFlaw(face, it, severity, x, y) } }
}

@HiltViewModel
class AddFlawViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val repository: PreGradeRepository,
) : ViewModel() {
    private val id = savedStateHandle.toRoute<PreGradeAddFlawRoute>().id
    private val _ui = MutableStateFlow(AddFlawUi())
    val ui: StateFlow<AddFlawUi> = _ui.asStateFlow()

    init {
        viewModelScope.launch {
            val row = repository.observe(id).first()?.preGrade ?: return@launch
            val pictures = withContext(Dispatchers.IO) {
                buildMap {
                    for (face in listOfNotNull(CardFace.FRONT, CardFace.BACK.takeIf { row.hasBack })) {
                        val image = repository.sideImage(row, back = face == CardFace.BACK) ?: continue
                        val bitmap = BitmapFactory.decodeFile(image.file.absolutePath)?.asImageBitmap() ?: continue
                        put(face, FlawPicture(bitmap, image.margin))
                    }
                }
            }
            _ui.update { it.copy(pictures = pictures, face = pictures.keys.firstOrNull() ?: CardFace.FRONT) }
        }
    }

    fun pickFace(face: CardFace) = _ui.update { it.copy(face = face, spot = null) }
    fun pickSpot(spot: Pair<Double, Double>) = _ui.update { it.copy(spot = spot) }
    fun pickType(type: FlawType) = _ui.update { it.copy(type = type) }
    fun pickSeverity(severity: FlawSeverity) = _ui.update { it.copy(severity = severity) }

    fun save(onDone: () -> Unit) {
        val flaw = _ui.value.flaw ?: return
        _ui.update { it.copy(saving = true) }
        viewModelScope.launch {
            repository.addFlaw(id, flaw)
            onDone()
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddFlawScreen(onClose: () -> Unit, viewModel: AddFlawViewModel = hiltViewModel()) {
    val colors = SlablessTheme.colors
    val ui by viewModel.ui.collectAsStateWithLifecycle()
    Scaffold(
        containerColor = colors.background,
        contentWindowInsets = WindowInsets(0),
        topBar = {
            TopAppBar(
                windowInsets = WindowInsets(0),
                title = { Text("Add a flaw") },
                navigationIcon = { IconButton(onClick = onClose) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") } },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = colors.background, titleContentColor = colors.text, navigationIconContentColor = colors.text,
                ),
            )
        },
    ) { padding ->
        AddFlawContent(
            ui, Modifier.padding(padding),
            onFace = viewModel::pickFace, onSpot = viewModel::pickSpot, onType = viewModel::pickType,
            onSeverity = viewModel::pickSeverity, onSave = { viewModel.save(onClose) },
        )
    }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun AddFlawContent(
    ui: AddFlawUi,
    modifier: Modifier = Modifier,
    onFace: (CardFace) -> Unit = {},
    onSpot: (Pair<Double, Double>) -> Unit = {},
    onType: (FlawType) -> Unit = {},
    onSeverity: (FlawSeverity) -> Unit = {},
    onSave: () -> Unit = {},
) {
    val colors = SlablessTheme.colors
    val chipColors = FilterChipDefaults.filterChipColors(
        labelColor = colors.text, selectedLabelColor = colors.onPrimary, selectedContainerColor = colors.primary,
    )
    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            "Mark a flaw the app didn't find. It counts in the estimate, labelled as added by you.",
            style = MaterialTheme.typography.bodyMedium, color = colors.text,
        )
        if (ui.pictures.size > 1) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ui.pictures.keys.forEach { face ->
                    FilterChip(selected = ui.face == face, onClick = { onFace(face) }, label = { Text(face.label) }, colors = chipColors)
                }
            }
        }
        val picture = ui.pictures[ui.face]
        if (picture == null) {
            Text("No picture was saved for this side.", style = MaterialTheme.typography.bodyMedium, color = colors.mutedText)
        } else {
            Text("1. Tap where the flaw is", style = MaterialTheme.typography.titleSmall, color = colors.text, modifier = Modifier.semantics { heading() })
            SpotPicker(picture, ui.spot, onSpot)
            ui.spot?.let { s ->
                val where = when (val p = UserFlaws.place(UserFlaw(ui.face, FlawType.SCRATCH, FlawSeverity.LIGHT, s.first, s.second))) {
                    is FlawPlace.Corner -> "the ${p.corner.label.lowercase()} corner"
                    is FlawPlace.Edge -> "the ${p.edge.label.lowercase()} edge"
                    FlawPlace.Surface -> "the surface"
                }
                Text("Counts against $where.", style = MaterialTheme.typography.bodySmall, color = colors.mutedText)
            }
        }
        Text("2. What is it?", style = MaterialTheme.typography.titleSmall, color = colors.text, modifier = Modifier.semantics { heading() })
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FlawType.entries.forEach { t ->
                FilterChip(selected = ui.type == t, onClick = { onType(t) }, label = { Text(t.label) }, colors = chipColors)
            }
        }
        Text("3. How bad?", style = MaterialTheme.typography.titleSmall, color = colors.text, modifier = Modifier.semantics { heading() })
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FlawSeverity.entries.forEach { sv ->
                FilterChip(selected = ui.severity == sv, onClick = { onSeverity(sv) }, label = { Text(sv.label) }, colors = chipColors)
            }
        }
        Text(
            "Light: only seen up close or at some angles. Clear: easy to see at a glance.",
            style = MaterialTheme.typography.bodySmall, color = colors.mutedText,
        )
        ui.flaw?.let { f ->
            Text("This holds it to ${UserFlaws.grade(f.type, f.severity)}.", style = MaterialTheme.typography.bodyMedium, color = colors.text)
        }
        Button(
            shape = ControlShape,
            onClick = onSave,
            enabled = ui.flaw != null && !ui.saving,
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            colors = ButtonDefaults.buttonColors(containerColor = colors.primary, contentColor = colors.onPrimary),
        ) { Text("Add flaw") }
    }
}

/** The side's picture; a tap marks the spot (in mm on the card), shown as a ring. */
@Composable
private fun SpotPicker(picture: FlawPicture, spot: Pair<Double, Double>?, onSpot: (Pair<Double, Double>) -> Unit) {
    val ring = SlablessTheme.colors.warning
    val unitsW = CardGeometry.WIDTH_PX + 2.0 * picture.margin
    val unitsH = CardGeometry.HEIGHT_PX + 2.0 * picture.margin
    Canvas(
        Modifier.fillMaxWidth().aspectRatio((unitsW / unitsH).toFloat())
            .semantics { contentDescription = "Card picture: tap where the flaw is" }
            .pointerInput(picture) {
                detectTapGestures { p ->
                    val k = unitsW / size.width
                    UserFlawPicture.toCardMm(p.x * k, p.y * k, picture.margin)?.let(onSpot)
                }
            },
    ) {
        drawImage(picture.bitmap, dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt()))
        spot?.let { (x, y) ->
            val k = size.width / unitsW
            val c = Offset(((picture.margin + x * CardGeometry.PX_PER_MM) * k).toFloat(), ((picture.margin + y * CardGeometry.PX_PER_MM) * k).toFloat())
            drawCircle(ring, radius = 14.dp.toPx(), center = c, style = Stroke(width = 3.dp.toPx()))
        }
    }
}

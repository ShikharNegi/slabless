package app.slabless.ui.grades

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.slabless.grading.CardFace
import app.slabless.grading.CardGeometry
import app.slabless.grading.FlawSeverity
import app.slabless.grading.FlawType
import app.slabless.grading.GradeEstimator
import app.slabless.grading.ReportContent
import app.slabless.grading.SurfaceAnswer
import app.slabless.grading.SurfaceMark
import app.slabless.grading.SurfaceResult
import app.slabless.grading.SurfaceVerdict
import app.slabless.grading.UnitRect
import app.slabless.grading.UserFlaws
import app.slabless.theme.SlablessTheme
import app.slabless.ui.components.SlablessCard
import app.slabless.ui.components.SlablessIcons
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import app.slabless.ui.components.ControlShape

/** One of the surface check's possible marks: where, the frames it showed best in, and the user's answer. */
data class SurfaceMarkUi(
    /** Shown as "1", "2"… across both sides. */
    val number: Int,
    val face: CardFace,
    /** Its index among that side's marks (how answers refer to it). */
    val index: Int,
    val mark: SurfaceMark,
    val framesChecked: Int,
    val crops: List<ImageBitmap>,
    val answer: SurfaceAnswer?,
)

/** What the surface check found: which parts of each side it checked, and the possible marks. */
class SurfaceUi(val unchecked: Map<CardFace, BooleanArray>, val marks: List<SurfaceMarkUi>) {
    val toCheck: Int get() = marks.count { it.answer == null }
    val confirmed: Int get() = marks.count { it.answer?.verdict == SurfaceVerdict.FLAW }
    fun mark(face: CardFace, index: Int) = marks.firstOrNull { it.face == face && it.index == index }
}

/**
 * The result page's Surface section (mockup approved): the side pictures with what wasn't checked
 * hatched and the possible marks numbered; one row per mark (check it, or say it isn't a flaw; once
 * answered, change or undo); and a reminder that shallow dents can be missed, with "Add a flaw".
 * Pre-grades from before the check keep the old text.
 */
@Composable
fun SurfaceSection(ui: PreGradeResultUi, grade: Int?, actions: ResultActions, modifier: Modifier = Modifier) {
    val colors = SlablessTheme.colors
    val surface = ui.surface
    Row(modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("Surface", style = MaterialTheme.typography.titleLarge, color = colors.text, modifier = Modifier.semantics { heading() })
        if (surface != null && surface.toCheck > 0) {
            Spacer(Modifier.width(10.dp))
            Surface(shape = RoundedCornerShape(13.dp), color = colors.surface, border = BorderStroke(1.dp, colors.warning)) {
                Text(
                    "${surface.toCheck} to check", style = MaterialTheme.typography.labelLarge, color = colors.warningText,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                )
            }
        }
        Spacer(Modifier.weight(1f))
        grade?.let { Text("$it", style = MaterialTheme.typography.titleLarge, color = colors.accentText) }
    }
    val sides = listOfNotNull(CardFace.FRONT to ui.front, ui.back?.let { CardFace.BACK to it })
    if (surface == null) {
        Text(
            ReportContent.surfaceSummary(checked = false, toCheck = 0, confirmed = 0, grade = grade),
            style = MaterialTheme.typography.bodyMedium, color = colors.mutedText,
        )
        AddFlawButton(actions.onAddFlaw)
        return
    }

    var checking by rememberSaveable { mutableStateOf<String?>(null) }
    SlablessCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            val withPictures = sides.filter { (face, side) -> side.bitmap != null && side.image != null && surface.unchecked[face] != null }
            val pictures: @Composable () -> Unit = {
                withPictures.forEach { (face, side) ->
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        SurfacePicture(
                            side.bitmap!!, side.image!!.margin, surface.unchecked.getValue(face),
                            surface.marks.filter { it.face == face && it.answer?.verdict != SurfaceVerdict.NOT_A_FLAW },
                            Modifier.width(104.dp).clickable(onClickLabel = "Zoom in", role = Role.Button) {
                                val m = side.image!!.margin
                                val r = CardGeometry.PX_PER_MM * 1.5
                                // the marks, ringed in the full-screen picture too (their centres, mm on the card)
                                val rings = surface.marks.filter { it.face == face && it.answer?.verdict != SurfaceVerdict.NOT_A_FLAW }.map {
                                    UnitRect(m + it.mark.xMm * CardGeometry.PX_PER_MM - r, m + it.mark.yMm * CardGeometry.PX_PER_MM - r, 2 * r, 2 * r)
                                }
                                actions.onZoom(ZoomTarget(face, rings = rings))
                            },
                        )
                        Text(face.label, style = MaterialTheme.typography.labelMedium, color = colors.mutedText)
                    }
                }
            }
            val words: @Composable () -> Unit = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    sides.forEach { (face, _) ->
                        if (surface.unchecked[face] == null) return@forEach
                        val open = surface.marks.count { it.face == face && it.answer == null }
                        val worst = (ui.userFlaws + surface.marks.filter { it.face == face }.mapNotNull { it.confirmedFlaw() })
                            .filter { it.face == face && UserFlaws.place(it) == app.slabless.grading.FlawPlace.Surface }
                            .minOfOrNull { UserFlaws.grade(it.type, it.severity) }
                        Text(
                            when {
                                open > 0 -> "${face.label} · $open possible ${if (open == 1) "mark" else "marks"}"
                                worst != null -> "${face.label} · ${minOf(worst, GradeEstimator.SURFACE_CHECKED)}"
                                else -> "${face.label} · ${GradeEstimator.SURFACE_CHECKED}, nothing found"
                            },
                            style = MaterialTheme.typography.titleSmall, color = colors.text,
                        )
                    }
                    ReportContent.surfaceCoverage(surface.unchecked.mapValues { ReportContent.checkedPercent(it.value) })?.let {
                        Text(it, style = MaterialTheme.typography.bodySmall, color = colors.text)
                    }
                    Text(
                        if (surface.toCheck > 0) ReportContent.SURFACE_POSSIBLE
                        else ReportContent.surfaceSummary(checked = true, toCheck = 0, confirmed = surface.confirmed, grade = grade),
                        style = MaterialTheme.typography.bodySmall, color = colors.text,
                    )
                }
            }
            // one picture: the words beside it (as in the mockup); two: pictures side by side, words below
            if (withPictures.size == 1) {
                Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    pictures()
                    words()
                }
            } else {
                if (withPictures.isNotEmpty()) Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) { pictures() }
                words()
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Canvas(Modifier.size(18.dp).clip(RoundedCornerShape(4.dp)).border(1.dp, colors.border, RoundedCornerShape(4.dp))) {
                    hatch(HatchColor)
                }
                Text(ReportContent.SURFACE_NOT_CHECKED, style = MaterialTheme.typography.bodySmall, color = colors.mutedText)
            }
        }
    }
    surface.marks.forEach { m ->
        MarkRow(
            m,
            onCheck = { checking = "${m.face.name}:${m.index}" },
            onNotAFlaw = { actions.onAnswer(SurfaceAnswer(m.face, m.index, SurfaceVerdict.NOT_A_FLAW)) },
            onUndo = { actions.onClearAnswer(m.face, m.index) },
        )
    }
    SlablessCard(Modifier.fillMaxWidth()) {
        Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(SlablessIcons.Lamp, contentDescription = null, tint = colors.text)
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                val none = surface.marks.isEmpty()
                Text(if (none) ReportContent.SURFACE_SELF_CHECK_TITLE else ReportContent.SURFACE_DENTS_TITLE, style = MaterialTheme.typography.titleSmall, color = colors.text)
                Text(if (none) ReportContent.SURFACE_SELF_CHECK_TEXT else ReportContent.SURFACE_DENTS_TEXT, style = MaterialTheme.typography.bodySmall, color = colors.text)
                AddFlawButton(actions.onAddFlaw)
            }
        }
    }

    checking?.let { key ->
        val (faceName, index) = key.split(":")
        val m = surface.mark(CardFace.valueOf(faceName), index.toInt())
        if (m == null) {
            checking = null
        } else {
            CheckMarkSheet(
                m, if (m.face == CardFace.FRONT) ui.front else ui.back,
                onDismiss = { checking = null },
                onAnswer = { a -> checking = null; actions.onAnswer(a) },
            )
        }
    }
}

private fun SurfaceMarkUi.confirmedFlaw() = answer?.takeIf { it.verdict == SurfaceVerdict.FLAW }?.let {
    app.slabless.grading.UserFlaw(face, it.type ?: FlawType.SCRATCH, it.severity ?: FlawSeverity.LIGHT, mark.xMm, mark.yMm, confirmed = true)
}

@Composable
private fun AddFlawButton(onClick: () -> Unit) {
    val colors = SlablessTheme.colors
    OutlinedButton(shape = ControlShape, onClick = onClick, modifier = Modifier.heightIn(min = 48.dp)) {
        Icon(Icons.Filled.Add, contentDescription = null, tint = colors.accentText)
        Spacer(Modifier.width(8.dp))
        Text("Add a flaw", color = colors.accentText)
    }
}

/** Hatching for what wasn't checked: legible over both light and dark cards. */
private val HatchColor = Color(0xFF10233A)

private fun DrawScope.hatch(color: Color) {
    drawRect(Color.White.copy(alpha = 0.25f))
    val step = 6.dp.toPx()
    var x = -size.height
    while (x < size.width) {
        drawLine(color.copy(alpha = 0.55f), Offset(x, size.height), Offset(x + size.height, 0f), strokeWidth = 1.5.dp.toPx())
        x += step
    }
}

/**
 * The side's picture (card only) with the parts that weren't checked hatched, and the possible marks
 * as numbered rings.
 */
@Composable
private fun SurfacePicture(image: ImageBitmap, margin: Int, unchecked: BooleanArray, marks: List<SurfaceMarkUi>, modifier: Modifier = Modifier) {
    val scale = image.width / (CardGeometry.WIDTH_PX + 2.0 * margin)
    val src = IntOffset((margin * scale).roundToInt(), (margin * scale).roundToInt())
    val srcSize = IntSize(
        (CardGeometry.WIDTH_PX * scale).roundToInt().coerceAtMost(image.width - src.x),
        (CardGeometry.HEIGHT_PX * scale).roundToInt().coerceAtMost(image.height - src.y),
    )
    val describe = "Card picture: " + (if (marks.isEmpty()) "no possible marks" else "possible marks ${marks.joinToString { "${it.number}" }}") +
        "; hatched parts weren't checked"
    BoxWithConstraints(modifier.aspectRatio((CardGeometry.WIDTH_MM / CardGeometry.HEIGHT_MM).toFloat()).clip(RoundedCornerShape(6.dp)).semantics { contentDescription = describe }) {
        Canvas(Modifier.matchParentSize()) {
            drawImage(image, src, srcSize, dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt()))
            val cw = size.width / SurfaceResult.GRID_W
            val ch = size.height / SurfaceResult.GRID_H
            val path = Path()
            for (y in 0 until SurfaceResult.GRID_H) {
                var x = 0
                while (x < SurfaceResult.GRID_W) {
                    if (!unchecked[y * SurfaceResult.GRID_W + x]) { x++; continue }
                    val start = x
                    while (x < SurfaceResult.GRID_W && unchecked[y * SurfaceResult.GRID_W + x]) x++
                    path.addRect(Rect(start * cw, y * ch, x * cw, (y + 1) * ch))
                }
            }
            clipPath(path) { hatch(HatchColor) }
        }
        val ring = 22.dp
        marks.forEach { m ->
            val x = maxWidth * (m.mark.xMm / CardGeometry.WIDTH_MM).toFloat() - ring / 2
            val y = maxHeight * (m.mark.yMm / CardGeometry.HEIGHT_MM).toFloat() - ring / 2
            Box(
                Modifier.offset(x, y).size(ring).background(Color.Black.copy(alpha = 0.6f), CircleShape).border(2.dp, Color(0xFFFFD54A), CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Text("${m.number}", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun MarkRow(m: SurfaceMarkUi, onCheck: () -> Unit, onNotAFlaw: () -> Unit, onUndo: () -> Unit) {
    val colors = SlablessTheme.colors
    val answer = m.answer
    val where = "${m.face.label}, ${ReportContent.surfaceWhere(m.mark)}"
    SlablessCard(Modifier.fillMaxWidth()) {
        Row(Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.Top) {
            if (answer?.verdict == SurfaceVerdict.NOT_A_FLAW || answer?.verdict == SurfaceVerdict.UNSURE) {
                Icon(Icons.Filled.Check, contentDescription = null, tint = colors.successText, modifier = Modifier.padding(top = 2.dp))
            } else {
                m.crops.firstOrNull()?.let { crop ->
                    Image(
                        crop, contentDescription = "Frame where mark ${m.number} caught the light",
                        modifier = Modifier.size(84.dp).clip(RoundedCornerShape(8.dp)), contentScale = ContentScale.Crop,
                    )
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                when (answer?.verdict) {
                    null -> {
                        Text("${m.number} · ${ReportContent.surfaceLine(m.mark)}", style = MaterialTheme.typography.titleSmall, color = colors.text)
                        Text("$where · ${ReportContent.surfaceFrames(m.mark, m.framesChecked)}", style = MaterialTheme.typography.bodySmall, color = colors.text)
                        Text("Not counted until you check it", style = MaterialTheme.typography.bodySmall, fontStyle = FontStyle.Italic, color = colors.mutedText)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                shape = ControlShape,
                                onClick = onCheck, modifier = Modifier.heightIn(min = 48.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = colors.primary, contentColor = colors.onPrimary),
                            ) { Text("Check it") }
                            OutlinedButton(shape = ControlShape, onClick = onNotAFlaw, modifier = Modifier.heightIn(min = 48.dp)) { Text("Not a flaw", color = colors.accentText) }
                        }
                    }
                    SurfaceVerdict.FLAW -> {
                        val type = answer.type ?: FlawType.SCRATCH
                        val severity = answer.severity ?: FlawSeverity.LIGHT
                        Text("${m.number} · ${type.label}, ${severity.label.lowercase()}", style = MaterialTheme.typography.titleSmall, color = colors.text)
                        Text("$where · you confirmed it", style = MaterialTheme.typography.bodySmall, color = colors.text)
                        Text("Lowers Surface to ${UserFlaws.grade(type, severity)}", style = MaterialTheme.typography.bodySmall, color = colors.warningText)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(shape = ControlShape, onClick = onCheck, modifier = Modifier.heightIn(min = 48.dp)) { Text("Change", color = colors.accentText) }
                            OutlinedButton(shape = ControlShape, onClick = onUndo, modifier = Modifier.heightIn(min = 48.dp)) { Text("Undo", color = colors.accentText) }
                        }
                    }
                    SurfaceVerdict.NOT_A_FLAW, SurfaceVerdict.UNSURE -> {
                        val unsure = answer.verdict == SurfaceVerdict.UNSURE
                        Text("${m.number} · ${if (unsure) "Not sure" else "Not a flaw"}", style = MaterialTheme.typography.titleSmall, color = colors.text)
                        Text("$where · left out of the estimate", style = MaterialTheme.typography.bodySmall, color = colors.mutedText)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (unsure) OutlinedButton(shape = ControlShape, onClick = onCheck, modifier = Modifier.heightIn(min = 48.dp)) { Text("Check again", color = colors.accentText) }
                            OutlinedButton(shape = ControlShape, onClick = onUndo, modifier = Modifier.heightIn(min = 48.dp)) { Text("Undo", color = colors.accentText) }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Checking one possible mark: the frame where it caught the light next to the glare-free picture of the
 * same spot, the frames it showed in played one after another, and the question.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CheckMarkSheet(m: SurfaceMarkUi, side: SideUi?, onDismiss: () -> Unit, onAnswer: (SurfaceAnswer) -> Unit) {
    val colors = SlablessTheme.colors
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = colors.surface) {
        CheckMarkContent(m, side, onAnswer)
    }
}

@Composable
fun CheckMarkContent(m: SurfaceMarkUi, side: SideUi?, onAnswer: (SurfaceAnswer) -> Unit) {
    val colors = SlablessTheme.colors
    var type by rememberSaveable { mutableStateOf(m.answer?.type) }
    var severity by rememberSaveable { mutableStateOf(m.answer?.severity ?: FlawSeverity.LIGHT) }
    var playing by remember { mutableStateOf(false) }
    var frame by remember { mutableIntStateOf(0) }
    LaunchedEffect(playing) {
        while (playing && m.crops.size > 1) {
            delay(FRAME_MILLIS)
            frame = (frame + 1) % m.crops.size
        }
    }
    val chipColors = FilterChipDefaults.filterChipColors(
        labelColor = colors.text, selectedLabelColor = colors.onPrimary, selectedContainerColor = colors.primary,
    )
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text("Possible mark ${m.number}", style = MaterialTheme.typography.titleLarge, color = colors.text, modifier = Modifier.semantics { heading() })
            Text(
                "${m.face.label}, ${ReportContent.surfaceWhere(m.mark)} · ${ReportContent.surfaceLine(m.mark).lowercase()}",
                style = MaterialTheme.typography.bodySmall, color = colors.mutedText,
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                val crop = m.crops.getOrNull(if (playing) frame else 0)
                if (crop != null) {
                    Image(
                        crop, contentDescription = "Frame where the light caught it",
                        modifier = Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(10.dp)), contentScale = ContentScale.Crop,
                    )
                } else {
                    Box(Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(10.dp)).background(colors.background))
                }
                Text(if (playing) "Frame ${frame + 1} of ${m.crops.size}" else "When the light caught it", style = MaterialTheme.typography.bodySmall, color = colors.mutedText)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                val bitmap = side?.bitmap
                val image = side?.image
                if (bitmap != null && image != null) {
                    val u = CardGeometry.PX_PER_MM
                    val half = app.slabless.grading.SurfaceCheck.CROP_MM / 2 * u
                    val cx = image.margin + m.mark.xMm * u
                    val cy = image.margin + m.mark.yMm * u
                    val spotHalf = maxOf(1.0, m.mark.lengthMm / 2) * u
                    FindingCrop(
                        bitmap, UnitRect(cx - half, cy - half, 2 * half, 2 * half), UnitRect(cx - spotHalf, cy - spotHalf, 2 * spotHalf, 2 * spotHalf), image.margin,
                        Modifier.fillMaxWidth().semantics { contentDescription = "The same spot in most frames" },
                    )
                } else {
                    Box(Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(10.dp)).background(colors.background))
                }
                Text("Most frames", style = MaterialTheme.typography.bodySmall, color = colors.mutedText)
            }
        }
        if (m.crops.size > 1) {
            OutlinedButton(shape = ControlShape, onClick = { playing = !playing; frame = 0 }, modifier = Modifier.heightIn(min = 48.dp)) {
                Icon(if (playing) SlablessIcons.Stop else Icons.Filled.PlayArrow, contentDescription = null, tint = colors.accentText)
                Spacer(Modifier.width(8.dp))
                Text(if (playing) "Stop" else "Play the ${m.crops.size} frames", color = colors.accentText)
            }
        }
        HorizontalDivider(color = colors.border)
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("Can you see a mark there on the card?", style = MaterialTheme.typography.titleMedium, color = colors.text)
            Text("Tilt it under a lamp. Wipe it first: dust and fibres look the same in a video.", style = MaterialTheme.typography.bodySmall, color = colors.text)
        }
        Text("What is it?", style = MaterialTheme.typography.labelLarge, color = colors.text)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(FlawType.SCRATCH, FlawType.DENT, FlawType.CREASE).forEach { t ->
                FilterChip(selected = type == t, onClick = { type = t }, label = { Text(t.label) }, colors = chipColors)
            }
        }
        Text("How clear?", style = MaterialTheme.typography.labelLarge, color = colors.text)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FlawSeverity.entries.forEach { sv ->
                FilterChip(selected = severity == sv, onClick = { severity = sv }, label = { Text(sv.label) }, colors = chipColors)
            }
        }
        Button(
            shape = ControlShape,
            onClick = { type?.let { onAnswer(SurfaceAnswer(m.face, m.index, SurfaceVerdict.FLAW, it, severity)) } },
            enabled = type != null,
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            colors = ButtonDefaults.buttonColors(containerColor = colors.primary, contentColor = colors.onPrimary),
        ) { Text(type?.let { "Save as a flaw (holds it to ${UserFlaws.grade(it, severity)})" } ?: "Save as a flaw") }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.Center) {
            OutlinedButton(shape = ControlShape, onClick = { onAnswer(SurfaceAnswer(m.face, m.index, SurfaceVerdict.NOT_A_FLAW)) }, modifier = Modifier.heightIn(min = 48.dp)) {
                Text("Not a flaw", color = colors.accentText)
            }
            TextButton(onClick = { onAnswer(SurfaceAnswer(m.face, m.index, SurfaceVerdict.UNSURE)) }, modifier = Modifier.heightIn(min = 48.dp)) {
                Text("Not sure, leave it out", color = colors.accentText)
            }
        }
    }
}

private const val FRAME_MILLIS = 400L

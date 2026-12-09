package app.slabless.ui.grades

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.slabless.data.settings.SettingsRepository
import app.slabless.theme.SlablessColors
import app.slabless.theme.SlablessTheme
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import app.slabless.ui.components.ControlShape

/** One page of "How to scan": what to do, and one good and one bad habit (from real test recordings). */
enum class TutorialStep(val title: String, val body: String, val good: String, val avoid: String, val picture: String) {
    SURFACE(
        "Pick a plain surface",
        "Take the card out of its sleeve or top loader first. A matte, plain surface makes the card's edges easy to find. Put the card in the middle, with a hand's width of surface all around.",
        "desk mat, plain cloth, smooth board in one colour",
        "a sleeve or top loader, textured or patterned mats, strong wood grain, the table's edge in view",
        "A card in the middle of a plain table, with space all around it",
    ),
    LIGHT(
        "Let the torch do the lighting",
        "The app turns the torch on. Its reflection moves across the card as you tilt, which is how scratches and wear show up.",
        "normal room light, torch on",
        "a lamp right above the card, sunlight on it, your shadow across it",
        "The phone's torch lights the card; a lamp above the card is crossed out",
    ),
    FRAMING(
        "Fill the outline",
        "Hold the phone level, about 20–25 cm above the card, so the card fills the outline on screen. Closer than that, the camera can't focus.",
        "all four edges in view, a little surface showing around them",
        "a sleeve or top loader (take the card out), fingers on the card",
        "The phone held level about 20 to 25 centimetres above the card, and the card filling the outline on screen",
    ),
    TILT(
        "Tilt slowly in a circle",
        "Tip the phone about 15° each way, like drawing a slow circle, the corners' directions too. The dial at the bottom fills in " +
            "as each of its 8 directions is done (with a short buzz), and recording stops by itself. Let the bright spot of the torch " +
            "pass over the whole card: scratches and dents show up right next to it.",
        "slow and even, the same amount every way",
        "quick jerks, tilting mostly one way, the card leaving the outline",
        "The card with arrows toward its sides and corners: tilt the phone in a slow circle",
    ),
    CLOSE_UPS(
        "Rock gently for the close-ups",
        "With Detailed check on, the app zooms in on each corner for 5 seconds after each side. Line the corner up with the guide, " +
            "keep it there and tip the phone a little each way: light catching a scratch is what the close-up looks for.",
        "the corner inside the guide, a strip of plain surface around it",
        "moving the phone closer (it can't focus), sliding the corner out of the guide",
        "Phone screen during a close-up: one corner of the card inside the guide, with table around it and a 5 second timer",
    ),
    ;

    companion object {
        fun steps(includeCloseUps: Boolean) = if (includeCloseUps) entries.toList() else entries.filter { it != CLOSE_UPS }
    }
}

/** Remembers whether the tutorial has been seen, so it opens by itself only the first time. */
@HiltViewModel
class ScanTutorialViewModel @Inject constructor(private val settings: SettingsRepository) : ViewModel() {
    /** Null until settings are read. */
    val seen: StateFlow<Boolean?> = settings.settings.map { it.preGradeTutorialSeen }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    fun markSeen() {
        viewModelScope.launch { settings.setPreGradeTutorialSeen() }
    }

    /** Debug builds: record for analysis (stabilisation off, higher bitrate); release builds use the phone's usual video. */
    val analysisVideo: StateFlow<Boolean> = settings.settings.map { app.slabless.BuildConfig.DEBUG && it.analysisVideo }
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)
}

/** "How to scan": a few pages, skippable; [onDone] when finished or skipped (also on system Back). */
@Composable
fun ScanTutorial(includeCloseUps: Boolean, onDone: () -> Unit, modifier: Modifier = Modifier) {
    val colors = SlablessTheme.colors
    val steps = TutorialStep.steps(includeCloseUps)
    var index by rememberSaveable { mutableIntStateOf(0) }
    val step = steps[index.coerceIn(0, steps.lastIndex)]
    val last = index >= steps.lastIndex
    BackHandler { if (index > 0) index-- else onDone() }

    Column(modifier.fillMaxSize().background(colors.background).padding(horizontal = 24.dp)) {
        Row(Modifier.fillMaxWidth().height(56.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                "Step ${index + 1} of ${steps.size}" + if (step == TutorialStep.CLOSE_UPS) " · Detailed check" else "",
                style = MaterialTheme.typography.bodyMedium, color = colors.mutedText, modifier = Modifier.weight(1f),
            )
            if (!last) {
                TextButton(onClick = onDone, modifier = Modifier.heightIn(min = 48.dp)) { Text("Skip", color = colors.accentText) }
            }
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            Box(
                Modifier.fillMaxWidth().height(260.dp)
                    .background(colors.surface, RoundedCornerShape(20.dp))
                    .border(1.dp, colors.border, RoundedCornerShape(20.dp)),
                contentAlignment = Alignment.Center,
            ) {
                TutorialPicture(step, Modifier.size(width = 300.dp, height = 240.dp).semantics { contentDescription = step.picture })
            }
            Text(
                step.title, style = MaterialTheme.typography.headlineSmall, color = colors.text,
                modifier = Modifier.padding(top = 24.dp, bottom = 10.dp).semantics { heading() },
            )
            Text(step.body, style = MaterialTheme.typography.bodyLarge, color = colors.text)
            Spacer(Modifier.height(18.dp))
            Habit(good = true, label = "Good:", text = step.good)
            Spacer(Modifier.height(10.dp))
            Habit(good = false, label = "Avoid:", text = step.avoid)
            Spacer(Modifier.height(16.dp))
        }
        Row(Modifier.fillMaxWidth().padding(vertical = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Row(
                Modifier.weight(1f).semantics { contentDescription = "Step ${index + 1} of ${steps.size}" },
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                steps.indices.forEach { i ->
                    Box(
                        Modifier.size(width = if (i == index) 20.dp else 8.dp, height = 8.dp)
                            .background(if (i == index) colors.primary else colors.border, RoundedCornerShape(4.dp)),
                    )
                }
            }
            if (index > 0) {
                TextButton(onClick = { index-- }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Back", color = colors.accentText) }
            }
            Button(
                shape = ControlShape,
                onClick = { if (last) onDone() else index++ },
                modifier = Modifier.heightIn(min = 52.dp),
                colors = ButtonDefaults.buttonColors(containerColor = colors.primary, contentColor = colors.onPrimary),
            ) { Text(if (last) "Start scanning" else "Next") }
        }
    }
}

@Composable
private fun Habit(good: Boolean, label: String, text: String) {
    val colors = SlablessTheme.colors
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Icon(
            if (good) Icons.Filled.Check else Icons.Filled.Close, contentDescription = null,
            tint = if (good) colors.success else colors.warning, modifier = Modifier.size(22.dp),
        )
        Text(
            buildAnnotatedString {
                withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) { append(label) }
                append(" ")
                append(text)
            },
            style = MaterialTheme.typography.bodyMedium, color = colors.text,
        )
    }
}

/** Simple line drawings (no card artwork), drawn on a 300 × 240 grid and scaled to fit. */
@Composable
private fun TutorialPicture(step: TutorialStep, modifier: Modifier) {
    val colors = SlablessTheme.colors
    val measurer = rememberTextMeasurer()
    Canvas(modifier) {
        val k = minOf(size.width / 300f, size.height / 240f)
        val p = Pen(this, k, colors, measurer)
        when (step) {
            TutorialStep.SURFACE -> p.surface()
            TutorialStep.LIGHT -> p.light()
            TutorialStep.FRAMING -> p.framing()
            TutorialStep.TILT -> p.tilt()
            TutorialStep.CLOSE_UPS -> p.closeUps()
        }
    }
}

/** Drawing helpers in the 300 × 240 grid's units. */
private class Pen(val d: DrawScope, val k: Float, val colors: SlablessColors, val measurer: TextMeasurer) {
    val table = Color(0xFF3A3F4B)
    val card = Color(0xFFD9D6CC)
    val print = Color(0xFFB9B5A8)
    val phone = Color(0xFF4B505C)
    val accent get() = colors.primary

    fun o(x: Float, y: Float) = Offset(x * k, y * k)
    fun box(x: Float, y: Float, w: Float, h: Float, r: Float, c: Color) =
        d.drawRoundRect(c, o(x, y), Size(w * k, h * k), CornerRadius(r * k))
    fun outline(x: Float, y: Float, w: Float, h: Float, r: Float, c: Color, width: Float = 2f, dash: Boolean = false) =
        d.drawRoundRect(c, o(x, y), Size(w * k, h * k), CornerRadius(r * k),
            style = Stroke(width * k, pathEffect = if (dash) PathEffect.dashPathEffect(floatArrayOf(6 * k, 6 * k)) else null))
    fun line(x1: Float, y1: Float, x2: Float, y2: Float, c: Color, width: Float = 2.5f) =
        d.drawLine(c, o(x1, y1), o(x2, y2), width * k, StrokeCap.Round)
    fun arrow(x1: Float, y1: Float, x2: Float, y2: Float, c: Color) {
        line(x1, y1, x2, y2, c, 3f)
        val ang = kotlin.math.atan2(y2 - y1, x2 - x1)
        for (s in listOf(2.5f, -2.5f)) {
            line(x2, y2, x2 - 13 * kotlin.math.cos(ang + s), y2 - 13 * kotlin.math.sin(ang + s), c, 3f)
        }
    }
    /** A card face: a light rectangle with a picture window and two text lines. */
    fun cardAt(x: Float, y: Float, w: Float, h: Float) {
        box(x, y, w, h, w * 0.08f, card)
        box(x + w * 0.1f, y + h * 0.08f, w * 0.8f, h * 0.42f, 3f, print)
        box(x + w * 0.1f, y + h * 0.56f, w * 0.6f, h * 0.04f, 2f, print)
        box(x + w * 0.1f, y + h * 0.64f, w * 0.48f, h * 0.04f, 2f, print)
    }
    fun label(text: String, cx: Float, cy: Float) {
        val layout = measurer.measure(text, TextStyle(color = colors.text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold))
        val w = layout.size.width.toFloat()
        val h = layout.size.height.toFloat()
        val pad = 8 * k
        d.drawRoundRect(colors.background, Offset(cx * k - w / 2 - pad, cy * k - h / 2 - pad / 2), Size(w + 2 * pad, h + pad), CornerRadius(h))
        d.drawText(layout, topLeft = Offset(cx * k - w / 2, cy * k - h / 2))
    }

    fun surface() {
        box(20f, 14f, 260f, 212f, 10f, table)
        outline(86f, 34f, 128f, 172f, 14f, accent, dash = true)
        cardAt(104f, 54f, 92f, 132f)
        arrow(80f, 120f, 40f, 120f, colors.mutedText)
        arrow(220f, 120f, 260f, 120f, colors.mutedText)
    }

    fun light() {
        box(40f, 196f, 220f, 10f, 3f, table)
        box(110f, 186f, 80f, 10f, 2f, card)
        box(96f, 50f, 108f, 20f, 6f, phone)
        d.drawCircle(accent, 4 * k, o(132f, 60f))
        val beam = Path().apply { moveTo(132f * k, 70f * k); lineTo(104f * k, 184f * k); lineTo(160f * k, 184f * k); close() }
        d.drawPath(beam, accent.copy(alpha = 0.22f))
        val lamp = Path().apply { moveTo(232f * k, 30f * k); lineTo(268f * k, 30f * k); lineTo(260f * k, 56f * k); lineTo(240f * k, 56f * k); close() }
        d.drawPath(lamp, phone)
        line(250f, 10f, 250f, 30f, phone, 3f)
        line(224f, 16f, 276f, 64f, colors.warning, 4f)
    }

    fun framing() {
        box(20f, 204f, 120f, 8f, 3f, table)
        box(48f, 196f, 64f, 8f, 2f, card)
        box(30f, 30f, 100f, 14f, 5f, phone)
        line(80f, 52f, 80f, 188f, colors.mutedText, 2f)
        line(74f, 58f, 80f, 52f, colors.mutedText, 2f); line(86f, 58f, 80f, 52f, colors.mutedText, 2f)
        line(74f, 182f, 80f, 188f, colors.mutedText, 2f); line(86f, 182f, 80f, 188f, colors.mutedText, 2f)
        label("20–25 cm", 112f, 120f)
        box(170f, 20f, 110f, 200f, 16f, colors.background)
        outline(170f, 20f, 110f, 200f, 16f, phone)
        outline(185f, 52f, 80f, 112f, 7f, accent, 2.5f)
        cardAt(189f, 56f, 72f, 104f)
    }

    fun tilt() {
        d.drawCircle(colors.mutedText, 100 * k, o(150f, 120f), style = Stroke(2 * k, pathEffect = PathEffect.dashPathEffect(floatArrayOf(4 * k, 8 * k))))
        cardAt(114f, 70f, 72f, 100f)
        arrow(150f, 58f, 150f, 22f, accent)
        arrow(198f, 120f, 238f, 120f, accent)
        arrow(150f, 182f, 150f, 218f, colors.mutedText)
        arrow(102f, 120f, 62f, 120f, colors.mutedText)
        arrow(192f, 66f, 212f, 46f, accent)
        arrow(192f, 174f, 212f, 194f, colors.mutedText)
        arrow(108f, 174f, 88f, 194f, colors.mutedText)
        arrow(108f, 66f, 88f, 46f, colors.mutedText)
        label("3 of 8 done", 254f, 18f)
    }

    fun closeUps() {
        box(70f, 4f, 160f, 232f, 18f, colors.background)
        outline(70f, 4f, 160f, 232f, 18f, phone)
        box(80f, 30f, 140f, 176f, 4f, table)
        val face = Path().apply {
            moveTo(112f * k, 30f * k); lineTo(112f * k, 148f * k)
            quadraticTo(112f * k, 170f * k, 134f * k, 170f * k); lineTo(220f * k, 170f * k); lineTo(220f * k, 30f * k); close()
        }
        d.drawPath(face, card)
        val guide = Path().apply {
            moveTo(100f * k, 30f * k); lineTo(100f * k, 150f * k)
            quadraticTo(100f * k, 182f * k, 132f * k, 182f * k); lineTo(220f * k, 182f * k)
        }
        d.drawPath(guide, accent, style = Stroke(2.5f * k))
        d.drawCircle(phone, 14 * k, o(200f, 54f), style = Stroke(3 * k))
        d.drawArc(accent, -90f, 220f, false, o(186f, 40f), Size(28 * k, 28 * k), style = Stroke(3 * k, cap = StrokeCap.Round))
        label("Rock gently · 3 s", 150f, 220f)
    }
}

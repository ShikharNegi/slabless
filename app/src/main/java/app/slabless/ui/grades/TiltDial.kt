package app.slabless.ui.grades

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.slabless.grading.Coverage
import app.slabless.grading.TiltDirection
import app.slabless.grading.TiltProgress
import app.slabless.theme.SlablessTheme
import kotlin.math.hypot
import kotlin.math.min

/**
 * The tilt dial (approved mockup): 8 segments, one per [TiltDirection], filled as each is done; the next one
 * to aim for dashed; a dot for where the phone leans now (the inner ring = just enough to count). With the
 * camera's live check also running, its card/edges counts sit underneath.
 */
@Composable
fun TiltDialPanel(tilt: TiltProgress, coverage: Coverage?, modifier: Modifier = Modifier) {
    Row(
        modifier
            .background(Color.Black.copy(alpha = 0.72f), RoundedCornerShape(16.dp))
            .padding(horizontal = 18.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        TiltDial(tilt, Modifier.size(140.dp))
        Column(Modifier.widthIn(max = 150.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("${tilt.count} of ${TiltDirection.entries.size}", color = Color.White, style = MaterialTheme.typography.headlineSmall)
            Text(if (tilt.allDone) "Stopping…" else "directions done", color = Color.White, style = MaterialTheme.typography.bodyMedium)
            if (coverage != null) {
                Text(
                    (if (coverage.framesDone) "Card ✓" else "Card ${coverage.framesWithCard}/${coverage.needFrames}") + " · Edges ${coverage.edgesDone}/4",
                    color = Color.White, style = MaterialTheme.typography.labelLarge,
                )
            }
            Text(
                when {
                    tilt.allDone -> "Then it's analysed as usual."
                    tilt.count == 0 -> "Dot: where the phone leans now. Dashed: the one to aim for."
                    else -> "A short buzz each time one fills in."
                },
                color = Color.White, style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(top = 6.dp),
            )
        }
    }
}

/** Screen-reader description of the dial. */
fun TiltProgress.describe(): String {
    if (allDone) return "All ${TiltDirection.entries.size} tilt directions done."
    val doneNames = TiltDirection.entries.filter { it in done }.joinToString(", ") { it.label }
    val todo = TiltDirection.entries.filter { it !in done }.joinToString(", ") { it.label }
    val lean = hypot(leanX, leanY)
    val leaning = if (lean < 0.3) "The phone is level." else "The phone leans toward the ${nearest().label}."
    return "Tilt directions: ${if (count == 0) "none" else doneNames} done; $todo still to do. $leaning"
}

private fun TiltProgress.nearest(): TiltDirection {
    val now = Math.toDegrees(kotlin.math.atan2(leanY, leanX))
    return TiltDirection.entries.minBy { TiltProgress.angleBetween(it.angleDeg, now) }
}

@Composable
fun TiltDial(tilt: TiltProgress, modifier: Modifier = Modifier) {
    val filled = SlablessTheme.colors.primary
    val description = tilt.describe()
    val next = tilt.next
    Canvas(modifier.semantics { contentDescription = description }) {
        val unit = min(size.width, size.height) / 140f
        val c = Offset(size.width / 2, size.height / 2)
        val r = 54 * unit
        val arcSize = Size(2 * r, 2 * r)
        val arcTopLeft = Offset(c.x - r, c.y - r)
        val width = 12 * unit
        if (!tilt.allDone) drawCircle(Color.White.copy(alpha = 0.08f), r, c, style = Stroke(16 * unit))
        for (d in TiltDirection.entries) {
            // Compose measures angles clockwise from 3 o'clock; directions count anticlockwise from it.
            val start = (-d.angleDeg - 12).toFloat()
            val (color, effect) = when {
                d in tilt.done -> filled to null
                d == next -> Color.White to PathEffect.dashPathEffect(floatArrayOf(6 * unit, 5 * unit))
                else -> Color.White.copy(alpha = 0.35f) to null
            }
            drawArc(color, start, 24f, false, arcTopLeft, arcSize, style = Stroke(width, cap = StrokeCap.Round, pathEffect = effect))
        }
        if (tilt.allDone) {
            val tick = Path().apply {
                moveTo(c.x - 16 * unit, c.y + 1 * unit)
                lineTo(c.x - 5 * unit, c.y + 12 * unit)
                lineTo(c.x + 18 * unit, c.y - 12 * unit)
            }
            drawPath(tick, filled, style = Stroke(7 * unit, cap = StrokeCap.Round, join = StrokeJoin.Round))
            return@Canvas
        }
        val ring = 28 * unit
        drawCircle(Color.White.copy(alpha = 0.25f), ring, c, style = Stroke(1.5f * unit))
        val cross = Color.White.copy(alpha = 0.45f)
        drawLine(cross, Offset(c.x - 8 * unit, c.y), Offset(c.x + 8 * unit, c.y), 1.5f * unit)
        drawLine(cross, Offset(c.x, c.y - 8 * unit), Offset(c.x, c.y + 8 * unit), 1.5f * unit)
        // the dot: 1.0 (just enough lean) sits on the inner ring; capped inside the segments
        val lean = hypot(tilt.leanX, tilt.leanY)
        val k = if (lean > 0) min(lean, 44.0 / 28.0) / lean else 0.0
        drawCircle(Color.White, 7 * unit, Offset(c.x + (tilt.leanX * k * ring).toFloat(), c.y - (tilt.leanY * k * ring).toFloat()))
    }
}

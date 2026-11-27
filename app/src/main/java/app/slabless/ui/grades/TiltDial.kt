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
import app.slabless.grading.TiltPlan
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
fun TiltDialPanel(
    tilt: TiltProgress,
    coverage: Coverage?,
    modifier: Modifier = Modifier,
    /** Under the count once every direction is done (e.g. "Stopping…", "Next corner…"). */
    doneLine: String = "Stopping…",
    doneNote: String = "Then it's analysed as usual.",
) {
    Row(
        modifier
            .background(Color.Black.copy(alpha = 0.72f), RoundedCornerShape(16.dp))
            .padding(horizontal = 18.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        TiltDial(tilt, Modifier.size(140.dp))
        Column(Modifier.widthIn(max = 150.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("${tilt.count} of ${tilt.total}", color = Color.White, style = MaterialTheme.typography.headlineSmall)
            Text(if (tilt.allDone) doneLine else "directions done", color = Color.White, style = MaterialTheme.typography.bodyMedium)
            if (coverage != null) {
                Text(
                    (if (coverage.framesDone) "Card ✓" else "Card ${coverage.framesWithCard}/${coverage.needFrames}") + " · Edges ${coverage.edgesDone}/4",
                    color = Color.White, style = MaterialTheme.typography.labelLarge,
                )
            }
            Text(
                when {
                    tilt.allDone -> doneNote
                    tilt.tooFar && tilt.plan == TiltPlan.CLOSE_UP -> "Tilting this far moves the corner out of the frame."
                    tilt.tooFar -> "Past about ${tilt.plan.tooFarDeg.toInt()}° the card's edges get hard to find."
                    tilt.plan == TiltPlan.CLOSE_UP -> "A few degrees is plenty. Keep the corner in the guide."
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
    if (allDone) return "All $total tilt directions done."
    val doneNames = plan.directions.filter { it in done }.joinToString(", ") { it.label }
    val todo = plan.directions.filter { it !in done }.joinToString(", ") { it.label }
    val lean = hypot(leanX, leanY)
    val leaning = when {
        lean < 0.3 -> "The phone is level."
        tooFar -> "Too far: the phone leans past the outer ring toward the ${nearest().label}. Tilt back a little."
        else -> "The phone leans toward the ${nearest().label}."
    }
    return "Tilt directions: ${if (count == 0) "none" else doneNames} done; $todo still to do. $leaning"
}

private fun TiltProgress.nearest(): TiltDirection {
    val now = Math.toDegrees(kotlin.math.atan2(leanY, leanX))
    return plan.directions.minBy { TiltProgress.angleBetween(it.angleDeg, now) }
}

@Composable
fun TiltDial(tilt: TiltProgress, modifier: Modifier = Modifier) {
    val filled = SlablessTheme.colors.primary
    // over the camera on a dark scrim, like the rest of the overlay: fixed, not from the theme
    val warning = TOO_FAR_COLOR
    val description = tilt.describe()
    val next = tilt.next
    Canvas(modifier.semantics { contentDescription = description }) {
        val unit = min(size.width, size.height) / 140f
        val c = Offset(size.width / 2, size.height / 2)
        val r = 54 * unit
        val arcSize = Size(2 * r, 2 * r)
        val arcTopLeft = Offset(c.x - r, c.y - r)
        val width = 12 * unit
        if (!tilt.allDone) {
            drawCircle(Color.White.copy(alpha = 0.08f), r, c, style = Stroke(16 * unit))
            // "too far" ring outside the segments: dashed, solid while leaning past it
            drawCircle(
                warning, 64 * unit, c,
                style = if (tilt.tooFar) Stroke(5 * unit) else Stroke(2 * unit, pathEffect = PathEffect.dashPathEffect(floatArrayOf(3 * unit, 4 * unit))),
            )
        }
        // 8 directions: short segments with gaps; 4: long ones
        val sweep = if (tilt.total >= 8) 24f else 56f
        for (d in tilt.plan.directions) {
            // Compose measures angles clockwise from 3 o'clock; directions count anticlockwise from it.
            val start = (-d.angleDeg - sweep / 2).toFloat()
            val (color, effect) = when {
                d in tilt.done -> filled to null
                d == next -> Color.White to PathEffect.dashPathEffect(floatArrayOf(7 * unit, 5 * unit))
                else -> Color.White.copy(alpha = 0.35f) to null
            }
            drawArc(color, start, sweep, false, arcTopLeft, arcSize, style = Stroke(width, cap = if (effect == null) StrokeCap.Round else StrokeCap.Butt, pathEffect = effect))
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
        // the dot: just enough lean (1.0) on the inner ring, "too far" on the outer ring, capped just past it
        val lean = hypot(tilt.leanX, tilt.leanY)
        val radius = dotRadius(lean, tilt.tooFarAt) * unit
        val k = if (lean > 0) radius / lean else 0.0
        drawCircle(if (tilt.tooFar) warning else Color.White, 7 * unit, Offset(c.x + (tilt.leanX * k).toFloat(), c.y - (tilt.leanY * k).toFloat()))
    }
}

/** Orange for "too far": over the dark scrim it stands out from the white dot and the yellow segments. */
val TOO_FAR_COLOR = Color(0xFFFF8A5C)

/**
 * Where the dial draws the dot (in its 140-unit box, from the centre) for a lean of [lean] thresholds:
 * 0..1 → the inner ring (28), 1..[tooFarAt] → out to just inside the "too far" ring (58), past it on that
 * ring (63, the box's edge leaves no room further out).
 */
fun dotRadius(lean: Double, tooFarAt: Double): Double = when {
    lean <= 1.0 -> lean * 28
    lean <= tooFarAt -> 28 + (lean - 1) / (tooFarAt - 1) * 30
    else -> 63.0
}

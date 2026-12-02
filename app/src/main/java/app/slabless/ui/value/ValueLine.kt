package app.slabless.ui.value

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import app.slabless.theme.SlablessTheme

/**
 * The collection value line, drawn on a Canvas: one value per day, scaled between its low and high. [area] fills under
 * it with a fading tint (Home's sparkline); [markIndex] draws a dashed upright line at that day (when tracking started).
 * The drawing is decoration for screen readers: callers describe it in words.
 */
@Composable
fun ValueLine(values: List<Long>, modifier: Modifier = Modifier, area: Boolean = false, markIndex: Int? = null, baseline: Boolean = false) {
    val colors = SlablessTheme.colors
    val line = colors.accent
    Canvas(modifier) {
        if (values.size < 2) return@Canvas
        val lo = values.min()
        val hi = values.max()
        val span = (hi - lo).coerceAtLeast(1).toFloat()
        val pad = 4.dp.toPx()
        fun x(i: Int) = size.width * i / (values.size - 1).toFloat()
        fun y(v: Long) = if (hi == lo) size.height / 2 else pad + (size.height - 2 * pad) * (1f - (v - lo) / span)
        if (baseline) {
            drawLine(colors.border, Offset(0f, size.height / 2), Offset(size.width, size.height / 2), strokeWidth = 1.dp.toPx())
        }
        markIndex?.let { i ->
            drawLine(
                colors.mutedText.copy(alpha = 0.6f), Offset(x(i), 0f), Offset(x(i), size.height), strokeWidth = 1.dp.toPx(),
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 4.dp.toPx())),
            )
        }
        val path = Path().apply {
            moveTo(x(0), y(values[0]))
            values.indices.drop(1).forEach { lineTo(x(it), y(values[it])) }
        }
        if (area) {
            val fill = Path().apply {
                addPath(path)
                lineTo(size.width, size.height)
                lineTo(0f, size.height)
                close()
            }
            drawPath(fill, Brush.verticalGradient(listOf(line.copy(alpha = 0.22f), Color.Transparent)))
        }
        drawPath(path, line, style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

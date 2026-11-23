package app.slabless.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.slabless.data.prices.PricePoint
import app.slabless.theme.SlablessTheme
import java.time.LocalDate
import java.time.format.DateTimeFormatter

/**
 * Minimal line chart drawn on a Canvas (no chart library needed for one line). Screen
 * readers get a one-sentence summary instead of the drawing.
 */
@Composable
fun PriceChart(points: List<PricePoint>, currency: String, modifier: Modifier = Modifier) {
    val colors = SlablessTheme.colors
    if (points.size < 2) {
        Text(
            if (points.isEmpty()) "No price history yet." else "Price history builds up as prices are refreshed each day.",
            style = MaterialTheme.typography.bodySmall,
            color = colors.mutedText,
            modifier = modifier,
        )
        return
    }
    val sorted = points.sortedBy { it.epochDay }
    val min = sorted.minOf { it.cents }
    val max = sorted.maxOf { it.cents }
    val first = sorted.first()
    val last = sorted.last()
    val fmt = DateTimeFormatter.ofPattern("d MMM")
    val summary = "Price went from ${formatMoney(first.cents, currency)} on ${LocalDate.ofEpochDay(first.epochDay).format(fmt)} " +
        "to ${formatMoney(last.cents, currency)} on ${LocalDate.ofEpochDay(last.epochDay).format(fmt)}. " +
        "Low ${formatMoney(min, currency)}, high ${formatMoney(max, currency)}."

    Column(modifier.semantics(mergeDescendants = true) { contentDescription = summary }) {
        Text(
            "Low ${formatMoney(min, currency)} · High ${formatMoney(max, currency)}",
            style = MaterialTheme.typography.bodySmall,
            color = colors.mutedText,
        )
        Canvas(Modifier.fillMaxWidth().height(120.dp)) {
            val spanDays = (last.epochDay - first.epochDay).coerceAtLeast(1)
            val spanCents = (max - min).coerceAtLeast(1)
            val pad = 6.dp.toPx()
            fun x(p: PricePoint) = pad + (size.width - 2 * pad) * (p.epochDay - first.epochDay) / spanDays.toFloat()
            fun y(p: PricePoint) = pad + (size.height - 2 * pad) * (1f - (p.cents - min) / spanCents.toFloat())
            drawLine(colors.border, Offset(0f, size.height - 1), Offset(size.width, size.height - 1), strokeWidth = 1.dp.toPx())
            val path = Path().apply {
                moveTo(x(sorted.first()), y(sorted.first()))
                sorted.drop(1).forEach { lineTo(x(it), y(it)) }
            }
            drawPath(path, colors.accent, style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
            drawCircle(colors.accent, radius = 4.dp.toPx(), center = Offset(x(last), y(last)))
        }
        Row(Modifier.fillMaxWidth()) {
            Text(LocalDate.ofEpochDay(first.epochDay).format(fmt), style = MaterialTheme.typography.bodySmall, color = colors.mutedText, modifier = Modifier.weight(1f))
            Text(LocalDate.ofEpochDay(last.epochDay).format(fmt), style = MaterialTheme.typography.bodySmall, color = colors.mutedText)
        }
    }
}

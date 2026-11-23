package app.slabless.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.background
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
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

data class ChartSeries(val label: String, val points: List<PricePoint>)

/** Line colours: the theme's text-safe shades, so each line has >= 3:1 contrast (WCAG graphics). */
@Composable
fun chartColors(): List<Color> = SlablessTheme.colors.let { listOf(it.accentText, it.text, it.successText, it.mutedText) }

/**
 * Line chart drawn on a Canvas, one line per series, with a legend when there's more than
 * one. Screen readers get a sentence per series instead of the drawing.
 */
@Composable
fun PriceChart(series: List<ChartSeries>, currency: String, modifier: Modifier = Modifier) {
    val colors = SlablessTheme.colors
    val withData = series.filter { it.points.isNotEmpty() }
    val all = withData.flatMap { it.points }
    if (all.map { it.epochDay }.distinct().size < 2) {
        Text(
            if (all.isEmpty()) "No price history yet." else "Price history builds up as prices are refreshed each day.",
            style = MaterialTheme.typography.bodySmall,
            color = colors.mutedText,
            modifier = modifier,
        )
        return
    }
    val lineColors = chartColors()
    val minDay = all.minOf { it.epochDay }
    val maxDay = all.maxOf { it.epochDay }
    val min = all.minOf { it.cents }
    val max = all.maxOf { it.cents }
    val fmt = DateTimeFormatter.ofPattern("d MMM")
    val summary = withData.joinToString(" ") { s ->
        val sorted = s.points.sortedBy { it.epochDay }
        "${s.label}: ${formatMoney(sorted.first().cents, currency)} on ${LocalDate.ofEpochDay(sorted.first().epochDay).format(fmt)}, " +
            "now ${formatMoney(sorted.last().cents, currency)}."
    }

    Column(modifier.semantics(mergeDescendants = true) { contentDescription = summary }) {
        if (withData.size > 1) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                withData.forEachIndexed { i, s ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(width = 14.dp, height = 4.dp).background(lineColors[i % lineColors.size], RoundedCornerShape(2.dp)))
                        Spacer(Modifier.width(6.dp))
                        Text(s.label, style = MaterialTheme.typography.bodySmall, color = colors.text)
                    }
                }
            }
        }
        Text(
            "Low ${formatMoney(min, currency)} · High ${formatMoney(max, currency)}",
            style = MaterialTheme.typography.bodySmall,
            color = colors.mutedText,
        )
        Canvas(Modifier.fillMaxWidth().height(140.dp)) {
            val spanDays = (maxDay - minDay).coerceAtLeast(1)
            val spanCents = (max - min).coerceAtLeast(1)
            val pad = 6.dp.toPx()
            fun x(p: PricePoint) = pad + (size.width - 2 * pad) * (p.epochDay - minDay) / spanDays.toFloat()
            fun y(p: PricePoint) = pad + (size.height - 2 * pad) * (1f - (p.cents - min) / spanCents.toFloat())
            drawLine(colors.border, Offset(0f, size.height - 1), Offset(size.width, size.height - 1), strokeWidth = 1.dp.toPx())
            withData.forEachIndexed { i, s ->
                val color = lineColors[i % lineColors.size]
                val sorted = s.points.sortedBy { it.epochDay }
                if (sorted.size == 1) {
                    drawCircle(color, radius = 4.dp.toPx(), center = Offset(x(sorted[0]), y(sorted[0])))
                } else {
                    val path = Path().apply {
                        moveTo(x(sorted.first()), y(sorted.first()))
                        sorted.drop(1).forEach { lineTo(x(it), y(it)) }
                    }
                    drawPath(path, color, style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
                    drawCircle(color, radius = 4.dp.toPx(), center = Offset(x(sorted.last()), y(sorted.last())))
                }
            }
        }
        Row(Modifier.fillMaxWidth()) {
            Text(LocalDate.ofEpochDay(minDay).format(fmt), style = MaterialTheme.typography.bodySmall, color = colors.mutedText, modifier = Modifier.weight(1f))
            Text(LocalDate.ofEpochDay(maxDay).format(fmt), style = MaterialTheme.typography.bodySmall, color = colors.mutedText)
        }
    }
}

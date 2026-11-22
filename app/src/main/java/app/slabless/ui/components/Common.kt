package app.slabless.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.slabless.theme.SlablessTheme

val CardShape = RoundedCornerShape(16.dp)

/** Rounded surface with the theme border, used for every card-like block. */
@Composable
fun SlablessCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    val colors = SlablessTheme.colors
    val border = BorderStroke(1.dp, colors.border)
    if (onClick != null) {
        Surface(onClick = onClick, modifier = modifier, shape = CardShape, color = colors.surface, border = border, content = content)
    } else {
        Surface(modifier = modifier, shape = CardShape, color = colors.surface, border = border, content = content)
    }
}

/** App mark: a gold card with a check, drawn in code (no bitmap assets). */
@Composable
fun SlablessLogo(modifier: Modifier = Modifier, size: Dp = 32.dp) {
    val colors = SlablessTheme.colors
    Row(modifier = modifier, verticalAlignment = Alignment.CenterVertically) {
        Canvas(Modifier.size(size)) {
            val w = this.size.width
            val cardW = w * 0.62f
            val left = (w - cardW) / 2
            drawRoundRect(colors.primary, Offset(left, w * 0.06f), Size(cardW, w * 0.88f), CornerRadius(w * 0.1f))
            drawLine(
                colors.onPrimary, Offset(left + cardW * 0.22f, w * 0.52f), Offset(left + cardW * 0.44f, w * 0.68f),
                strokeWidth = w * 0.09f, cap = StrokeCap.Round,
            )
            drawLine(
                colors.onPrimary, Offset(left + cardW * 0.44f, w * 0.68f), Offset(left + cardW * 0.8f, w * 0.32f),
                strokeWidth = w * 0.09f, cap = StrokeCap.Round,
            )
        }
        Spacer(Modifier.width(8.dp))
        Text(
            "Slabless",
            style = MaterialTheme.typography.titleLarge,
            color = colors.text,
            modifier = Modifier.semantics { heading() },
        )
    }
}

/** Centered message for screens that have nothing to show yet. */
@Composable
fun EmptyState(icon: ImageVector, title: String, message: String, modifier: Modifier = Modifier) {
    val colors = SlablessTheme.colors
    Column(
        modifier = modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(icon, contentDescription = null, tint = colors.accent, modifier = Modifier.size(48.dp))
        Spacer(Modifier.padding(8.dp))
        Text(title, style = MaterialTheme.typography.titleLarge, color = colors.text, textAlign = TextAlign.Center)
        Spacer(Modifier.padding(4.dp))
        Text(message, style = MaterialTheme.typography.bodyMedium, color = colors.mutedText, textAlign = TextAlign.Center)
    }
}

/** Circular progress ring with a label in the middle, e.g. a grade range. */
@Composable
fun GradeRing(label: String, fraction: Float, modifier: Modifier = Modifier, size: Dp = 72.dp) {
    val colors = SlablessTheme.colors
    androidx.compose.foundation.layout.Box(modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val stroke = this.size.width * 0.1f
            val inset = stroke / 2
            val arcSize = Size(this.size.width - stroke, this.size.height - stroke)
            drawArc(colors.border, 0f, 360f, false, Offset(inset, inset), arcSize, style = Stroke(stroke))
            drawArc(
                colors.accent, -90f, 360f * fraction.coerceIn(0f, 1f), false, Offset(inset, inset), arcSize,
                style = Stroke(stroke, cap = StrokeCap.Round),
            )
        }
        Text(label, style = MaterialTheme.typography.titleMedium, color = colors.text)
    }
}


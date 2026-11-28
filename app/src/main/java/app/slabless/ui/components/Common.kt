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
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.slabless.theme.SlablessTheme

val CardShape = RoundedCornerShape(12.dp)

/** Buttons, search boxes, chips and segmented controls all share this corner. */
val ControlShape = RoundedCornerShape(10.dp)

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

/**
 * App mark, "Open slab": a card stepping out of a grading case, drawn in code (no bitmap assets). In the app it takes
 * the theme's colours (lines in the text colour, the case's label strip in the accent); the home-screen icon is the
 * fixed blue/orange/white version in `res/drawable/ic_launcher_*`. Drawn on a 64-unit grid like that icon.
 */
@Composable
fun SlablessLogo(modifier: Modifier = Modifier, size: Dp = 32.dp) {
    val colors = SlablessTheme.colors
    Row(modifier = modifier, verticalAlignment = Alignment.CenterVertically) {
        Canvas(Modifier.size(size)) {
            val u = this.size.width / 64f
            val line = Stroke(3.5f * u)
            drawRoundRect(colors.text, Offset(10 * u, 4 * u), Size(36 * u, 56 * u), CornerRadius(6 * u), style = line)
            drawPath(
                Path().apply {
                    addRoundRect(RoundRect(10 * u, 4 * u, 46 * u, 16 * u, CornerRadius(6 * u), CornerRadius(6 * u), CornerRadius.Zero, CornerRadius.Zero))
                },
                colors.accent,
            )
            rotate(14f, pivot = Offset(37 * u, 40 * u)) {
                // filled with the page colour so the case's lines don't show through the card
                drawRoundRect(colors.background, Offset(24 * u, 22 * u), Size(26 * u, 36 * u), CornerRadius(4 * u))
                drawRoundRect(colors.text, Offset(24 * u, 22 * u), Size(26 * u, 36 * u), CornerRadius(4 * u), style = line)
            }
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

package app.slabless.ui.grades

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import app.slabless.data.grading.SideImage
import app.slabless.grading.CardGeometry
import app.slabless.grading.Centering
import app.slabless.grading.EdgeLine
import app.slabless.grading.EdgeLines
import app.slabless.theme.SlablessTheme
import coil3.compose.AsyncImage
import kotlin.math.roundToInt

/** "60/40" for a percentage share, larger side first as graders write it. */
fun ratioText(percent: Double): String {
    val a = percent.roundToInt()
    return "${maxOf(a, 100 - a)}/${minOf(a, 100 - a)}"
}

/**
 * The flattened card (with a little of the table around it) and the measured lines: dashed
 * white lines on the card's edge, solid lines where the printed border ends. Lines are drawn from
 * the stored millimetres, so no extra image is stored for the overlay.
 */
@Composable
fun CenteringView(image: SideImage?, centering: Centering?, modifier: Modifier = Modifier, onZoom: (() -> Unit)? = null) {
    val margin = image?.margin ?: 0
    val lines = centering?.let { EdgeLines.of(it, margin) }
    if (onZoom == null || image == null) {
        EdgeLinesView(image, lines, selected = null, modifier = modifier, margin = margin)
        return
    }
    // tap to open it full screen ([PictureViewer])
    Box(modifier.clickable(onClickLabel = "Zoom in", role = Role.Button, onClick = onZoom)) {
        EdgeLinesView(image, lines, selected = null, modifier = Modifier.fillMaxWidth(), margin = margin)
        ZoomBadge(Modifier.align(Alignment.BottomEnd).padding(8.dp))
    }
}

/** Shared by the result and the editor: picture plus the eight lines, [selected] highlighted. */
@Composable
fun EdgeLinesView(image: SideImage?, lines: EdgeLines?, selected: EdgeLine?, modifier: Modifier = Modifier, margin: Int = lines?.margin ?: 0) {
    val colors = SlablessTheme.colors
    val w = CardGeometry.WIDTH_PX + 2f * margin
    val h = CardGeometry.HEIGHT_PX + 2f * margin
    Box(modifier.aspectRatio(w / h).clip(RoundedCornerShape(10.dp)).background(colors.border)) {
        if (image != null) {
            AsyncImage(image.file, contentDescription = null, contentScale = ContentScale.FillBounds, modifier = Modifier.fillMaxSize())
        }
        if (lines != null) {
            val inner = colors.primary
            // Card edges: dashed white, so they read differently from the border lines in
            // every theme (some themes use the same colour for primary and accent).
            val edge = Color.White
            Canvas(Modifier.fillMaxSize()) {
                val sx = size.width / w
                val sy = size.height / h
                EdgeLine.entries.forEach { line ->
                    val p = lines[line].toFloat()
                    val strong = line == selected
                    val color = if (line.outer) edge else inner
                    val width = when {
                        strong -> 4.dp.toPx()
                        line.outer -> 1.5.dp.toPx()
                        else -> 2.dp.toPx()
                    }
                    val dash = if (line.outer) PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx())) else null
                    if (line.vertical) haloLine(color, Offset(p * sx, 0f), Offset(p * sx, size.height), width, dash)
                    else haloLine(color, Offset(0f, p * sy), Offset(size.width, p * sy), width, dash)
                }
            }
        }
    }
}

private fun DrawScope.haloLine(color: Color, a: Offset, b: Offset, width: Float, dash: PathEffect?) {
    drawLine(Color.Black.copy(alpha = 0.7f), a, b, strokeWidth = width + 3.dp.toPx(), pathEffect = dash)
    drawLine(color, a, b, strokeWidth = width, pathEffect = dash)
}

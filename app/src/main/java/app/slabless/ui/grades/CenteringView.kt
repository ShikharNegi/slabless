package app.slabless.ui.grades

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import app.slabless.grading.CardGeometry
import app.slabless.grading.Centering
import app.slabless.theme.SlablessTheme
import coil3.compose.AsyncImage
import java.io.File
import kotlin.math.roundToInt

/** "60/40" for a percentage share, larger side first as graders write it. */
fun ratioText(percent: Double): String {
    val a = percent.roundToInt()
    return "${maxOf(a, 100 - a)}/${minOf(a, 100 - a)}"
}

/**
 * The flattened card with the measured inner border drawn on it. Lines are drawn from the
 * stored millimetres, so no extra image is stored for the overlay.
 */
@Composable
fun CenteringView(image: File?, centering: Centering?, modifier: Modifier = Modifier) {
    val colors = SlablessTheme.colors
    Box(modifier.aspectRatio((CardGeometry.WIDTH_MM / CardGeometry.HEIGHT_MM).toFloat()).clip(RoundedCornerShape(10.dp)).background(colors.border)) {
        if (image != null) {
            AsyncImage(image, contentDescription = null, contentScale = ContentScale.FillBounds, modifier = Modifier.fillMaxSize())
        }
        if (centering != null) {
            val line = colors.primary
            Canvas(Modifier.fillMaxSize()) {
                val x1 = (centering.leftMm / CardGeometry.WIDTH_MM * size.width).toFloat()
                val x2 = size.width - (centering.rightMm / CardGeometry.WIDTH_MM * size.width).toFloat()
                val y1 = (centering.topMm / CardGeometry.HEIGHT_MM * size.height).toFloat()
                val y2 = size.height - (centering.bottomMm / CardGeometry.HEIGHT_MM * size.height).toFloat()
                fun halo(a: Offset, b: Offset) {
                    drawLine(Color.Black.copy(alpha = 0.7f), a, b, strokeWidth = 5.dp.toPx())
                    drawLine(line, a, b, strokeWidth = 2.dp.toPx())
                }
                halo(Offset(x1, 0f), Offset(x1, size.height))
                halo(Offset(x2, 0f), Offset(x2, size.height))
                halo(Offset(0f, y1), Offset(size.width, y1))
                halo(Offset(0f, y2), Offset(size.width, y2))
            }
        }
    }
}

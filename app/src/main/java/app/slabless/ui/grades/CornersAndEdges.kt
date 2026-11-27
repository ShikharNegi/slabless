package app.slabless.ui.grades

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import app.slabless.grading.CardCorner
import app.slabless.grading.CardEdge
import app.slabless.grading.CardGeometry
import app.slabless.grading.ReportCrops
import app.slabless.grading.UnitRect
import app.slabless.theme.SlablessTheme
import kotlin.math.roundToInt

/** The four corners of a side, close up, like a grading report's corner section; with [grades] once scored. */
@Composable
fun CornerCrops(
    image: ImageBitmap,
    margin: Int,
    side: String,
    modifier: Modifier = Modifier,
    grades: Map<CardCorner, Int?> = emptyMap(),
    /** Tapping a crop opens the side's picture full screen, zoomed to that spot. */
    onZoom: ((UnitRect) -> Unit)? = null,
) {
    val colors = SlablessTheme.colors
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        CardCorner.entries.forEach { corner ->
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                val rect = ReportCrops.corner(corner, margin)
                Crop(
                    image, rect, margin, rotation = 0,
                    Modifier.fillMaxWidth().zoomable(onZoom, rect).semantics { contentDescription = "$side ${corner.label.lowercase()} corner" },
                )
                Text(corner.label, style = MaterialTheme.typography.labelSmall, color = colors.mutedText)
                // a key with no grade: that corner's close-up couldn't be lined up
                if (grades.containsKey(corner)) {
                    val g = grades[corner]
                    Text(
                        g?.toString() ?: "–", style = MaterialTheme.typography.titleSmall,
                        color = if (g == null) colors.mutedText else colors.text,
                        modifier = Modifier.semantics { contentDescription = g?.let { "Grade $it" } ?: "Not checked" },
                    )
                }
            }
        }
    }
}

/**
 * The four edges as long strips. Left and right are turned sideways so every strip reads the
 * same way: the card's edge along the top (the bottom edge along the bottom).
 */
@Composable
fun EdgeStrips(
    image: ImageBitmap,
    margin: Int,
    side: String,
    modifier: Modifier = Modifier,
    grades: Map<CardEdge, Int> = emptyMap(),
    onZoom: ((UnitRect) -> Unit)? = null,
) {
    val colors = SlablessTheme.colors
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        CardEdge.entries.forEach { edge ->
            val rotation = when (edge) {
                CardEdge.LEFT -> 90
                CardEdge.RIGHT -> -90
                else -> 0
            }
            val rect = ReportCrops.edge(edge, margin)
            Crop(
                image, rect, margin, rotation,
                Modifier.fillMaxWidth().zoomable(onZoom, rect).semantics { contentDescription = "$side ${edge.label.lowercase()} edge" },
            )
            Text(
                grades[edge]?.let { "${edge.label} · $it" } ?: edge.label,
                style = MaterialTheme.typography.labelSmall, color = colors.mutedText,
            )
        }
    }
}

/** Tappable when [onZoom] is set: opens the viewer on [rect]. */
private fun Modifier.zoomable(onZoom: ((UnitRect) -> Unit)?, rect: UnitRect): Modifier =
    if (onZoom == null) this else clickable(onClickLabel = "Zoom in", role = Role.Button) { onZoom(rect) }

/** A square crop of the saved picture around a finding, with the spot outlined. */
@Composable
fun FindingCrop(image: ImageBitmap, crop: UnitRect, spot: UnitRect, margin: Int, modifier: Modifier = Modifier) {
    val ring = SlablessTheme.colors.warning
    val scale = image.width / (CardGeometry.WIDTH_PX + 2.0 * margin)
    val src = IntOffset((crop.x * scale).roundToInt().coerceIn(0, image.width - 1), (crop.y * scale).roundToInt().coerceIn(0, image.height - 1))
    val srcSize = IntSize(
        (crop.width * scale).roundToInt().coerceIn(1, image.width - src.x),
        (crop.height * scale).roundToInt().coerceIn(1, image.height - src.y),
    )
    Canvas(modifier.aspectRatio(srcSize.width.toFloat() / srcSize.height).clip(RoundedCornerShape(6.dp))) {
        draw(image, src, srcSize, IntSize(size.width.roundToInt(), size.height.roundToInt()))
        val k = size.width / crop.width.toFloat()
        val pad = 1.5f * CardGeometry.PX_PER_MM.toFloat() * k
        drawRoundRect(
            ring,
            topLeft = Offset(((spot.x - crop.x).toFloat() * k) - pad, ((spot.y - crop.y).toFloat() * k) - pad),
            size = androidx.compose.ui.geometry.Size(spot.width.toFloat() * k + 2 * pad, spot.height.toFloat() * k + 2 * pad),
            cornerRadius = androidx.compose.ui.geometry.CornerRadius(pad, pad),
            style = androidx.compose.ui.graphics.drawscope.Stroke(width = 2.dp.toPx()),
        )
    }
}

/** Draws [rect] (picture units) of [image], turned by [rotation] degrees (0, 90 or -90). */
@Composable
private fun Crop(image: ImageBitmap, rect: UnitRect, margin: Int, rotation: Int, modifier: Modifier) {
    val scale = image.width / (CardGeometry.WIDTH_PX + 2.0 * margin)
    val src = IntOffset((rect.x * scale).roundToInt(), (rect.y * scale).roundToInt())
    val srcSize = IntSize(
        (rect.width * scale).roundToInt().coerceIn(1, image.width - src.x),
        (rect.height * scale).roundToInt().coerceIn(1, image.height - src.y),
    )
    val ratio = if (rotation == 0) srcSize.width.toFloat() / srcSize.height else srcSize.height.toFloat() / srcSize.width
    Canvas(modifier.aspectRatio(ratio).clip(RoundedCornerShape(6.dp))) {
        when (rotation) {
            0 -> draw(image, src, srcSize, IntSize(size.width.roundToInt(), size.height.roundToInt()))
            // Quarter turns: the picture is drawn into a box of swapped size, then turned.
            90 -> translate(left = size.width) {
                rotate(90f, pivot = Offset.Zero) { draw(image, src, srcSize, IntSize(size.height.roundToInt(), size.width.roundToInt())) }
            }
            else -> translate(top = size.height) {
                rotate(-90f, pivot = Offset.Zero) { draw(image, src, srcSize, IntSize(size.height.roundToInt(), size.width.roundToInt())) }
            }
        }
    }
}

private fun DrawScope.draw(image: ImageBitmap, src: IntOffset, srcSize: IntSize, dstSize: IntSize) =
    drawImage(image, srcOffset = src, srcSize = srcSize, dstSize = dstSize)

package app.slabless.ui.grades

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import app.slabless.grading.CardCorner
import app.slabless.grading.CardFace
import app.slabless.grading.CardGeometry
import app.slabless.grading.EdgeLine
import app.slabless.grading.EdgeLines
import app.slabless.grading.ReportCrops
import app.slabless.grading.UnitRect
import app.slabless.theme.SlablessTheme
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Which side's picture to open full screen, centred on [focus] (picture units) at [zoom] (1 = whole picture),
 * with [rings] around spots of interest (the surface check's possible marks).
 */
data class ZoomTarget(val face: CardFace, val focus: UnitRect? = null, val zoom: Float = 1f, val rings: List<UnitRect> = emptyList())

/** The saved pictures are ~10 px per mm: past this the picture only gets blurrier. */
const val MAX_ZOOM = 5f

/** The corner chips (and a tapped corner crop) open a corner at this zoom... */
const val CORNER_ZOOM = 3.5f

/** ...a tapped edge strip its edge at this one (the strip is long, so less). */
const val EDGE_ZOOM = 2f

/**
 * Where the picture sits in the viewer: [cx]/[cy] is the picture point (picture units) at the view's centre,
 * [zoom] 1 = the whole picture fitted. Pure, so panning and pinching can be tested.
 */
data class ViewerTransform(val cx: Double, val cy: Double, val zoom: Float) {
    /** Screen px per picture unit for a view of [viewW] × [viewH] px showing a [w] × [h] unit picture. */
    fun scale(viewW: Float, viewH: Float, w: Double, h: Double): Double = min(viewW / w, viewH / h) * zoom

    /** Keeps the picture covering the view where it's bigger than it, centred where it's smaller. */
    fun clamped(viewW: Float, viewH: Float, w: Double, h: Double): ViewerTransform {
        val k = scale(viewW, viewH, w, h)
        fun axis(c: Double, view: Float, size: Double): Double {
            val half = view / 2 / k
            return if (size <= 2 * half) size / 2 else c.coerceIn(half, size - half)
        }
        return copy(cx = axis(cx, viewW, w), cy = axis(cy, viewH, h))
    }

    /** Pinch by [factor] about the screen point [centroid] (px from the view's top left), then drag by [pan] px. */
    fun gesture(centroid: Offset, pan: Offset, factor: Float, viewW: Float, viewH: Float, w: Double, h: Double): ViewerTransform {
        val k = scale(viewW, viewH, w, h)
        // the picture point under the fingers stays under them while zooming
        val ux = cx + (centroid.x - viewW / 2) / k
        val uy = cy + (centroid.y - viewH / 2) / k
        val next = copy(zoom = (zoom * factor).coerceIn(1f, MAX_ZOOM))
        val k2 = next.scale(viewW, viewH, w, h)
        return next.copy(
            cx = ux - (centroid.x - viewW / 2) / k2 - pan.x / k2,
            cy = uy - (centroid.y - viewH / 2) / k2 - pan.y / k2,
        ).clamped(viewW, viewH, w, h)
    }

    companion object {
        fun of(target: ZoomTarget, w: Double, h: Double): ViewerTransform {
            val f = target.focus
            return ViewerTransform(f?.let { it.x + it.width / 2 } ?: (w / 2), f?.let { it.y + it.height / 2 } ?: (h / 2), target.zoom.coerceIn(1f, MAX_ZOOM))
        }
    }
}

/**
 * A side's saved picture full screen on black (approved mockup): pinch or double-tap to zoom (up to
 * [MAX_ZOOM]), drag to look around, the measured lines on top (thin at any zoom, can be switched off),
 * [rings] around spots of interest, and chips that jump to each corner. Close (or Back) returns.
 *
 * Android note: shown in a full-screen Compose `Dialog` by the result page, so Back closes it and the page
 * keeps its scroll position underneath.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PictureViewer(
    image: ImageBitmap,
    margin: Int,
    title: String,
    subtitle: String?,
    lines: EdgeLines?,
    start: ZoomTarget,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    rings: List<UnitRect> = emptyList(),
) {
    val colors = SlablessTheme.colors
    val w = CardGeometry.WIDTH_PX + 2.0 * margin
    val h = CardGeometry.HEIGHT_PX + 2.0 * margin
    var transform by remember(start) { mutableStateOf(ViewerTransform.of(start, w, h)) }
    var showLines by rememberSaveable { mutableStateOf(true) }
    var topBar by remember { mutableFloatStateOf(0f) }
    var bottomPanel by remember { mutableFloatStateOf(0f) }
    val scrim = Color.Black.copy(alpha = 0.72f)
    val density = LocalDensity.current

    BoxWithConstraints(modifier.fillMaxSize().background(Color.Black)) {
        val viewW = with(density) { maxWidth.toPx() }
        // The picture is fitted, centred and kept in view within the part between the top bar and the bottom
        // panel (it still shows faintly under them): measured once they're laid out.
        val viewH = (with(density) { maxHeight.toPx() } - topBar - bottomPanel).coerceAtLeast(1f)
        val top = topBar
        val shown = transform.clamped(viewW, viewH, w, h)
        run {
            Canvas(
                Modifier
                    .fillMaxSize()
                    .semantics { contentDescription = "$title picture, zoomed ${"%.1f".format(shown.zoom)}×" }
                    .pointerInput(viewW, viewH, top) {
                        detectTransformGestures { centroid, pan, zoom, _ ->
                            transform = transform.clamped(viewW, viewH, w, h).gesture(centroid - Offset(0f, top), pan, zoom, viewW, viewH, w, h)
                        }
                    }
                    .pointerInput(viewW, viewH, top) {
                        detectTapGestures(onDoubleTap = { at ->
                            val t = transform.clamped(viewW, viewH, w, h)
                            transform = if (t.zoom > 1.5f) {
                                ViewerTransform(w / 2, h / 2, 1f)
                            } else {
                                t.gesture(at - Offset(0f, top), Offset.Zero, 2.5f / t.zoom, viewW, viewH, w, h)
                            }
                        })
                    },
            ) {
                val k = shown.scale(viewW, viewH, w, h)
                fun sx(u: Double) = (viewW / 2 + (u - shown.cx) * k).toFloat()
                fun sy(v: Double) = (top + viewH / 2 + (v - shown.cy) * k).toFloat()
                drawImage(
                    image, srcOffset = IntOffset.Zero, srcSize = IntSize(image.width, image.height),
                    dstOffset = IntOffset(sx(0.0).roundToInt(), sy(0.0).roundToInt()),
                    dstSize = IntSize((w * k).roundToInt(), (h * k).roundToInt()),
                )
                if (showLines && lines != null) {
                    EdgeLine.entries.forEach { line ->
                        val p = lines[line]
                        val color = if (line.outer) Color.White else colors.primary
                        val width = (if (line.outer) 1.5f else 2f) * density.density
                        val dash = if (line.outer) PathEffect.dashPathEffect(floatArrayOf(6 * density.density, 4 * density.density)) else null
                        val (a, b) = if (line.vertical) Offset(sx(p), 0f) to Offset(sx(p), size.height) else Offset(0f, sy(p)) to Offset(size.width, sy(p))
                        drawLine(Color.Black.copy(alpha = 0.7f), a, b, strokeWidth = width + 3 * density.density, pathEffect = dash)
                        drawLine(color, a, b, strokeWidth = width, pathEffect = dash)
                    }
                }
                rings.forEach { r ->
                    val pad = 4 * density.density
                    drawRoundRect(
                        RING_COLOR, topLeft = Offset(sx(r.x) - pad, sy(r.y) - pad),
                        size = Size((r.width * k).toFloat() + 2 * pad, (r.height * k).toFloat() + 2 * pad),
                        cornerRadius = CornerRadius(2 * pad), style = Stroke(2 * density.density),
                    )
                }
            }
        }

        Row(
            Modifier.fillMaxWidth().onSizeChanged { topBar = it.height.toFloat() }.background(scrim).padding(horizontal = 4.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onClose) { Icon(Icons.Filled.Close, contentDescription = "Close", tint = Color.White) }
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium, color = Color.White)
                subtitle?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = Color.White) }
            }
            Text(
                "%.1f×".format(shown.zoom),
                style = MaterialTheme.typography.labelLarge, color = Color.White,
                modifier = Modifier.padding(end = 12.dp).background(Color.White.copy(alpha = 0.14f), RoundedCornerShape(12.dp)).padding(horizontal = 10.dp, vertical = 4.dp),
            )
        }

        Column(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().onSizeChanged { bottomPanel = it.height.toFloat() }.background(scrim).padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)) {
                CardCorner.entries.forEach { corner ->
                    val rect = ReportCrops.corner(corner, margin)
                    val target = ViewerTransform.of(ZoomTarget(start.face, rect, CORNER_ZOOM), w, h).clamped(viewW, viewH, w, h)
                    val here = kotlin.math.abs(shown.zoom - target.zoom) < 0.05f &&
                        kotlin.math.abs(shown.cx - target.cx) < 1 && kotlin.math.abs(shown.cy - target.cy) < 1
                    TextButton(
                        onClick = { transform = ViewerTransform.of(ZoomTarget(start.face, rect, CORNER_ZOOM), w, h) },
                        modifier = Modifier
                            .heightIn(min = 44.dp)
                            .then(if (here) Modifier.background(colors.primary, RoundedCornerShape(22.dp)) else Modifier.border(1.dp, Color.White.copy(alpha = 0.6f), RoundedCornerShape(22.dp))),
                    ) { Text(corner.label, color = if (here) colors.onPrimary else Color.White) }
                }
            }
            if (lines != null) {
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(value = showLines, role = Role.Switch, onValueChange = { showLines = it }),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Show the measured lines", color = Color.White, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                    Switch(
                        checked = showLines, onCheckedChange = null,
                        colors = SwitchDefaults.colors(checkedTrackColor = colors.primary, checkedThumbColor = colors.onPrimary),
                    )
                }
            }
            Text(
                "Pinch or double-tap to zoom, drag to look around.",
                style = MaterialTheme.typography.bodySmall, color = Color.White,
                modifier = Modifier.align(Alignment.CenterHorizontally),
            )
        }
    }
}

/** Rings around spots in the viewer: the same yellow as the surface check's numbered rings. */
private val RING_COLOR = Color(0xFFFFD54A)

/** A small "Tap to zoom" badge for the corner of a picture that opens the viewer. */
@Composable
fun ZoomBadge(modifier: Modifier = Modifier) {
    Row(
        modifier.background(Color.Black.copy(alpha = 0.72f), RoundedCornerShape(16.dp)).padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Canvas(Modifier.size(14.dp)) {
            val s = size.width
            val stroke = Stroke(1.8f * density)
            drawCircle(Color.White, s * 0.32f, Offset(s * 0.42f, s * 0.42f), style = stroke)
            drawLine(Color.White, Offset(s * 0.66f, s * 0.66f), Offset(s * 0.95f, s * 0.95f), 1.8f * density)
            drawLine(Color.White, Offset(s * 0.42f, s * 0.28f), Offset(s * 0.42f, s * 0.56f), 1.8f * density)
            drawLine(Color.White, Offset(s * 0.28f, s * 0.42f), Offset(s * 0.56f, s * 0.42f), 1.8f * density)
        }
        Text("Tap to zoom", style = MaterialTheme.typography.labelMedium, color = Color.White)
    }
}

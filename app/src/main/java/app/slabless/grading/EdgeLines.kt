package app.slabless.grading

import kotlin.math.abs

/** The eight lines of a centering measurement: the card's edge and the inner border, per side. */
enum class EdgeLine(val label: String, val vertical: Boolean, val outer: Boolean) {
    OUTER_LEFT("Card edge, left", true, true),
    OUTER_RIGHT("Card edge, right", true, true),
    OUTER_TOP("Card edge, top", false, true),
    OUTER_BOTTOM("Card edge, bottom", false, true),
    INNER_LEFT("Border, left", true, false),
    INNER_RIGHT("Border, right", true, false),
    INNER_TOP("Border, top", false, false),
    INNER_BOTTOM("Border, bottom", false, false),
}

/**
 * Positions of the eight [EdgeLine]s in a saved result picture, in picture units of
 * [CardGeometry.PX_PER_MM] (the picture is [width] × [height] units, whatever its pixel size).
 * Pure Kotlin so the editor's maths is unit-tested without Android or OpenCV.
 */
data class EdgeLines(
    val margin: Int,
    val outerLeft: Double,
    val outerRight: Double,
    val outerTop: Double,
    val outerBottom: Double,
    val innerLeft: Double,
    val innerRight: Double,
    val innerTop: Double,
    val innerBottom: Double,
) {
    val width: Double get() = CardGeometry.WIDTH_PX + 2.0 * margin
    val height: Double get() = CardGeometry.HEIGHT_PX + 2.0 * margin

    operator fun get(line: EdgeLine): Double = when (line) {
        EdgeLine.OUTER_LEFT -> outerLeft
        EdgeLine.OUTER_RIGHT -> outerRight
        EdgeLine.OUTER_TOP -> outerTop
        EdgeLine.OUTER_BOTTOM -> outerBottom
        EdgeLine.INNER_LEFT -> innerLeft
        EdgeLine.INNER_RIGHT -> innerRight
        EdgeLine.INNER_TOP -> innerTop
        EdgeLine.INNER_BOTTOM -> innerBottom
    }

    /** Moves [line] to [position], kept inside the picture and in order (edge, border, border, edge). */
    fun moved(line: EdgeLine, position: Double): EdgeLines {
        val gap = 2.0 // 0.2 mm
        return when (line) {
            EdgeLine.OUTER_LEFT -> copy(outerLeft = position.coerceIn(0.0, innerLeft - gap))
            EdgeLine.INNER_LEFT -> copy(innerLeft = position.coerceIn(outerLeft + gap, innerRight - gap))
            EdgeLine.INNER_RIGHT -> copy(innerRight = position.coerceIn(innerLeft + gap, outerRight - gap))
            EdgeLine.OUTER_RIGHT -> copy(outerRight = position.coerceIn(innerRight + gap, width))
            EdgeLine.OUTER_TOP -> copy(outerTop = position.coerceIn(0.0, innerTop - gap))
            EdgeLine.INNER_TOP -> copy(innerTop = position.coerceIn(outerTop + gap, innerBottom - gap))
            EdgeLine.INNER_BOTTOM -> copy(innerBottom = position.coerceIn(innerTop + gap, outerBottom - gap))
            EdgeLine.OUTER_BOTTOM -> copy(outerBottom = position.coerceIn(innerBottom + gap, height))
        }
    }

    /** The line nearest to (x, y) within [tolerance] units, or null. */
    fun nearest(x: Double, y: Double, tolerance: Double): EdgeLine? =
        EdgeLine.entries
            .map { it to abs((if (it.vertical) x else y) - this[it]) }
            .filter { it.second <= tolerance }
            .minByOrNull { it.second }
            ?.first

    /**
     * Border widths in mm. The card's edges are 63 × 88 mm apart, which also corrects a
     * slightly wrong scale after the user moved an edge.
     */
    fun centering(): Centering {
        val pxPerMmX = (outerRight - outerLeft) / CardGeometry.WIDTH_MM
        val pxPerMmY = (outerBottom - outerTop) / CardGeometry.HEIGHT_MM
        return Centering(
            leftMm = (innerLeft - outerLeft) / pxPerMmX,
            rightMm = (outerRight - innerRight) / pxPerMmX,
            topMm = (innerTop - outerTop) / pxPerMmY,
            bottomMm = (outerBottom - innerBottom) / pxPerMmY,
            confidence = 1.0,
        )
    }

    /** True when the card's edges are no longer where the saved picture has them. */
    val edgesMoved: Boolean
        get() = listOf(outerLeft - margin, outerRight - (margin + CardGeometry.WIDTH_PX), outerTop - margin, outerBottom - (margin + CardGeometry.HEIGHT_PX))
            .any { abs(it) > 0.5 }

    /**
     * How to redraw the picture so the card's edges are back at their standard place:
     * picture x' = x * scaleX + offsetX (same for y).
     */
    fun recrop(): Recrop {
        val sx = CardGeometry.WIDTH_PX / (outerRight - outerLeft)
        val sy = CardGeometry.HEIGHT_PX / (outerBottom - outerTop)
        return Recrop(sx, margin - outerLeft * sx, sy, margin - outerTop * sy)
    }

    data class Recrop(val scaleX: Double, val offsetX: Double, val scaleY: Double, val offsetY: Double)

    companion object {
        /** Lines for a saved [centering] on a picture with [margin] units around the card. */
        fun of(centering: Centering, margin: Int): EdgeLines {
            val m = margin.toDouble()
            val px = CardGeometry.PX_PER_MM
            return EdgeLines(
                margin = margin,
                outerLeft = m,
                outerRight = m + CardGeometry.WIDTH_PX,
                outerTop = m,
                outerBottom = m + CardGeometry.HEIGHT_PX,
                innerLeft = m + centering.leftMm * px,
                innerRight = m + CardGeometry.WIDTH_PX - centering.rightMm * px,
                innerTop = m + centering.topMm * px,
                innerBottom = m + CardGeometry.HEIGHT_PX - centering.bottomMm * px,
            )
        }
    }
}

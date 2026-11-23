package app.slabless.grading

/** The card's corners and edges, as a grading report names them. */
enum class CardCorner(val label: String) {
    TOP_LEFT("Top left"), TOP_RIGHT("Top right"), BOTTOM_LEFT("Bottom left"), BOTTOM_RIGHT("Bottom right"),
}

enum class CardEdge(val label: String) { TOP("Top"), BOTTOM("Bottom"), LEFT("Left"), RIGHT("Right") }

/** A rectangle in picture units ([CardGeometry.PX_PER_MM] per mm). */
data class UnitRect(val x: Double, val y: Double, val width: Double, val height: Double)

/**
 * Where the corner close-ups and edge strips of a report come from in a saved side picture
 * (card plus [margin] units of table around it). Each includes a little of the table, so the
 * card's outline, and any whitening or chips along it, are visible.
 */
object ReportCrops {
    /** Corner crops are 12 mm squares with the corner 3 mm in from two sides. */
    private const val CORNER = 120.0
    private const val OUTSIDE = 30.0
    /** Edge strips: 3 mm of table and 6 mm of card. */
    private const val INSIDE = 60.0

    fun corner(corner: CardCorner, margin: Int): UnitRect {
        val m = margin.toDouble()
        val left = m - OUTSIDE
        val right = m + CardGeometry.WIDTH_PX + OUTSIDE - CORNER
        val top = m - OUTSIDE
        val bottom = m + CardGeometry.HEIGHT_PX + OUTSIDE - CORNER
        val r = when (corner) {
            CardCorner.TOP_LEFT -> UnitRect(left, top, CORNER, CORNER)
            CardCorner.TOP_RIGHT -> UnitRect(right, top, CORNER, CORNER)
            CardCorner.BOTTOM_LEFT -> UnitRect(left, bottom, CORNER, CORNER)
            CardCorner.BOTTOM_RIGHT -> UnitRect(right, bottom, CORNER, CORNER)
        }
        return clamp(r, margin)
    }

    fun edge(edge: CardEdge, margin: Int): UnitRect {
        val m = margin.toDouble()
        val w = CardGeometry.WIDTH_PX.toDouble()
        val h = CardGeometry.HEIGHT_PX.toDouble()
        val depth = OUTSIDE + INSIDE
        val r = when (edge) {
            CardEdge.TOP -> UnitRect(m - OUTSIDE, m - OUTSIDE, w + 2 * OUTSIDE, depth)
            CardEdge.BOTTOM -> UnitRect(m - OUTSIDE, m + h - INSIDE, w + 2 * OUTSIDE, depth)
            CardEdge.LEFT -> UnitRect(m - OUTSIDE, m - OUTSIDE, depth, h + 2 * OUTSIDE)
            CardEdge.RIGHT -> UnitRect(m + w - INSIDE, m - OUTSIDE, depth, h + 2 * OUTSIDE)
        }
        return clamp(r, margin)
    }

    /** Keeps [r] inside the picture (older pictures have little or no margin). */
    private fun clamp(r: UnitRect, margin: Int): UnitRect {
        val pw = CardGeometry.WIDTH_PX + 2.0 * margin
        val ph = CardGeometry.HEIGHT_PX + 2.0 * margin
        val x0 = r.x.coerceIn(0.0, pw)
        val y0 = r.y.coerceIn(0.0, ph)
        val x1 = (r.x + r.width).coerceIn(0.0, pw)
        val y1 = (r.y + r.height).coerceIn(0.0, ph)
        return UnitRect(x0, y0, x1 - x0, y1 - y0)
    }
}

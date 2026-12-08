package app.slabless.grading

import kotlin.math.min

/** Kinds of flaw a user can add by hand ("Add a flaw"): what the app can't (yet) find itself. */
enum class FlawType(val label: String) {
    SCRATCH("Scratch"),
    DENT("Dent"),
    CREASE("Crease or bend"),
    WHITENING("Whitening or chip"),
}

enum class FlawSeverity(val label: String) { LIGHT("Light"), CLEAR("Clear") }

/**
 * A flaw the user marked on a side's picture, at mm from that side's top-left corner (as seen), or a
 * possible mark the surface check found that they [confirmed] (graded the same way).
 */
data class UserFlaw(
    val face: CardFace,
    val type: FlawType,
    val severity: FlawSeverity,
    val xMm: Double,
    val yMm: Double,
    val confirmed: Boolean = false,
)

/** The user's answer about a possible mark from the surface check. */
enum class SurfaceVerdict { FLAW, NOT_A_FLAW, UNSURE }

/**
 * [mark]: its index in that side's possible marks; [type]/[severity] for a [SurfaceVerdict.FLAW]. [remembered]: given
 * by the app, not the user: a back mark on a spot the user called Not a flaw on earlier cards ([RememberedSpots]).
 */
data class SurfaceAnswer(
    val face: CardFace,
    val mark: Int,
    val verdict: SurfaceVerdict,
    val type: FlawType? = null,
    val severity: FlawSeverity? = null,
    val remembered: Boolean = false,
)

/** A detected mark the user said is not a flaw: which close-up it came from and where in it. */
data class DismissedMark(val face: CardFace, val corner: CardCorner, val xMm: Double, val yMm: Double) {
    fun matches(face: CardFace, corner: CardCorner, m: FlawMark) =
        this.face == face && this.corner == corner && kotlin.math.abs(m.xMm - xMm) < SAME_MM && kotlin.math.abs(m.yMm - yMm) < SAME_MM

    companion object {
        private const val SAME_MM = 0.15
        fun of(face: CardFace, corner: CardCorner, m: FlawMark) = DismissedMark(face, corner, m.xMm, m.yMm)
    }
}

/** Where on the card a hand-added flaw is, which decides what it counts against. */
sealed interface FlawPlace {
    data class Corner(val corner: CardCorner) : FlawPlace
    data class Edge(val edge: CardEdge) : FlawPlace
    data object Surface : FlawPlace
}

object UserFlaws {
    /** Within this of two edges a flaw is at the corner, within [EDGE_MM] of one it's on that edge. */
    private const val CORNER_MM = 4.0
    private const val EDGE_MM = 3.0

    fun place(f: UserFlaw): FlawPlace {
        val left = f.xMm
        val right = CardGeometry.WIDTH_MM - f.xMm
        val top = f.yMm
        val bottom = CardGeometry.HEIGHT_MM - f.yMm
        val nearX = min(left, right)
        val nearY = min(top, bottom)
        if (nearX < CORNER_MM && nearY < CORNER_MM) {
            val corner = when {
                top <= bottom && left <= right -> CardCorner.TOP_LEFT
                top <= bottom -> CardCorner.TOP_RIGHT
                left <= right -> CardCorner.BOTTOM_LEFT
                else -> CardCorner.BOTTOM_RIGHT
            }
            return FlawPlace.Corner(corner)
        }
        if (min(nearX, nearY) < EDGE_MM) {
            val edge = when (minOf(left, right, top, bottom)) {
                left -> CardEdge.LEFT
                right -> CardEdge.RIGHT
                top -> CardEdge.TOP
                else -> CardEdge.BOTTOM
            }
            return FlawPlace.Edge(edge)
        }
        return FlawPlace.Surface
    }

    /**
     * What one hand-added flaw holds its spot to, on the same 1–10 scale. Rough public grading
     * conventions: a crease or bend weighs most, then dents, then scratches; light whitening least.
     */
    fun grade(type: FlawType, severity: FlawSeverity): Int = when (type) {
        FlawType.CREASE -> if (severity == FlawSeverity.LIGHT) 6 else 4
        FlawType.DENT -> if (severity == FlawSeverity.LIGHT) 7 else 5
        FlawType.SCRATCH -> if (severity == FlawSeverity.LIGHT) 8 else 6
        FlawType.WHITENING -> if (severity == FlawSeverity.LIGHT) 9 else 7
    }

    fun describe(f: UserFlaw): String {
        val where = when (val p = place(f)) {
            is FlawPlace.Corner -> "${p.corner.label.lowercase()} corner"
            is FlawPlace.Edge -> "${p.edge.label.lowercase()} edge"
            FlawPlace.Surface -> "surface"
        }
        return "${f.face.label} $where: ${f.severity.label.lowercase()} ${f.type.label.lowercase()} (${if (f.confirmed) "you confirmed it" else "added by you"})"
    }
}

/** Where a hand-added flaw is on the saved side picture, and a square crop around it (picture units). */
object UserFlawPicture {
    fun around(f: UserFlaw, margin: Int, cropMm: Double = 10.0): Pair<UnitRect, UnitRect> {
        val u = CardGeometry.PX_PER_MM
        val spot = UnitRect(margin + (f.xMm - 1) * u, margin + (f.yMm - 1) * u, 2 * u, 2 * u)
        val side = cropMm * u
        val maxX = CardGeometry.WIDTH_PX + 2.0 * margin - side
        val maxY = CardGeometry.HEIGHT_PX + 2.0 * margin - side
        val x = (margin + f.xMm * u - side / 2).coerceIn(0.0, maxX)
        val y = (margin + f.yMm * u - side / 2).coerceIn(0.0, maxY)
        return spot to UnitRect(x, y, side, side)
    }

    /** The card position (mm) of a point on the picture, or null outside the card. */
    fun toCardMm(xUnits: Double, yUnits: Double, margin: Int): Pair<Double, Double>? {
        val u = CardGeometry.PX_PER_MM
        val x = (xUnits - margin) / u
        val y = (yUnits - margin) / u
        if (x < 0 || y < 0 || x > CardGeometry.WIDTH_MM || y > CardGeometry.HEIGHT_MM) return null
        return x to y
    }
}

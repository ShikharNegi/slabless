package app.slabless.grading

import kotlin.math.abs
import kotlin.math.hypot

/**
 * A spot on card backs the user called "Not a flaw" and asked to remember (mockup approved Dec 2026). Every back
 * prints the same design, so the surface check flags the same few places in its soft streaks on card after card;
 * a later back's mark here starts as "Seen before, not a flaw" ([RememberedSpots.matching]). Fronts differ from
 * card to card and are never remembered.
 */
data class RememberedSpot(
    /** Centre, mm from the back's top-left corner, as the picture it was answered on showed it. */
    val xMm: Double,
    val yMm: Double,
    /** Direction of the line, 0–180° (as [SurfaceMark.angleDeg]). */
    val angleDeg: Double,
    /** Cards the user called a mark here Not a flaw on. */
    val cards: Int,
    /** When that last happened (epoch ms). */
    val lastMillis: Long,
)

object RememberedSpots {
    /** A mark this close to a spot, running the same way, is the same print (backs line up to well within this). */
    const val SAME_MM = 1.5
    const val SAME_DEG = 20.0

    /** The spot [m] falls on, if any: as recorded, or with the card turned round (backs are often filmed upside down). */
    fun matching(spots: List<RememberedSpot>, m: SurfaceMark): RememberedSpot? = spots.firstOrNull { s ->
        sameWay(s.angleDeg, m.angleDeg) && (near(s, m.xMm, m.yMm) || near(s, CardGeometry.WIDTH_MM - m.xMm, CardGeometry.HEIGHT_MM - m.yMm))
    }

    /** [spots] with [m] counted as Not a flaw once more: its spot's count goes up, or it becomes a new spot. */
    fun remember(spots: List<RememberedSpot>, m: SurfaceMark, now: Long): List<RememberedSpot> {
        val found = matching(spots, m) ?: return spots + RememberedSpot(m.xMm, m.yMm, m.angleDeg, 1, now)
        return spots.map { if (it === found) it.copy(cards = it.cards + 1, lastMillis = now) else it }
    }

    /** "Line, upright" / "Line, across" / "Line, slanting". */
    fun describe(s: RememberedSpot): String {
        val a = ((s.angleDeg % 180) + 180) % 180
        return when {
            abs(a - 90) <= 25 -> "Line, upright"
            a <= 25 || a >= 155 -> "Line, across"
            else -> "Line, slanting"
        }
    }

    private fun near(s: RememberedSpot, x: Double, y: Double) = hypot(s.xMm - x, s.yMm - y) <= SAME_MM

    private fun sameWay(a: Double, b: Double): Boolean {
        val d = abs(((a - b) % 180 + 180) % 180)
        return minOf(d, 180 - d) <= SAME_DEG
    }
}

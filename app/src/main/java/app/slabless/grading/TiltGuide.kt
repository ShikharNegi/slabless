package app.slabless.grading

import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.sqrt

/** The 8 ways to tilt the phone over the card, as seen on screen; [angleDeg]: 0 = right, 90 = top. */
enum class TiltDirection(val label: String, val angleDeg: Double) {
    TOP("top", 90.0),
    TOP_RIGHT("top right", 45.0),
    RIGHT("right", 0.0),
    BOTTOM_RIGHT("bottom right", -45.0),
    BOTTOM("bottom", -90.0),
    BOTTOM_LEFT("bottom left", -135.0),
    LEFT("left", 180.0),
    TOP_LEFT("top left", 135.0),
}

/**
 * How far the phone leans now, compared with how it was held when recording started, and which of
 * the 8 [TiltDirection]s have been covered. [leanX]/[leanY]: toward the screen's right/top, in units
 * of the [threshold] (1.0 = just enough to count), so the dial can draw the dot directly.
 */
data class TiltProgress(
    val done: Set<TiltDirection>,
    val leanX: Double = 0.0,
    val leanY: Double = 0.0,
) {
    val count: Int get() = done.size
    val allDone: Boolean get() = done.size == TiltDirection.entries.size

    /**
     * The direction to aim for next: of those still missing, the one nearest to where the phone leans
     * now (so one smooth circle covers them all), or the first missing one going round from the top
     * while the phone is still level.
     */
    val next: TiltDirection?
        get() {
            val missing = TiltDirection.entries.filter { it !in done }
            if (missing.isEmpty()) return null
            if (hypot(leanX, leanY) < 0.3) return missing.first()
            val now = Math.toDegrees(atan2(leanY, leanX))
            return missing.minBy { angleBetween(it.angleDeg, now) }
        }

    /** What to tell the user at the top of the screen. */
    val prompt: String
        get() {
            val n = next ?: return "Got every direction"
            return if (TiltDirection.entries.size - count == 1) "Last one: tilt toward the ${n.label}" else "Now tilt toward the ${n.label}"
        }

    companion object {
        val EMPTY = TiltProgress(emptySet())

        /** Smallest angle between two directions, degrees (0..180). */
        fun angleBetween(a: Double, b: Double): Double = abs(((a - b) % 360 + 540) % 360 - 180)
    }
}

/**
 * Tilt guidance from the motion sensor: why it exists and how it works.
 *
 * A scratch only shines when the torch's reflection crosses it at the right angle for its direction, so
 * the recording has to tilt the phone every way, diagonals included (recordings that covered only some
 * directions missed real scratches). The camera's own live check can't run next to 4K video on every
 * phone; the motion sensor costs no camera stream.
 *
 * Fed with the "up" direction in the phone's coordinates (gravity sensor, or a smoothed accelerometer):
 * x toward the screen's right, y toward its top, z out of the screen. The lean is how far the screen's
 * normal has swung from where it was at the start, toward the screen's right/top. Turning the phone
 * flat on the spot (around the vertical) doesn't change it, which is what we want: that isn't a tilt.
 * A direction counts once the phone has leaned at least [thresholdDeg] within 22.5° of it for
 * [needSamples] readings in a row (one stray reading from a bump doesn't count). Pure Kotlin.
 */
class TiltGuide(
    private val thresholdDeg: Double = 10.0,
    private val needSamples: Int = 3,
    /** Readings averaged for the starting position. */
    private val startSamples: Int = 5,
) {
    private val done = LinkedHashSet<TiltDirection>()
    private var startX = 0.0
    private var startY = 0.0
    private var started = 0
    private var streakDir: TiltDirection? = null
    private var streak = 0
    var progress: TiltProgress = TiltProgress.EMPTY
        private set

    /** One reading of the up vector in screen coordinates (any length). */
    fun add(upX: Double, upY: Double, upZ: Double): TiltProgress {
        val len = sqrt(upX * upX + upY * upY + upZ * upZ)
        if (len < 1e-6) return progress
        // The screen's normal leans toward the top when the up vector, seen from the phone, moves
        // toward its bottom (the phone's top edge dips): lean = -(up's x, y).
        val x = -upX / len
        val y = -upY / len
        if (started < startSamples) {
            startX = (startX * started + x) / (started + 1)
            startY = (startY * started + y) / (started + 1)
            started++
            return progress
        }
        val dx = x - startX
        val dy = y - startY
        val leanDeg = Math.toDegrees(asin(hypot(dx, dy).coerceAtMost(1.0)))
        val dir = if (leanDeg >= thresholdDeg) {
            val angle = Math.toDegrees(atan2(dy, dx))
            TiltDirection.entries.first { TiltProgress.angleBetween(it.angleDeg, angle) <= 22.5 }
        } else {
            null
        }
        if (dir != null && dir == streakDir) streak++ else { streakDir = dir; streak = if (dir != null) 1 else 0 }
        if (dir != null && streak >= needSamples) done += dir
        val scale = if (leanDeg > 0) leanDeg / thresholdDeg / hypot(dx, dy) else 0.0
        progress = TiltProgress(done.toSet(), dx * scale, dy * scale)
        return progress
    }

    companion object {
        /**
         * The phone's sensor axes are fixed to its natural (portrait) orientation; when the screen is
         * turned, they are remapped so x/y follow what the user sees. [rotationQuarters]: the display's
         * rotation in quarter turns (Surface.ROTATION_0..270 = 0..3).
         */
        fun toScreen(x: Double, y: Double, rotationQuarters: Int): Pair<Double, Double> = when (rotationQuarters and 3) {
            // as SensorManager.remapCoordinateSystem does for each rotation
            1 -> y to -x
            2 -> -x to -y
            3 -> -y to x
            else -> x to y
        }
    }
}

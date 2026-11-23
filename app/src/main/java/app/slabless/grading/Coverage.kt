package app.slabless.grading

import kotlin.math.abs

/** Directions the phone is tilted relative to the card, as seen on screen. */
enum class Tilt(val hint: String) {
    TOP("Tilt toward the top"),
    RIGHT("Tilt toward the right"),
    BOTTOM("Tilt toward the bottom"),
    LEFT("Tilt toward the left"),
}

/** Which card side each [CardDetection.sides] entry is, for hints. */
private val SIDE_NAMES = listOf("top", "right", "bottom", "left")

/** What a live recording has captured so far, and what it still needs. */
data class Coverage(
    val framesWithCard: Int,
    val edgesSeen: List<Int>,
    val tilts: Map<Tilt, Int>,
    val needFrames: Int,
    val needPerEdge: Int,
    val needPerTilt: Int,
    /** True while the latest frames show no card. */
    val cardLost: Boolean,
) {
    val framesDone: Boolean get() = framesWithCard >= needFrames
    val edgesDone: Int get() = edgesSeen.count { it >= needPerEdge }
    val tiltsDone: Set<Tilt> get() = tilts.filterValues { it >= needPerTilt }.keys
    val done: Boolean get() = framesDone && edgesDone == 4 && tiltsDone.size == Tilt.entries.size

    /** 0..1, each of the three requirements weighted equally. */
    val progress: Float
        get() = (
            minOf(framesWithCard, needFrames).toFloat() / needFrames +
                edgesSeen.sumOf { minOf(it, needPerEdge) }.toFloat() / (4 * needPerEdge) +
                Tilt.entries.sumOf { minOf(tilts[it] ?: 0, needPerTilt) }.toFloat() / (Tilt.entries.size * needPerTilt)
            ) / 3

    /** The most useful thing to tell the user now, or null when done. */
    val hint: String?
        get() = when {
            done -> null
            cardLost -> "Keep the whole card inside the frame"
            framesWithCard < 3 -> "Fit the card inside the frame"
            edgesDone < 4 && framesWithCard >= needFrames / 2 -> {
                val missing = edgesSeen.indices.filter { edgesSeen[it] < needPerEdge }.map { SIDE_NAMES[it] }
                "Glare is hiding the ${missing.joinToString(" and ")} edge${if (missing.size > 1) "s" else ""}: tilt a little less"
            }
            tiltsDone.size < Tilt.entries.size -> Tilt.entries.first { it !in tiltsDone }.hint
            else -> "Hold steady"
        }

    companion object {
        val EMPTY = Coverage(0, List(4) { 0 }, emptyMap(), 15, 4, 2, cardLost = false)
    }
}

/**
 * Tracks live detections during a tilt recording and decides when enough has been captured:
 * the card clearly found in [needFrames] frames, each edge clearly seen [needPerEdge] times
 * (glare moves as the phone tilts, so every edge is seen without it at some point), and the
 * phone tilted toward every side [needPerTilt] times (needed later to remove glare and to see
 * surface flaws from several angles). Pure Kotlin, fed from the camera's analysis stream.
 */
class CoverageTracker(
    private val needFrames: Int = 15,
    private val needPerEdge: Int = 4,
    private val needPerTilt: Int = 2,
    /** Relative difference of opposite sides' lengths that counts as tilted (held still it is ~0.03). */
    private val tiltThreshold: Double = 0.06,
    /** Per-side edge support that counts as "clearly seen". */
    private val clearEdge: Double = 0.85,
) {
    private var frames = 0
    private val edges = IntArray(4)
    private val tilts = mutableMapOf<Tilt, Int>()
    private var missesInARow = 0

    fun add(detection: CardDetection?): Coverage {
        if (detection == null || detection.support < 0.7) {
            missesInARow++
            return coverage()
        }
        missesInARow = 0
        frames++
        detection.sides.forEachIndexed { i, s -> if (i < 4 && s >= clearEdge) edges[i]++ }
        tiltOf(detection.quad).forEach { tilts[it] = (tilts[it] ?: 0) + 1 }
        return coverage()
    }

    fun coverage() = Coverage(frames, edges.toList(), tilts.toMap(), needFrames, needPerEdge, needPerTilt, cardLost = missesInARow >= 5)

    /**
     * The phone's tilt from the card's perspective in the picture: the side nearer the camera
     * looks longer. Tilting toward the top brings the camera over the top edge, so the top
     * edge looks longer than the bottom one.
     */
    internal fun tiltOf(q: CardQuad): List<Tilt> {
        val top = CardDetector.dist(q.tl, q.tr)
        val bottom = CardDetector.dist(q.bl, q.br)
        val left = CardDetector.dist(q.tl, q.bl)
        val right = CardDetector.dist(q.tr, q.br)
        val vertical = (top - bottom) / ((top + bottom) / 2)
        val horizontal = (right - left) / ((right + left) / 2)
        return buildList {
            if (abs(vertical) >= tiltThreshold) add(if (vertical > 0) Tilt.TOP else Tilt.BOTTOM)
            if (abs(horizontal) >= tiltThreshold) add(if (horizontal > 0) Tilt.RIGHT else Tilt.LEFT)
        }
    }
}

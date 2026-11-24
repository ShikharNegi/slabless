package app.slabless.grading

import kotlin.math.abs
import org.opencv.core.Mat
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc

/** Result for one side (front or back) of the card. */
class SideAnalysis(
    /**
     * Sharpest flattened views of the card, best first, each with [CardGeometry.MARGIN_PX] of
     * its surroundings ([CardWarper.cardArea] gives the card alone). Caller releases them.
     */
    val bestWarps: List<Mat>,
    val centering: Centering?,
    val framesSeen: Int,
    val framesWithCard: Int,
    /** The per-frame readings the centering is the median of (for the debug note). */
    val centeringSamples: List<Centering> = emptyList(),
) {
    val cardFound: Boolean get() = bestWarps.isNotEmpty()

    fun release() = bestWarps.forEach { it.release() }
}

/**
 * Consumes video frames one at a time (so only a few full frames are ever in memory), keeps
 * the [keep] best flattened card views (sharp and with a clearly found outline), and
 * measures centering on the best few. The first view returned is the sharpest one that
 * agrees with the measured result.
 */
class SideAnalyzer(private val keep: Int = 12, private val centeringFrom: Int = 7, private val detectMaxSide: Int = 1280) {

    private data class Scored(val warp: Mat, val sharpness: Double)

    private val best = mutableListOf<Scored>()
    private var seen = 0
    private var withCard = 0

    /**
     * Offers one frame (BGR). The frame itself is not kept; the caller may release it.
     * Safe to call from several threads at once: the heavy work runs outside the lock.
     */
    fun offer(frameBgr: Mat) {
        synchronized(this) { seen++ }
        // Find the card on a smaller copy (fast), but flatten it from the full-size frame
        // (sharp): the corners are simply scaled back up.
        val longest = maxOf(frameBgr.width(), frameBgr.height())
        val factor = if (longest > detectMaxSide) detectMaxSide.toDouble() / longest else 1.0
        val detection = if (factor < 1.0) {
            val small = Mat()
            try {
                Imgproc.resize(frameBgr, small, Size(frameBgr.width() * factor, frameBgr.height() * factor), 0.0, 0.0, Imgproc.INTER_AREA)
                CardDetector.detectScored(small)?.let { d -> d.copy(quad = d.quad.scaled(1 / factor)) }
            } finally {
                small.release()
            }
        } else {
            CardDetector.detectScored(frameBgr)
        } ?: return
        synchronized(this) { withCard++ }
        val warp = CardWarper.warp(frameBgr, detection.quad, CardGeometry.MARGIN_PX)
        val card = CardWarper.cardArea(warp)
        val gray = Mat()
        val score = try {
            Imgproc.cvtColor(card, gray, Imgproc.COLOR_BGR2GRAY)
            Sharpness.score(gray)
        } finally {
            gray.release(); card.release()
        }
        // Prefer frames where the outline was found most clearly, not just the sharpest.
        synchronized(this) {
            best += Scored(warp, score * detection.support * detection.support)
            best.sortByDescending { it.sharpness }
            while (best.size > keep) best.removeAt(best.lastIndex).warp.release()
        }
    }

    @Synchronized
    fun finish(): SideAnalysis {
        val warps = best.map { it.warp }
        val measured = warps.take(centeringFrom).map { w ->
            val card = CardWarper.cardArea(w)
            try { w to CenteringMeasurer.measure(card) } finally { card.release() }
        }.filter { it.second.confidence >= 0.3 }
        if (measured.isEmpty()) return SideAnalysis(warps, null, seen, withCard)
        // Each border is the median over several frames, so a frame where glare hid an edge
        // (and the printed frame was taken for it) is outvoted.
        val c = measured.map { it.second }
        val centering = Centering(
            leftMm = CenteringMeasurer.median(c.map { it.leftMm }),
            rightMm = CenteringMeasurer.median(c.map { it.rightMm }),
            topMm = CenteringMeasurer.median(c.map { it.topMm }),
            bottomMm = CenteringMeasurer.median(c.map { it.bottomMm }),
            confidence = c.map { it.confidence }.average(),
        )
        // Show the sharpest frame that agrees with the result, so the drawn lines fit the
        // picture (frames are already in best-first order); if none agrees, the closest one.
        fun disagreement(m: Centering) =
            abs(m.leftMm - centering.leftMm) + abs(m.rightMm - centering.rightMm) + abs(m.topMm - centering.topMm) + abs(m.bottomMm - centering.bottomMm)
        val shown = (measured.firstOrNull { disagreement(it.second) <= 0.6 } ?: measured.minBy { disagreement(it.second) }).first
        return SideAnalysis(listOf(shown) + warps.filter { it !== shown }, centering, seen, withCard, c)
    }
}

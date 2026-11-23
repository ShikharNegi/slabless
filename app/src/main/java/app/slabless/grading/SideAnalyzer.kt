package app.slabless.grading

import kotlin.math.abs
import org.opencv.core.Mat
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
) {
    val cardFound: Boolean get() = bestWarps.isNotEmpty()

    fun release() = bestWarps.forEach { it.release() }
}

/**
 * Consumes video frames one at a time (so only a few full frames are ever in memory), keeps
 * the [keep] best flattened card views (sharp and with a clearly found outline), and
 * measures centering on the best few. The first view returned is the one that agrees best
 * with the measured result.
 */
class SideAnalyzer(private val keep: Int = 12, private val centeringFrom: Int = 7) {

    private data class Scored(val warp: Mat, val sharpness: Double)

    private val best = mutableListOf<Scored>()
    private var seen = 0
    private var withCard = 0

    /** Offers one frame (BGR). The frame itself is not kept; the caller may release it. */
    fun offer(frameBgr: Mat) {
        seen++
        val detection = CardDetector.detectScored(frameBgr) ?: return
        withCard++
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
        best += Scored(warp, score * detection.support * detection.support)
        best.sortByDescending { it.sharpness }
        while (best.size > keep) best.removeAt(best.lastIndex).warp.release()
    }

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
        // Show the frame that agrees best with the result, so the drawn lines fit the picture.
        val shown = measured.minBy { (_, m) ->
            abs(m.leftMm - centering.leftMm) + abs(m.rightMm - centering.rightMm) + abs(m.topMm - centering.topMm) + abs(m.bottomMm - centering.bottomMm)
        }.first
        return SideAnalysis(listOf(shown) + warps.filter { it !== shown }, centering, seen, withCard)
    }
}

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
    /** Whether the outlines of the views centering was read from agree ([OutlineAgreement]). */
    val outline: OutlineCheck? = null,
) {
    val cardFound: Boolean get() = bestWarps.isNotEmpty()

    fun release() = bestWarps.forEach { it.release() }
}

/**
 * Consumes video frames one at a time (so only a few full frames are ever in memory), keeps
 * the [keep] best flattened card views (sharp and with a clearly found outline), and
 * measures centering on the best few. The first view returned is the sharpest one that
 * agrees with the measured result, with its glare removed ([GlareRemover]).
 */
class SideAnalyzer(
    private val keep: Int = 12,
    private val centeringFrom: Int = 12,
    private val detectMaxSide: Int = 1280,
    /** Frames kept, spread over the whole recording, to fill in the picture's glare. */
    private val spreadKeep: Int = 24,
) {

    private data class Scored(val warp: Mat, val sharpness: Double)

    private val best = mutableListOf<Scored>()
    private var seen = 0
    private var withCard = 0
    /** Views whose outline was corrected by [EdgeRefiner] (for the debug note). */
    var refined = 0
        private set
    /** Every [stride]-th flattened view, in arrival order; thinned out as it fills up. */
    private val spread = mutableListOf<Mat>()
    private var stride = 1
    private var sinceKept = 0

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
        var warp = CardWarper.warp(frameBgr, detection.quad, CardGeometry.MARGIN_PX)
        // A grain line or seam in the table alongside the card can be taken for its edge:
        // check each side and flatten again from the corrected outline if one is off.
        val shifts = EdgeRefiner.shifts(warp, CardGeometry.MARGIN_PX)
        if (shifts.significant) {
            val quad = EdgeRefiner.adjust(detection.quad, EdgeRefiner.clamp(shifts), CardGeometry.MARGIN_PX)
            warp.release()
            warp = CardWarper.warp(frameBgr, quad, CardGeometry.MARGIN_PX)
            synchronized(this) { refined++ }
        }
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
            // Spread-out views for glare removal: the glare moves as the phone tilts, so views
            // from across the recording show what's under it. Halve the set when it's full.
            if (++sinceKept >= stride) {
                sinceKept = 0
                spread += warp.clone()
                if (spread.size >= spreadKeep) {
                    val dropped = spread.filterIndexed { i, _ -> i % 2 == 1 }
                    dropped.forEach { it.release() }
                    spread.removeAll(dropped)
                    stride *= 2
                }
            }
            best += Scored(warp, score * detection.support * detection.support)
            best.sortByDescending { it.sharpness }
            while (best.size > keep) best.removeAt(best.lastIndex).warp.release()
        }
    }

    @Synchronized
    fun finish(): SideAnalysis {
        val warps = best.map { it.warp }
        val candidates = warps.take(centeringFrom).map { w ->
            val card = CardWarper.cardArea(w)
            try { w to CenteringMeasurer.measure(card) } finally { card.release() }
        }.filter { it.second.confidence >= 0.3 }
        // Views whose outline landed on something else (a grain line in a wooden table) read the
        // borders from the wrong edge: leave out those that disagree with the group of views whose
        // outlines agree (lined up by their print, see OutlineAgreement).
        val outline = if (candidates.size >= 2) OutlineAgreement.check(candidates.map { it.first }) else null
        val measured = candidates.filterIndexed { i, _ -> outline?.isOutlier(i) != true }
        if (measured.isEmpty()) {
            spread.forEach { it.release() }
            spread.clear()
            return SideAnalysis(warps, null, seen, withCard, outline = outline)
        }
        // Each border is what most frames agree on (see CenteringMeasurer.consensus): a frame where
        // glare hid an edge, or a faint border/art boundary was missed, is outvoted.
        val c = measured.map { it.second }
        val centering = Centering(
            leftMm = CenteringMeasurer.consensus(c.map { it.leftMm }),
            rightMm = CenteringMeasurer.consensus(c.map { it.rightMm }),
            topMm = CenteringMeasurer.consensus(c.map { it.topMm }),
            bottomMm = CenteringMeasurer.consensus(c.map { it.bottomMm }),
            confidence = c.map { it.confidence }.average(),
        )
        // Show the sharpest frame that agrees with the result, so the drawn lines fit the
        // picture (frames are already in best-first order); if none agrees, the closest one.
        fun disagreement(m: Centering) =
            abs(m.leftMm - centering.leftMm) + abs(m.rightMm - centering.rightMm) + abs(m.topMm - centering.topMm) + abs(m.bottomMm - centering.bottomMm)
        val shown = (measured.firstOrNull { disagreement(it.second) <= 0.6 } ?: measured.minBy { disagreement(it.second) }).first
        // The saved picture: the chosen frame with its glare filled in from the other frames.
        val others = warps.filter { it !== shown }
        val picture = GlareRemover.remove(shown, spread.ifEmpty { others })
        spread.forEach { it.release() }
        spread.clear()
        shown.release()
        return SideAnalysis(listOf(picture) + others, centering, seen, withCard, c, outline)
    }
}

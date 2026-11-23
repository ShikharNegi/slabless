package app.slabless.grading

import org.opencv.core.Mat
import org.opencv.imgproc.Imgproc

/** Result for one side (front or back) of the card. */
class SideAnalysis(
    /** Sharpest flattened views of the card, best first. Caller releases them. */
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
 * measures centering on the best few.
 */
class SideAnalyzer(private val keep: Int = 12, private val centeringFrom: Int = 3) {

    private data class Scored(val warp: Mat, val sharpness: Double)

    private val best = mutableListOf<Scored>()
    private var seen = 0
    private var withCard = 0

    /** Offers one frame (BGR). The frame itself is not kept; the caller may release it. */
    fun offer(frameBgr: Mat) {
        seen++
        val detection = CardDetector.detectScored(frameBgr) ?: return
        withCard++
        val warp = CardWarper.warp(frameBgr, detection.quad)
        val gray = Mat()
        val score = try {
            Imgproc.cvtColor(warp, gray, Imgproc.COLOR_BGR2GRAY)
            Sharpness.score(gray)
        } finally {
            gray.release()
        }
        // Prefer frames where the outline was found most clearly, not just the sharpest.
        best += Scored(warp, score * detection.support * detection.support)
        best.sortByDescending { it.sharpness }
        while (best.size > keep) best.removeAt(best.lastIndex).warp.release()
    }

    fun finish(): SideAnalysis {
        val warps = best.map { it.warp }
        val measured = warps.take(centeringFrom).map(CenteringMeasurer::measure).filter { it.confidence >= 0.3 }
        val centering = if (measured.isEmpty()) {
            null
        } else {
            Centering(
                leftMm = CenteringMeasurer.median(measured.map { it.leftMm }),
                rightMm = CenteringMeasurer.median(measured.map { it.rightMm }),
                topMm = CenteringMeasurer.median(measured.map { it.topMm }),
                bottomMm = CenteringMeasurer.median(measured.map { it.bottomMm }),
                confidence = measured.map { it.confidence }.average(),
            )
        }
        return SideAnalysis(warps, centering, seen, withCard)
    }
}

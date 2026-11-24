package app.slabless.grading

import kotlin.math.sqrt
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.imgproc.Imgproc

/** Border widths in mm on each side of a flattened card. */
data class Centering(
    val leftMm: Double,
    val rightMm: Double,
    val topMm: Double,
    val bottomMm: Double,
    /** Share of scan lines (0..1) where the border edge was found; low = unreliable. */
    val confidence: Double,
) {
    /** Left share of left+right in percent, e.g. 58.0 for "58/42". */
    val leftRightPercent: Double get() = share(leftMm, rightMm)
    val topBottomPercent: Double get() = share(topMm, bottomMm)

    /** The worse of the two axes as "bigger side" percent (50 = perfect, 60 = 60/40). */
    val worstPercent: Double get() = maxOf(maxOf(leftRightPercent, 100 - leftRightPercent), maxOf(topBottomPercent, 100 - topBottomPercent))

    private fun share(a: Double, b: Double) = if (a + b <= 0) 50.0 else a / (a + b) * 100
}

/**
 * Measures how wide the border is on each side of a flattened card.
 *
 * Along the middle 70% of each side, 3 mm pieces of the border are averaged into one colour
 * profile each; it samples the border colour just inside the card edge, then walks inwards until
 * the colour clearly changes (the start of the inner frame/artwork). The median over all pieces
 * is robust to text, holo sparkle and small detection errors. Colours are compared in CIE Lab, where distance ≈ visible difference.
 */
object CenteringMeasurer {

    /** Lab colour distance that counts as "no longer border", for sparkly borders... */
    private const val CHANGE_THRESHOLD = 22.0
    /** ...and for perfectly calm ones. */
    private const val MIN_CHANGE_THRESHOLD = 12.0
    /** The change must persist this many pixels (filters out specks). */
    private const val PERSIST_PX = 4
    private const val SAMPLE_FROM_PX = 6        // border colour sampled 0.6–1.4 mm in
    private const val SAMPLE_TO_PX = 14
    private const val MAX_DEPTH_PX = 140        // borders wider than 14 mm aren't borders
    private const val SEGMENT_PX = 30           // 3 mm along the side

    fun measure(warpedBgr: Mat): Centering {
        val lab = Mat()
        try {
            Imgproc.cvtColor(warpedBgr, lab, Imgproc.COLOR_BGR2Lab)
            lab.convertTo(lab, CvType.CV_32FC3)
            val w = lab.width()
            val h = lab.height()
            val buffer = FloatArray(w * h * 3)
            lab.get(0, 0, buffer)
            fun px(x: Int, y: Int): FloatArray {
                val i = (y * w + x) * 3
                // OpenCV's 8-bit Lab is scaled; after convertTo it's L*255/100, a+128, b+128.
                return floatArrayOf(buffer[i] * 100f / 255f, buffer[i + 1] - 128f, buffer[i + 2] - 128f)
            }

            val left = side(h) { line, depth -> px(depth, line) }
            val right = side(h) { line, depth -> px(w - 1 - depth, line) }
            val top = side(w) { line, depth -> px(line, depth) }
            val bottom = side(w) { line, depth -> px(line, h - 1 - depth) }
            val found = listOf(left, right, top, bottom)
            val confidence = found.map { it.second }.average()
            return Centering(
                leftMm = left.first / CardGeometry.PX_PER_MM,
                rightMm = right.first / CardGeometry.PX_PER_MM,
                topMm = top.first / CardGeometry.PX_PER_MM,
                bottomMm = bottom.first / CardGeometry.PX_PER_MM,
                confidence = confidence,
            )
        } finally {
            lab.release()
        }
    }

    /**
     * Returns (median border width px, share of segments where it was found) for one side. The
     * side is cut into [SEGMENT_PX]-long pieces (half overlapping) and each piece's colour profile
     * across the border is averaged first: holo/sparkle borders have specks up to ~1 mm across
     * that a single scan line takes for the border's end (a 60/40 card read as 50/50), while the
     * real border→face step is the same all along the piece.
     */
    private fun side(length: Int, sample: (line: Int, depth: Int) -> FloatArray): Pair<Double, Double> {
        val seg = SEGMENT_PX
        val starts = (length * 15 / 100 until length * 85 / 100 - seg step seg / 2).toList()
        val widths = starts.mapNotNull { start ->
            val profile = Array(MAX_DEPTH_PX + 1) { depth ->
                val sum = FloatArray(3)
                for (line in start until start + seg) {
                    val c = sample(line, depth)
                    for (i in 0..2) sum[i] += c[i]
                }
                FloatArray(3) { sum[it] / seg }
            }
            borderWidth { depth -> profile[depth] }
        }
        if (widths.isEmpty()) return 0.0 to 0.0
        return median(widths.map { it.toDouble() }) to widths.size.toDouble() / starts.size
    }

    private fun borderWidth(at: (depth: Int) -> FloatArray): Int? {
        val samples = (SAMPLE_FROM_PX..SAMPLE_TO_PX).map(at)
        val ref = averageOf(samples)
        // How much the border itself varies (foil sparkle, print grain). A calm border is
        // judged strictly, so a subtle change (a thin lighter strip at the border's end, as on
        // card backs) counts; a sparkly one needs a bigger change.
        val noise = samples.map { deltaE(it, ref) }.average()
        val threshold = (3 * noise + 8).coerceIn(MIN_CHANGE_THRESHOLD, CHANGE_THRESHOLD)
        var run = 0
        for (depth in SAMPLE_TO_PX + 1..MAX_DEPTH_PX) {
            if (deltaE(at(depth), ref) > threshold) {
                run++
                if (run >= PERSIST_PX) return depth - PERSIST_PX + 1
            } else {
                run = 0
            }
        }
        return null
    }

    private fun averageOf(colors: List<FloatArray>): FloatArray {
        val out = FloatArray(3)
        colors.forEach { c -> for (i in 0..2) out[i] += c[i] / colors.size }
        return out
    }

    private fun deltaE(a: FloatArray, b: FloatArray): Double {
        val dl = (a[0] - b[0]).toDouble()
        val da = (a[1] - b[1]).toDouble()
        val db = (a[2] - b[2]).toDouble()
        return sqrt(dl * dl + da * da + db * db)
    }

    /**
     * The value most readings agree on: the largest group within [CONSENSUS_MM] of each other
     * (its mean), ties going to the group with less spread. Good readings of a border agree
     * tightly; misreadings (a faint boundary missed, glare) scatter, so a plain median can be
     * pulled off when half the frames miss.
     */
    fun consensus(values: List<Double>): Double {
        if (values.isEmpty()) return Double.NaN
        val s = values.sorted()
        var best = s
        var bestSpread = Double.MAX_VALUE
        var bestSize = 0
        for (i in s.indices) {
            val group = s.filter { it >= s[i] && it <= s[i] + 2 * CONSENSUS_MM }
            val spread = group.last() - group.first()
            if (group.size > bestSize || (group.size == bestSize && spread < bestSpread)) {
                best = group
                bestSize = group.size
                bestSpread = spread
            }
        }
        return best.average()
    }

    private const val CONSENSUS_MM = 0.2

    internal fun median(values: List<Double>): Double {
        val s = values.sorted()
        return if (s.size % 2 == 1) s[s.size / 2] else (s[s.size / 2 - 1] + s[s.size / 2]) / 2
    }

}

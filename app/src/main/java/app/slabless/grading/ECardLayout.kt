package app.slabless.grading

import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.imgproc.Imgproc

/**
 * Fronts printed for the e-Reader (the e-Card era, and reprints of those cards) carry a strip of dot code
 * in the left border and a band of it along the bottom, so their left and bottom borders are wider by
 * design: the catalogue pictures of the three sets measure left 6.6 / right 2.2 / top 2.0 / bottom 5.35 mm.
 * Measured like any other card such a front reads about 69/31 · 32/68 however well it was cut. For a front
 * recognised as this layout the centering is worked out against that template ([allowFor]).
 *
 * Recognised ([detect]) when the left border is clearly wider than the right and shows the strip: rows of short
 * dashes repeating down the card, which a plain or holo border doesn't (catalogue pictures 0.81–0.88, a phone
 * photo 0.49, ordinary fronts at most 0.20). Trainer/energy layouts of that era differ (wider right border) and
 * fail the lean test. The bottom band is often read as the end of the border (most catalogue pictures measure
 * 2–2.5 mm there), so the bottom is allowed for only when it reads wide.
 */
object ECardLayout {
    /** How much wider the left border is than the right, and the bottom than the top, by design (mm). */
    const val LEFT_RIGHT_OFFSET_MM = 4.5
    const val BOTTOM_TOP_OFFSET_MM = 3.4

    /** How much wider the left border must read before the strip is looked for (mm)... */
    private const val MIN_LEFT_RIGHT_MM = 2.0
    /** ...and no more than this: past it the card is miscut whatever its layout. */
    private const val MAX_LEFT_RIGHT_MM = 7.0
    /** The bottom is allowed for when it reads this much wider than the top (mm). */
    private const val MIN_BOTTOM_TOP_MM = 1.5

    /** Normalised autocorrelation of the strip's row profile that counts as repeating. */
    const val STRIP_MIN = 0.35

    /** Whether the measured left and right borders lean the way this layout's do. */
    fun leansLikeOne(c: Centering): Boolean = c.leftMm - c.rightMm in MIN_LEFT_RIGHT_MM..MAX_LEFT_RIGHT_MM

    /**
     * The centering against this layout's template: left and right each moved by half their design offset, and
     * top and bottom too when the bottom reads wide (the dot band counted as border).
     */
    fun allowFor(c: Centering): Centering {
        val bottom = c.bottomMm - c.topMm >= MIN_BOTTOM_TOP_MM
        return c.copy(
            leftMm = c.leftMm - LEFT_RIGHT_OFFSET_MM / 2,
            rightMm = c.rightMm + LEFT_RIGHT_OFFSET_MM / 2,
            topMm = if (bottom) c.topMm + BOTTOM_TOP_OFFSET_MM / 2 else c.topMm,
            bottomMm = if (bottom) c.bottomMm - BOTTOM_TOP_OFFSET_MM / 2 else c.bottomMm,
        )
    }

    /** [framed]: a flattened front with [margin] px around the card (BGR, [CardGeometry.PX_PER_MM]). */
    fun detect(framed: Mat, c: Centering, margin: Int = CardGeometry.MARGIN_PX): Boolean =
        leansLikeOne(c) && stripScore(framed, c, margin) >= STRIP_MIN

    /**
     * How strongly the left border's rows repeat (0..1): the grey level of each row across the border
     * (1 mm in from the edge to 0.8 mm short of where the border ends), less its 3 mm running mean, and the
     * highest normalised autocorrelation at a lag of 0.4–2.5 mm.
     */
    fun stripScore(framed: Mat, c: Centering, margin: Int = CardGeometry.MARGIN_PX): Double {
        val px = CardGeometry.PX_PER_MM
        val x0 = margin + (1.0 * px).roundToInt()
        val x1 = margin + (min(c.leftMm - 0.8, 7.0) * px).roundToInt()
        val y0 = margin + (15 * px).roundToInt()
        val y1 = margin + (73 * px).roundToInt()
        if (x1 - x0 < 6 || x1 > framed.width() || y1 > framed.height()) return 0.0
        val grey = Mat()
        try {
            Imgproc.cvtColor(framed, grey, Imgproc.COLOR_BGR2GRAY)
            grey.convertTo(grey, CvType.CV_32F)
            val w = grey.width()
            val buf = FloatArray(w * grey.height())
            grey.get(0, 0, buf)
            val rows = DoubleArray(y1 - y0) { i ->
                val y = y0 + i
                var s = 0.0
                for (x in x0 until x1) s += buf[y * w + x]
                s / (x1 - x0)
            }
            return periodicity(rows, (0.4 * px).roundToInt(), (2.5 * px).roundToInt(), (3 * px).roundToInt())
        } finally {
            grey.release()
        }
    }

    /** Highest normalised autocorrelation of [p] (less its running mean over [window]) for lags [minLag]..[maxLag]. */
    internal fun periodicity(p: DoubleArray, minLag: Int, maxLag: Int, window: Int): Double {
        val n = p.size
        val half = window / 2
        val d = DoubleArray(n) { i ->
            val a = max(0, i - half)
            val b = min(n - 1, i + half)
            var s = 0.0
            for (j in a..b) s += p[j]
            p[i] - s / (b - a + 1)
        }
        var energy = 0.0
        for (v in d) energy += v * v
        if (energy <= 1e-9) return 0.0
        var best = 0.0
        for (lag in minLag..min(maxLag, n / 2)) {
            var s = 0.0
            for (i in 0 until n - lag) s += d[i] * d[i + lag]
            best = max(best, s / energy * n / (n - lag))
        }
        return best
    }
}

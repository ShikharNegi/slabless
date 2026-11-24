package app.slabless.grading

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.sqrt
import org.opencv.core.Mat
import org.opencv.core.MatOfPoint2f
import org.opencv.core.Point
import org.opencv.imgproc.Imgproc

/**
 * Checks where the card's edges really are in a flattened view (card plus [margin] px of table)
 * and corrects the detected outline when a side is off. A line in the table running alongside
 * the card (wood grain, a mat's seam) can be taken for the card's edge; then centering is measured
 * from inside the table and that border comes out far too narrow.
 *
 * For each side, the colour across the edge is averaged along most of the side's length (so
 * grain and sparkle wash out), from 7.5 mm outside to 4 mm inside the expected edge. The table's
 * colour is taken from the outer end; the card begins at the outermost clear colour change
 * (at least [STEP_SHARE] of the strongest) after which the colour stays away from the table's.
 */
object EdgeRefiner {
    /** How far each side's real edge is from where it was expected, in px (positive = further in). */
    data class Shifts(val left: Double, val top: Double, val right: Double, val bottom: Double) {
        val significant get() = listOf(left, top, right, bottom).any { abs(it) >= MIN_SHIFT_PX }
    }

    /** 7.5 mm of table (the view has 8): a side can be 3-4 mm off, and the table colour is read beyond that. */
    private const val OUT_PX = 75
    private const val IN_PX = 40 // 4 mm of card
    private const val REF_PX = 20
    private const val STAY_AFTER_PX = 15
    private const val STEP_SHARE = 0.35
    private const val MIN_CONTRAST = 20.0
    /** Only clear misplacements (≥ 1 mm) are corrected: small differences are within noise on holo borders. */
    private const val MIN_SHIFT_PX = 10.0
    /** Middle part of each side used (corners are rounded). */
    private const val ALONG_FROM = 0.2
    private const val ALONG_TO = 0.8

    fun shifts(framed: Mat, margin: Int): Shifts {
        val lab = Mat()
        Imgproc.cvtColor(framed, lab, Imgproc.COLOR_BGR2Lab)
        val w = lab.width()
        val h = lab.height()
        val buf = ByteArray(w * h * 3).also { lab.get(0, 0, it) }
        lab.release()
        val cw = CardGeometry.WIDTH_PX
        val ch = CardGeometry.HEIGHT_PX
        // profile across one side: d = -OUT..IN (inward positive); at(d, t) gives the pixel index
        fun side(length: Int, at: (d: Int, t: Int) -> Int?): Double {
            val n = OUT_PX + IN_PX
            val prof = Array(n) { DoubleArray(3) }
            val count = IntArray(n)
            for (k in 0 until n) {
                val d = k - OUT_PX
                for (t in (length * ALONG_FROM).toInt() until (length * ALONG_TO).toInt() step 2) {
                    val i = at(d, t) ?: continue
                    for (c in 0..2) prof[k][c] += buf[i * 3 + c].toInt() and 0xff
                    count[k]++
                }
            }
            if (count.any { it == 0 }) return 0.0
            for (k in 0 until n) for (c in 0..2) prof[k][c] /= count[k]
            val ref = DoubleArray(3) { c -> (0 until REF_PX).sumOf { prof[it][c] } / REF_PX }
            // outside the frame the warp is black: nothing to compare with
            if (ref[0] < 5) return 0.0
            val dist = DoubleArray(n) { k -> sqrt((0..2).sumOf { c -> (prof[k][c] - ref[c]) * (prof[k][c] - ref[c]) }) }
            // colour change at each position: mean of the 4 px before against the 4 px after
            val step = DoubleArray(n)
            for (k in REF_PX until n - 4) {
                step[k] = sqrt((0..2).sumOf { c ->
                    val a = (k - 4 until k).sumOf { prof[it][c] } / 4
                    val b = (k until k + 4).sumOf { prof[it][c] } / 4
                    (a - b) * (a - b)
                })
            }
            val strongest = step.maxOrNull() ?: return 0.0
            if (strongest < MIN_CONTRAST) return 0.0
            // The table ends at the outermost clear change after which the colour stays away
            // from the table's (a grain line goes dark and comes back; the card doesn't). Inner
            // changes (border to artwork) can be stronger, so the strongest alone isn't it.
            for (k in REF_PX + 1 until n - STAY_AFTER_PX) {
                if (step[k] < STEP_SHARE * strongest || step[k] < step[k - 1] || step[k] < step[k + 1]) continue
                val after = (k + 2 until k + STAY_AFTER_PX).minOf { dist[it] }
                if (after >= 0.5 * step[k]) return (k - OUT_PX).toDouble()
            }
            return 0.0
        }
        val m = margin
        fun idx(x: Int, y: Int) = if (x in 0 until w && y in 0 until h) y * w + x else null
        return Shifts(
            left = side(ch) { d, t -> idx(m + d, m + t) },
            top = side(cw) { d, t -> idx(m + t, m + d) },
            right = side(ch) { d, t -> idx(m + cw - 1 - d, m + t) },
            bottom = side(cw) { d, t -> idx(m + t, m + ch - 1 - d) },
        )
    }

    /** The outline in the original frame with each side moved by [s] (as measured on a view with [margin]). */
    fun adjust(quad: CardQuad, s: Shifts, margin: Int): CardQuad {
        val m = margin.toDouble()
        val w = CardGeometry.WIDTH_PX.toDouble()
        val h = CardGeometry.HEIGHT_PX.toDouble()
        val rect = MatOfPoint2f(Point(m, m), Point(m + w, m), Point(m + w, m + h), Point(m, m + h))
        val src = MatOfPoint2f(quad.tl, quad.tr, quad.br, quad.bl)
        val back = Imgproc.getPerspectiveTransform(rect, src)
        val moved = MatOfPoint2f(
            Point(m + s.left, m + s.top), Point(m + w - s.right, m + s.top),
            Point(m + w - s.right, m + h - s.bottom), Point(m + s.left, m + h - s.bottom),
        )
        val out = MatOfPoint2f()
        org.opencv.core.Core.perspectiveTransform(moved, out, back)
        val p = out.toArray()
        listOf(rect, src, back, moved, out).forEach { it.release() }
        return CardQuad(p[0], p[1], p[2], p[3])
    }

    /** Clamps each shift to what a misplaced side plausibly is. */
    fun clamp(s: Shifts) = Shifts(c(s.left), c(s.top), c(s.right), c(s.bottom))

    private fun c(v: Double) = max(-IN_PX.toDouble(), kotlin.math.min(IN_PX.toDouble(), v))
}

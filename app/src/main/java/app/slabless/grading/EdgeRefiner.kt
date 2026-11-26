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
 * A side whose inside looks like the table around the rest of the card for 5 mm (it sits on the
 * table's own edge or a seam) is looked for further in, up to 15 mm.
 */
object EdgeRefiner {
    /** How far each side's real edge is from where it was expected, in px (positive = further in). */
    data class Shifts(val left: Double, val top: Double, val right: Double, val bottom: Double) {
        val significant get() = listOf(left, top, right, bottom).any { abs(it) >= MIN_SHIFT_PX }
    }

    /** 7.5 mm of table (the view has 8): a side can be 3-4 mm off, and the table colour is read beyond that. */
    private const val OUT_PX = 75
    private const val IN_PX = 40 // 4 mm of card
    /** How far in a side sitting on a line in the table is looked for (card-videos22: 9 mm). */
    private const val FAR_IN_PX = 150
    /** Table seen inside a side for this far (wider than any card border, ≤ 4.5 mm) means the side is in the table. */
    private const val TABLE_INSIDE_PX = 50
    /** A seam or the table's own edge is left out when looking at what's inside (a stitched seam is ~1 mm). */
    private const val SEAM_PX = 12
    /** "The table": within this colour distance (Lab) of it, for this share of the band, and on average. */
    private const val TABLE_MAX = 30.0
    private const val TABLE_SHARE = 0.8
    private const val TABLE_MEAN = 24.0
    /** Inside must be this much closer to the table than to the card's border (seen on the other sides). */
    private const val BORDER_MARGIN = 0.5
    /** The card's border colour: 0.8–2 mm in from a side. */
    private const val BORDER_FROM = 8
    private const val BORDER_TO = 20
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
        val n = OUT_PX + FAR_IN_PX
        // profile across one side: d = -OUT..FAR_IN (inward positive); at(d, t) gives the pixel index
        fun profile(length: Int, at: (d: Int, t: Int) -> Int?): Array<DoubleArray>? {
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
            if ((0 until OUT_PX + IN_PX).any { count[it] == 0 }) return null
            for (k in 0 until n) if (count[k] > 0) for (c in 0..2) prof[k][c] /= count[k]
            return prof
        }
        fun mean(prof: Array<DoubleArray>, from: Int, to: Int) = DoubleArray(3) { c -> (from until to).sumOf { prof[it][c] } / (to - from) }
        fun dist(a: DoubleArray, b: DoubleArray) = sqrt((0..2).sumOf { c -> (a[c] - b[c]) * (a[c] - b[c]) })
        // colour change at each position: mean of the 4 px before against the 4 px after
        fun steps(prof: Array<DoubleArray>) = DoubleArray(n).also { step ->
            for (k in REF_PX until n - 4) step[k] = dist(mean(prof, k - 4, k), mean(prof, k, k + 4))
        }

        /** The usual search, 7.5 mm out to 4 mm in; null when nothing clear is found. */
        fun near(prof: Array<DoubleArray>): Double? {
            val ref = mean(prof, 0, REF_PX)
            // outside the frame the warp is black: nothing to compare with
            if (ref[0] < 5) return null
            val end = OUT_PX + IN_PX
            val step = steps(prof)
            val strongest = (0 until end).maxOf { step[it] }
            if (strongest < MIN_CONTRAST) return null
            // The table ends at the outermost clear change after which the colour stays away
            // from the table's (a grain line goes dark and comes back; the card doesn't). Inner
            // changes (border to artwork) can be stronger, so the strongest alone isn't it.
            for (k in REF_PX + 1 until end - STAY_AFTER_PX) {
                if (step[k] < STEP_SHARE * strongest || step[k] < step[k - 1] || step[k] < step[k + 1]) continue
                val after = (k + 2 until k + STAY_AFTER_PX).minOf { dist(prof[it], ref) }
                if (after >= 0.5 * step[k]) return (k - OUT_PX).toDouble()
            }
            return null
        }

        /**
         * A side on the table's own edge or a seam in it (card-videos22: the red mat's edge, ~9 mm out, with
         * black beyond) has, inside it, the table seen around the rest of the card, for wider than any card
         * border. Then the card's edge is the first lasting change away from that colour further in.
         */
        fun far(prof: Array<DoubleArray>, from: Int, table: DoubleArray, border: DoubleArray): Double? {
            // brightness counts half: the table is darker or lighter in places (shade near its edge)
            fun dist(a: DoubleArray, b: DoubleArray) =
                sqrt((a[0] - b[0]) * (a[0] - b[0]) / 4 + (a[1] - b[1]) * (a[1] - b[1]) + (a[2] - b[2]) * (a[2] - b[2]))
            // a border the table's own colour: no telling the table from the card by colour
            if (dist(table, border) < MIN_CONTRAST) return null
            val band = (from + SEAM_PX until from + TABLE_INSIDE_PX).filter { it < n }
            if (band.size < TABLE_INSIDE_PX - SEAM_PX) return null
            val toTable = band.map { dist(prof[it], table) }
            val close = toTable.count { it <= TABLE_MAX }
            if (close < TABLE_SHARE * band.size || toTable.average() > TABLE_MEAN) return null
            // ...and clearly more like the table than like the card's border (a border the table's colour isn't table)
            if (toTable.average() > BORDER_MARGIN * band.map { dist(prof[it], border) }.average()) return null
            val step = steps(prof)
            for (k in from + TABLE_INSIDE_PX until n - BORDER_TO) {
                if (step[k] < MIN_CONTRAST || step[k] < step[k - 1] || step[k] < step[k + 1]) continue
                val after = (k + 2 until k + STAY_AFTER_PX).minOf { dist(prof[it], table) }
                if (after < 0.5 * step[k]) continue
                // the card found there has the border seen on the other sides
                val inside = mean(prof, k + BORDER_FROM, k + BORDER_TO)
                return if (dist(inside, border) < dist(inside, table)) (k - OUT_PX).toDouble() else null
            }
            return null
        }

        val m = margin
        fun idx(x: Int, y: Int) = if (x in 0 until w && y in 0 until h) y * w + x else null
        val profiles = listOf(
            profile(ch) { d, t -> idx(m + d, m + t) },
            profile(cw) { d, t -> idx(m + t, m + d) },
            profile(ch) { d, t -> idx(m + cw - 1 - d, m + t) },
            profile(cw) { d, t -> idx(m + t, m + ch - 1 - d) },
        )
        val nearShifts = profiles.map { p -> p?.let { near(it) } }
        // the table just outside each side where it was found to be (black = outside the video frame)
        val tables = profiles.mapIndexed { i, p ->
            val at = OUT_PX + (nearShifts[i] ?: 0.0).toInt()
            p?.takeIf { at - 25 >= 0 }?.let { mean(it, at - 25, at - 5) }?.takeIf { it[0] >= 5 }
        }
        // the card's border just inside each side where it was found
        val borders = profiles.mapIndexed { i, p ->
            val at = OUT_PX + (nearShifts[i] ?: 0.0).toInt()
            p?.takeIf { at + BORDER_TO <= n }?.let { mean(it, at + BORDER_FROM, at + BORDER_TO) }
        }
        fun median(of: List<DoubleArray>) = DoubleArray(3) { c -> of.map { it[c] }.sorted()[of.size / 2] }
        val result = profiles.indices.map { i ->
            val p = profiles[i] ?: return@map 0.0
            val near = nearShifts[i] ?: 0.0
            val others = tables.filterIndexed { j, t -> j != i && t != null }.filterNotNull()
            val otherBorders = borders.filterIndexed { j, b -> j != i && b != null }.filterNotNull()
            if (others.size < 2 || otherBorders.size < 2) return@map near
            val table = median(others)
            val border = median(otherBorders)
            far(p, OUT_PX + near.toInt(), table, border) ?: near
        }
        return Shifts(result[0], result[1], result[2], result[3])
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

    private fun c(v: Double) = max(-IN_PX.toDouble(), kotlin.math.min(FAR_IN_PX.toDouble(), v))
}

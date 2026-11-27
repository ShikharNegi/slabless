package app.slabless.grading

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.tan
import org.opencv.core.Core
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.Range
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc

/**
 * Finds crease (fold) lines crossing the border in a corner close-up: from the same flattened frames as
 * [FlawMapper] (corner at ([cornerMm], [cornerMm]), card to the right and below, [pxPerMm] px per mm).
 *
 * Why a separate check: a folded corner leaves a thin line (0.1–0.2 mm) running from the cut edge across
 * the border at an angle and on into the face. [FlawMapper] only saw it in small broken pieces, graded
 * like specks, and the full-card surface check subtracts what looks the same in every frame (as the crease
 * does) and skips shiny borders. Found on the owner's folded cards (card-videos22–24, and the same card's
 * earlier recordings), nothing on the clean ones (card-videos8–17).
 *
 * How, per border band (the top one, then the side one by transposing):
 * - The table beyond the cut edge is replaced by the card's first row, so wood grain running up to the
 *   card doesn't continue into it.
 * - Each frame is filtered for thin lines (and steps) at 12 angles: a 1.5 mm long line filter.
 * - Every straight crossing of the band (from 0.3 mm in to the border's inner end, 25°–155° to the edge,
 *   starting 5.5 mm from the corner, past the rounded corner's rim) is scored per frame: a hit when ≥ 80% of
 *   it, and ≥ 70% of its outer part (0.3–1.3 mm from the edge: a crease runs through the cut edge, printing
 *   rarely does), stands out ≥ [Z_HIT] typical spreads above the band's usual line strength.
 * - A crease is seen in most frames at the same place (±0.5 mm, ±10°: frames of a bent card don't line
 *   up exactly). Busy textures (sparkle, a glary pebbled back) give random hits everywhere, so the share of
 *   frames is compared with what chance would give at that frame's hit rate; ≥ [MIN_EXCESS] above chance
 *   is a crease.
 */
object CreaseFinder {
    private const val START_MM = 5.5
    private const val FROM_MM = 0.3
    private const val OUTER_TO_MM = 1.3
    private const val MAX_DEPTH_MM = 2.5
    private const val MIN_DEPTH_MM = 1.5
    private const val TABLE_MM = 0.15
    private const val COVER_PX = 91.0
    private const val KERNEL_PX = 45
    private const val SIGMA_PX = 2.0
    private const val ANGLE_STEP = 15
    private const val Z_HIT = 6.0
    private const val HIT_SHARE = 0.8
    private const val OUTER_SHARE = 0.7
    private const val TOLERANCE_PX = 15
    private const val TOLERANCE_ANGLES = 2
    private const val MIN_EXCESS = 0.5
    private const val MIN_FRAMES = 5
    private const val SEPARATION_PX = 45
    private val ANGLES = (25..155 step 5).toList()

    private val kernels: List<Pair<Mat, Mat>> by lazy { buildKernels() }

    /**
     * Creases found crossing the top band and the side band, as [MarkKind.CREASE] marks (the box around
     * the crossing, mm from the corner). [depthAcrossMm]/[depthDownMm]: how deep the side/top border is.
     */
    fun find(
        frames: List<Mat>,
        depthAcrossMm: Double = 3.0,
        depthDownMm: Double = 3.0,
        pxPerMm: Double = 30.0,
        cornerMm: Double = 2.0,
    ): List<FlawMark> {
        if (frames.size < MIN_FRAMES) return emptyList()
        val grays = frames.map { f -> Mat().also { Imgproc.cvtColor(f, it, Imgproc.COLOR_BGR2GRAY) } }
        try {
            val out = ArrayList<FlawMark>()
            for (crossing in band(grays, transpose = false, depthDownMm, pxPerMm, cornerMm)) {
                out += crossing.toMark(cornerMm, pxPerMm, side = false)
            }
            for (crossing in band(grays, transpose = true, depthAcrossMm, pxPerMm, cornerMm)) {
                out += crossing.toMark(cornerMm, pxPerMm, side = true)
            }
            return out
        } finally {
            grays.forEach { it.release() }
        }
    }

    /** A line crossing the band: [x0] px along the edge where it starts (at [y0]), its angle to the edge, and how sure. */
    internal data class Crossing(val x0: Int, val angleDeg: Int, val y0: Double, val y1: Double, val excess: Double, val frames: Int) {
        fun toMark(cornerMm: Double, s: Double, side: Boolean): FlawMark {
            val x1 = x0 + (y1 - y0) / tan(angleDeg * PI / 180)
            val along = min(x0.toDouble(), x1) / s - cornerMm
            val alongLen = abs(x1 - x0) / s
            val deep = y0 / s - cornerMm
            val deepLen = (y1 - y0) / s
            val length = kotlin.math.hypot(alongLen, deepLen)
            // across the side band the image was transposed: along = down the side edge
            return if (side) {
                FlawMark(MarkKind.CREASE, deep, along, deepLen, alongLen.coerceAtLeast(0.2), length * LINE_WIDTH_MM, excess * 100)
            } else {
                FlawMark(MarkKind.CREASE, along, deep, alongLen.coerceAtLeast(0.2), deepLen, length * LINE_WIDTH_MM, excess * 100)
            }
        }
    }

    /** A crease line is about this wide; its "area" is its length across the border times this. */
    private const val LINE_WIDTH_MM = 0.2

    private fun band(grays: List<Mat>, transpose: Boolean, depthMm: Double, s: Double, cornerMm: Double): List<Crossing> {
        val depth = min(MAX_DEPTH_MM, depthMm)
        if (depth < MIN_DEPTH_MM) return emptyList()
        val yA = ((cornerMm + FROM_MM) * s).roundToInt()
        val yB = ((cornerMm + depth) * s).roundToInt()
        val yOuter = ((cornerMm + OUTER_TO_MM) * s).roundToInt()
        val rows = yB + KERNEL_PX / 2 + 2
        val e0 = ((cornerMm + TABLE_MM) * s).roundToInt()
        val xStart = ((cornerMm + START_MM) * s).roundToInt()

        val strips = ArrayList<Mat>(grays.size)
        val covers = ArrayList<BooleanArray>(grays.size)
        var w = 0
        val coverKernel = Imgproc.getStructuringElement(Imgproc.MORPH_RECT, Size(COVER_PX, COVER_PX))
        for (g in grays) {
            val src = if (transpose) Mat().also { Core.transpose(g, it) } else g
            if (src.rows() < rows) { if (transpose) src.release(); continue }
            val strip = Mat()
            src.submat(Range(0, rows), Range.all()).convertTo(strip, CvType.CV_32F)
            w = strip.cols()
            val cover = Mat()
            Imgproc.threshold(src.submat(Range(0, rows), Range.all()), cover, 0.0, 255.0, Imgproc.THRESH_BINARY)
            Imgproc.erode(cover, cover, coverKernel)
            val c = ByteArray(rows * w).also { cover.get(0, 0, it) }
            covers += BooleanArray(rows * w) { c[it].toInt() != 0 }
            cover.release()
            if (transpose) src.release()
            // the table beyond the cut edge: replaced by the card's first row
            val first = strip.row(e0)
            for (y in 0 until e0) first.copyTo(strip.row(y))
            strips += strip
        }
        coverKernel.release()
        if (strips.size < MIN_FRAMES || xStart >= w - 10) { strips.forEach { it.release() }; return emptyList() }
        val n = strips.size
        val valid = BooleanArray(rows * w) { i -> covers.count { it[i] } > 0.8 * n }

        val nx = w - xStart
        val votes = IntArray(ANGLES.size * nx)
        var density = 0.0
        var counted = 0
        val ys = (yA until yB step 2).toList()
        val shifts = ANGLES.map { a -> IntArray(ys.size) { k -> ((ys[k] - yA) / tan(a * PI / 180)).toInt() } }
        for ((f, strip) in strips.withIndex()) {
            val energy = energy(strip)
            val ok = BooleanArray(rows * w) { valid[it] && covers[f][it] }
            // the band's usual line strength (strongest angle per pixel)
            val sample = ArrayList<Float>()
            for (y in yA until yB step 2) for (x in xStart until w step 2) {
                val i = y * w + x
                if (!ok[i]) continue
                var m = 0f
                for (e in energy) m = maxOf(m, e[i])
                sample += m
            }
            if (sample.size < 100) continue
            sample.sort()
            val median = sample[sample.size / 2]
            val mad = maxOf(1e-3f, sample.map { abs(it - median) }.sorted()[sample.size / 2])
            val hits = ByteArray(ANGLES.size * nx)
            var hitCount = 0
            for ((j, a) in ANGLES.withIndex()) {
                val e = energy[((a.toDouble() / ANGLE_STEP).roundToInt()) % energy.size]
                val shift = shifts[j]
                for (xi in 0 until nx) {
                    val x0 = xStart + xi
                    var hit = 0
                    var outerHit = 0
                    var outer = 0
                    var fine = true
                    for (k in ys.indices) {
                        val x = x0 + shift[k]
                        if (x < 0 || x >= w) { fine = false; break }
                        val i = ys[k] * w + x
                        if (!ok[i]) { fine = false; break }
                        val strong = (e[i] - median) / mad > Z_HIT
                        if (strong) hit++
                        if (ys[k] < yOuter) { outer++; if (strong) outerHit++ }
                    }
                    if (!fine) continue
                    if (hit >= HIT_SHARE * ys.size && outerHit >= OUTER_SHARE * outer) {
                        hits[j * nx + xi] = 1
                        hitCount++
                    }
                }
            }
            density += hitCount.toDouble() / (ANGLES.size * nx)
            counted++
            // a frame votes for every crossing within the tolerance of one of its hits
            val near = ByteArray(ANGLES.size * nx)
            for (j in ANGLES.indices) for (xi in 0 until nx) {
                if (hits[j * nx + xi].toInt() == 0) continue
                for (jj in maxOf(0, j - TOLERANCE_ANGLES)..min(ANGLES.size - 1, j + TOLERANCE_ANGLES)) {
                    for (xx in maxOf(0, xi - TOLERANCE_PX)..min(nx - 1, xi + TOLERANCE_PX)) near[jj * nx + xx] = 1
                }
            }
            for (i in near.indices) votes[i] += near[i]
        }
        strips.forEach { it.release() }
        if (counted < MIN_FRAMES) return emptyList()
        // Chance of a frame voting for a crossing by luck: a hit anywhere in its tolerance window, at the
        // frame's hit rate. (Leaving the crossing's own neighbourhood out of that rate looked fairer, but let
        // a glossy pebbled back and a frame's edge through on the recordings; a crease's own hits are few.)
        val window = (2 * TOLERANCE_ANGLES + 1) * (2 * TOLERANCE_PX + 1)
        val chance = 1 - (1 - density / counted).pow(window)
        val found = ArrayList<Crossing>()
        val share = DoubleArray(votes.size) { votes[it].toDouble() / counted }
        repeat(2) {
            var best = -1
            for (i in share.indices) if (best < 0 || share[i] > share[best]) best = i
            if (best < 0) return@repeat
            val excess = share[best] - chance
            if (excess < MIN_EXCESS) return@repeat
            val j = best / nx
            val xi = best % nx
            found += Crossing(xStart + xi, ANGLES[j], yA.toDouble(), (ys.last()).toDouble(), excess, counted)
            for (jj in ANGLES.indices) for (xx in maxOf(0, xi - SEPARATION_PX)..min(nx - 1, xi + SEPARATION_PX)) share[jj * nx + xx] = 0.0
        }
        return found
    }

    /** Line strength at each of 180/[ANGLE_STEP] angles: |first| + |second| derivative across the line, averaged along it. */
    private fun energy(strip: Mat): List<FloatArray> {
        val n = strip.rows() * strip.cols()
        val a = Mat()
        val b = Mat()
        return kernels.map { (k1, k2) ->
            Imgproc.filter2D(strip, a, CvType.CV_32F, k1)
            Imgproc.filter2D(strip, b, CvType.CV_32F, k2)
            Core.absdiff(a, org.opencv.core.Scalar.all(0.0), a)
            Core.absdiff(b, org.opencv.core.Scalar.all(0.0), b)
            Core.add(a, b, a)
            FloatArray(n).also { a.get(0, 0, it) }
        }.also { a.release(); b.release() }
    }

    private fun buildKernels(): List<Pair<Mat, Mat>> {
        val r = KERNEL_PX / 2
        val sig = SIGMA_PX
        return (0 until 180 step ANGLE_STEP).map { deg ->
            val t = deg * PI / 180
            val ux = kotlin.math.cos(t)
            val uy = kotlin.math.sin(t)
            val g1 = FloatArray(KERNEL_PX * KERNEL_PX)
            val g2 = FloatArray(KERNEL_PX * KERNEL_PX)
            for (yy in -r..r) for (xx in -r..r) {
                val along = xx * ux + yy * uy
                val across = -xx * uy + yy * ux
                val env = exp(-along * along / (2 * (r / 2.0) * (r / 2.0)))
                val g = exp(-across * across / (2 * sig * sig))
                val i = (yy + r) * KERNEL_PX + (xx + r)
                g1[i] = (-across / (sig * sig) * g * env).toFloat()
                g2[i] = ((across * across / sig.pow(4) - 1 / (sig * sig)) * g * env).toFloat()
            }
            fun normalised(k: FloatArray): Mat {
                val sum = k.sumOf { abs(it).toDouble() }.toFloat()
                return Mat(KERNEL_PX, KERNEL_PX, CvType.CV_32F).apply { put(0, 0, FloatArray(k.size) { k[it] / sum }) }
            }
            normalised(g1) to normalised(g2)
        }
    }
}

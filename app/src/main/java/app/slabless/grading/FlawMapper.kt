package app.slabless.grading

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import org.opencv.core.Core
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc

/** How a mark showed up across the frames of a close-up. */
enum class MarkKind {
    /** Bright in nearly every frame: whitening, a chip, a crease line. */
    PERSISTENT,
    /** Bright only at some tilts: a scratch catching the light. */
    ANGLE,
}

/**
 * A possible flaw in a corner close-up, in mm from the card's corner: x across the card from the
 * vertical edge, y down from the horizontal edge.
 */
data class FlawMark(
    val kind: MarkKind,
    val xMm: Double,
    val yMm: Double,
    val widthMm: Double,
    val heightMm: Double,
    val areaMm2: Double,
    /**
     * How strongly it stands out: its mean brightness above the band's typical level, in units of
     * the band's typical spread (the detection threshold is [FlawMapper]'s 8). Grain and sheen
     * barely clear the threshold; chips and whitening stand out far more. 0 when not measured.
     */
    val contrast: Double = 0.0,
) {
    val lengthMm get() = max(widthMm, heightMm)
}

/** The marks found in one corner, plus how much of its border could not be checked (glare in every frame). */
data class FlawMap(val marks: List<FlawMark>, val uncheckedFraction: Double)

/**
 * Finds flaws in the border band of one corner close-up from several frames that have already been
 * flattened to the same view: the card's corner at ([cornerMm], [cornerMm]), the card to the right
 * and below, [pxPerMm] pixels per mm. Corners on other sides are mirrored into this view first.
 *
 * The method, and why (tuned on real tilt footage of deliberately damaged cards):
 * - Each frame's bright, thin details are picked out with a top-hat. Damage shows bright under the
 *   torch: whitening and chips expose the white core, scratches catch the light.
 * - Torch glare lights the surface grain everywhere under it. Per frame, pixels much brighter than
 *   the border's usual colour (after a wide blur, so a small white chip doesn't count) are left out,
 *   and each pixel is stacked only from the frames where it was clear. Where glare covered nearly
 *   every frame the border is reported as unchecked instead of guessed.
 * - The stack gives two maps: the median (marks seen in every frame) and a robust high minus the
 *   median (marks seen only at some angles).
 * - Bright runs along an edge longer than [ALONG_MM] (the card's cut edge, the border/art line)
 *   are removed by subtracting an opening with a long line along that edge.
 * - Printing in the border (a copyright line) looks the same in every frame; marks seen in
 *   every frame that run along the edge without touching it are taken as print.
 * - Each pixel is judged against its own neighbourhood, so leftover grain near glare isn't a mark.
 * - Marks that fill the border's whole depth beside glare, or that are as deep as the border and
 *   at least [GRAIN_LENGTH_MM] long along it, are grain, not damage (whitening is shallow, a
 *   scratch across the border narrow, a chip compact); compact marks starting at the corner
 *   itself are always kept. Angle-only marks must be
 *   scratch-shaped (long and thin): short ones are the card stock's texture.
 */
object FlawMapper {
    /**
     * The border band checked: from just inside the cut edge to just short of the border's inner
     * end (the measured width less [BAND_INNER_GAP_MM], at most [BAND_TO_MM]).
     */
    private const val BAND_FROM_MM = 0.25
    private const val BAND_TO_MM = 2.8
    private const val BAND_INNER_GAP_MM = 0.3
    private const val ALONG_MM = 8.0
    private const val TOP_HAT_PX = 15.0
    private const val GLARE_SIGMA_MM = 1.5
    private const val GLARE_RATIO = 1.4
    private const val GLARE_ADD = 20.0
    /** A pixel needs this share of glare-free frames (and at least 3) to be checked. */
    private const val MIN_CLEAR = 0.3
    private const val LOCAL_MM = 4.0
    private const val THRESHOLD_MADS = 8.0
    private const val MIN_AREA_MM2 = 0.25
    private const val CORNER_ZONE_MM = 1.5
    private const val CORNER_MAX_MM = 8.0
    /** Trading cards' corners are rounded with about this radius. */
    private const val CORNER_RADIUS_MM = 3.0
    /** The rim: the outer part of the rounded corner, this deep. */
    private const val RIM_MM = 0.8
    private const val RIM_MAX_AREA_MM2 = 0.8
    private const val RIM_SHARE = 0.6
    private const val GLARE_MIN_AREA_MM2 = 1.0
    private const val STRIP_MIN_MM = 5.0
    private const val STRIP_MAX_CONTRAST = 18.0
    /** A mark starting closer than this to the cut edge touches it (whitening, chips). */
    private const val EDGE_TOUCH_MM = 0.6
    private const val PRINT_MIN_MM = 2.5
    private const val GRAIN_LENGTH_MM = 3.0
    private const val GLARE_GRAIN_SHARE = 0.2
    /** Share of the band's depth a mark must span to count as filling it. */
    private const val GRAIN_DEPTH_SHARE = 0.7
    private const val LINE_MIN_MM = 3.0
    private const val LINE_ASPECT = 3.0

    /**
     * [borderAcrossMm]: width of the border beside the side (vertical) edge; [borderDownMm]: beside
     * the top (horizontal) edge, as measured on the full-card video.
     */
    fun map(
        frames: List<Mat>,
        borderAcrossMm: Double = 3.0,
        borderDownMm: Double = 3.0,
        pxPerMm: Double = 30.0,
        cornerMm: Double = 2.0,
    ): FlawMap {
        require(frames.isNotEmpty())
        val w = frames[0].width()
        val h = frames[0].height()
        val n = frames.size
        val s = pxPerMm
        val edge = (cornerMm + BAND_FROM_MM) * s
        val depthX = min(BAND_TO_MM, borderAcrossMm - BAND_INNER_GAP_MM).coerceAtLeast(BAND_FROM_MM + 0.5)
        val depthY = min(BAND_TO_MM, borderDownMm - BAND_INNER_GAP_MM).coerceAtLeast(BAND_FROM_MM + 0.5)
        val innerX = (cornerMm + depthX) * s
        val innerY = (cornerMm + depthY) * s
        fun inBand(x: Int, y: Int) = x >= edge && y >= edge && (x < innerX || y < innerY)
        // The card's corner is rounded: the rim along the curve catches the torch like the straight
        // cut edges do. Small marks lying mostly on it are that sheen, not damage.
        val r = CORNER_RADIUS_MM * s
        val c0 = cornerMm * s + r
        val rimIn = (r - RIM_MM * s) * (r - RIM_MM * s)
        fun onRim(x: Int, y: Int) = x < c0 && y < c0 && (c0 - x) * (c0 - x) + (c0 - y) * (c0 - y) > rimIn

        val tops = ArrayList<ByteArray>(n)
        val glare = ArrayList<BooleanArray>(n)
        val seen = IntArray(w * h)
        val topKernel = Imgproc.getStructuringElement(Imgproc.MORPH_ELLIPSE, Size(TOP_HAT_PX, TOP_HAT_PX))
        for (frame in frames) {
            val gray = Mat()
            Imgproc.cvtColor(frame, gray, Imgproc.COLOR_BGR2GRAY)
            val g = ByteArray(w * h).also { gray.get(0, 0, it) }
            for (i in g.indices) if (g[i].toInt() != 0) seen[i]++
            val top = Mat()
            Imgproc.morphologyEx(gray, top, Imgproc.MORPH_TOPHAT, topKernel)
            tops += ByteArray(w * h).also { top.get(0, 0, it) }
            top.release()
            val blur = Mat()
            Imgproc.GaussianBlur(gray, blur, Size(0.0, 0.0), GLARE_SIGMA_MM * s)
            val b = ByteArray(w * h).also { blur.get(0, 0, it) }
            blur.release()
            gray.release()
            val band = ArrayList<Int>()
            for (y in 0 until h step 4) for (x in 0 until w step 4) {
                if (inBand(x, y)) (b[y * w + x].toInt() and 0xff).let { if (it > 0) band += it }
            }
            band.sort()
            val limit = (if (band.isEmpty()) 128 else band[band.size / 2]) * GLARE_RATIO + GLARE_ADD
            glare += BooleanArray(w * h) { (b[it].toInt() and 0xff) > limit }
        }
        topKernel.release()

        val persist = ByteArray(w * h)
        val flash = ByteArray(w * h)
        val clear = IntArray(w * h)
        val vals = IntArray(n)
        for (i in 0 until w * h) {
            var k = 0
            for (f in 0 until n) if (!glare[f][i]) vals[k++] = tops[f][i].toInt() and 0xff
            clear[i] = k
            if (k < 3) continue
            vals.sort(0, k)
            val median = vals[k / 2]
            val high = vals[k - 1 - k / 6] // ignores the brightest ~15%: a single flash of glare
            persist[i] = median.toByte()
            flash[i] = (high - median).coerceIn(0, 255).toByte()
        }
        val minClear = max(3.0, n * MIN_CLEAR)
        fun checked(i: Int) = seen[i] > n * 0.6 && clear[i] >= minClear

        var bandPx = 0
        var uncheckedPx = 0
        for (y in 0 until h step 2) for (x in 0 until w step 2) {
            val i = y * w + x
            if (inBand(x, y) && seen[i] > n * 0.6) {
                bandPx++
                if (clear[i] < minClear) uncheckedPx++
            }
        }

        val marks = ArrayList<FlawMark>()
        for ((kind, raw) in listOf(MarkKind.PERSISTENT to persist, MarkKind.ANGLE to flash)) {
            val data = normaliseLocally(withoutLongRuns(raw, w, h, innerX, innerY, s), w, h, s)
            val sample = ArrayList<Int>()
            for (y in 0 until h step 2) for (x in 0 until w step 2) {
                val i = y * w + x
                if (inBand(x, y) && checked(i)) sample += data[i].toInt() and 0xff
            }
            if (sample.isEmpty()) continue
            sample.sort()
            val median = sample[sample.size / 2].toDouble()
            val mad = max(1.0, sample.map { abs(it - median) }.sorted()[sample.size / 2])
            val threshold = median + THRESHOLD_MADS * mad
            val maskData = ByteArray(w * h)
            for (y in 0 until h) for (x in 0 until w) {
                val i = y * w + x
                if (inBand(x, y) && checked(i) && (data[i].toInt() and 0xff) > threshold) maskData[i] = -1
            }
            val mask = Mat(h, w, CvType.CV_8UC1).apply { put(0, 0, maskData) }
            Imgproc.morphologyEx(mask, mask, Imgproc.MORPH_CLOSE, Imgproc.getStructuringElement(Imgproc.MORPH_ELLIPSE, Size(7.0, 7.0)))
            val labels = Mat()
            val stats = Mat()
            val centroids = Mat()
            val count = Imgproc.connectedComponentsWithStats(mask, labels, stats, centroids)
            val labelData = IntArray(w * h).also { labels.get(0, 0, it) }
            for (c in 1 until count) {
                val area = stats.get(c, Imgproc.CC_STAT_AREA)[0] / (s * s)
                if (area < MIN_AREA_MM2) continue
                val left = stats.get(c, Imgproc.CC_STAT_LEFT)[0]
                val top = stats.get(c, Imgproc.CC_STAT_TOP)[0]
                val bw = stats.get(c, Imgproc.CC_STAT_WIDTH)[0]
                val bh = stats.get(c, Imgproc.CC_STAT_HEIGHT)[0]
                var sum = 0.0
                var cnt = 0
                for (yy in top.toInt() until (top + bh).toInt()) for (xx in left.toInt() until (left + bw).toInt()) {
                    val i = yy * w + xx
                    if (labelData[i] != c) continue
                    sum += (data[i].toInt() and 0xff) - median
                    cnt++
                }
                val mark = FlawMark(kind, left / s - cornerMm, top / s - cornerMm, bw / s, bh / s, area, if (cnt == 0) 0.0 else sum / cnt / mad)
                // a chip or fold at the corner is compact; a long patch starting there is grain
                val atCorner = mark.xMm < CORNER_ZONE_MM && mark.yMm < CORNER_ZONE_MM && mark.lengthMm <= CORNER_MAX_MM
                // depth across the border and length along it, for the side edge and the top edge
                val sideDeep = mark.xMm < 0.6 && mark.widthMm >= GRAIN_DEPTH_SHARE * (depthX - BAND_FROM_MM)
                val topDeep = mark.yMm < 0.6 && mark.heightMm >= GRAIN_DEPTH_SHARE * (depthY - BAND_FROM_MM)
                val fillsDepth = sideDeep || topDeep
                // Damage is shallow (edge whitening), narrow (a scratch across the border) or compact
                // (a chip): a patch as deep as the border and long along it is the stock's grain.
                val patch = (sideDeep && mark.heightMm >= GRAIN_LENGTH_MM) || (topDeep && mark.widthMm >= GRAIN_LENGTH_MM)
                if (!atCorner && patch) continue
                if (atCorner && area < RIM_MAX_AREA_MM2) {
                    var on = 0
                    var all = 0
                    for (yy in top.toInt() until (top + bh).toInt()) for (xx in left.toInt() until (left + bw).toInt()) {
                        if (labelData[yy * w + xx] != c) continue
                        all++
                        if (onRim(xx, yy)) on++
                    }
                    if (all > 0 && on >= RIM_SHARE * all) continue
                }
                val nearGlare = glareNear(glare, left, top, bw, bh, w, h, s, ::inBand) >= GLARE_GRAIN_SHARE
                if (!atCorner && fillsDepth && nearGlare) continue
                // beside glare the stock's grain lights up in small specks: only clear marks count there
                if (!atCorner && nearGlare && area < GLARE_MIN_AREA_MM2) continue
                // Printing (the copyright line, frame lines) looks the same at every tilt; a scratch
                // catches the light only at some. A mark seen in every frame, away from the cut edge
                // and running along it like a line of text, is print.
                val printAlongSide = mark.xMm >= EDGE_TOUCH_MM && mark.heightMm >= PRINT_MIN_MM && mark.heightMm >= LINE_ASPECT * mark.widthMm
                val printAlongTop = mark.yMm >= EDGE_TOUCH_MM && mark.widthMm >= PRINT_MIN_MM && mark.widthMm >= LINE_ASPECT * mark.heightMm
                if (kind == MarkKind.PERSISTENT && !atCorner && (printAlongSide || printAlongTop)) continue
                // A long, faint strip along an edge is the cut edge or grain along that side (seen on
                // several clean cards); real edge damage that long stands out more.
                val alongEdge = (mark.xMm < EDGE_TOUCH_MM && mark.heightMm >= STRIP_MIN_MM) || (mark.yMm < EDGE_TOUCH_MM && mark.widthMm >= STRIP_MIN_MM)
                if (!atCorner && alongEdge && mark.contrast < STRIP_MAX_CONTRAST) continue
                if (kind == MarkKind.ANGLE) {
                    val line = mark.lengthMm >= LINE_MIN_MM && mark.lengthMm >= LINE_ASPECT * min(mark.widthMm, mark.heightMm)
                    if (!line) continue
                }
                marks += mark
            }
            listOf(mask, labels, stats, centroids).forEach { it.release() }
        }
        return FlawMap(marks, if (bandPx == 0) 1.0 else uncheckedPx.toDouble() / bandPx)
    }

    /** Subtracts an opening with a long line along each edge's band: removes bright runs along the edges. */
    private fun withoutLongRuns(src: ByteArray, w: Int, h: Int, innerX: Double, innerY: Double, s: Double): ByteArray {
        val m = Mat(h, w, CvType.CV_8UC1).apply { put(0, 0, src) }
        val len = (ALONG_MM * s).toInt() or 1
        val down = Mat()
        Imgproc.morphologyEx(m, down, Imgproc.MORPH_OPEN, Imgproc.getStructuringElement(Imgproc.MORPH_RECT, Size(1.0, len.toDouble())))
        val across = Mat()
        Imgproc.morphologyEx(m, across, Imgproc.MORPH_OPEN, Imgproc.getStructuringElement(Imgproc.MORPH_RECT, Size(len.toDouble(), 1.0)))
        val d = ByteArray(w * h).also { down.get(0, 0, it) }
        val a = ByteArray(w * h).also { across.get(0, 0, it) }
        listOf(m, down, across).forEach { it.release() }
        val out = ByteArray(w * h)
        for (y in 0 until h) for (x in 0 until w) {
            val i = y * w + x
            val base = when {
                x < innerX && y < innerY -> 0 // the corner itself: both edges meet, keep everything
                x < innerX -> d[i].toInt() and 0xff
                else -> a[i].toInt() and 0xff
            }
            out[i] = ((src[i].toInt() and 0xff) - base).coerceIn(0, 255).toByte()
        }
        return out
    }

    /** Each pixel relative to its neighbourhood's median, scaled by the neighbourhood's spread. */
    private fun normaliseLocally(src: ByteArray, w: Int, h: Int, s: Double): ByteArray {
        val m = Mat(h, w, CvType.CV_8UC1).apply { put(0, 0, src) }
        val k = (LOCAL_MM * s).toInt() or 1
        val level = Mat()
        Imgproc.medianBlur(m, level, k)
        val dev = Mat()
        Core.absdiff(m, level, dev)
        val spread = Mat()
        Imgproc.medianBlur(dev, spread, k)
        val l = ByteArray(w * h).also { level.get(0, 0, it) }
        val sp = ByteArray(w * h).also { spread.get(0, 0, it) }
        listOf(m, level, dev, spread).forEach { it.release() }
        // A typical glare-free spread (2) keeps values on the same scale as the global statistics.
        return ByteArray(w * h) {
            val d = (src[it].toInt() and 0xff) - (l[it].toInt() and 0xff)
            (d * 2 / max(2, sp[it].toInt() and 0xff) + 2).coerceIn(0, 255).toByte()
        }
    }

    /** Average share of frames with glare in the border band within 2 mm of a mark. */
    private fun glareNear(
        glare: List<BooleanArray>, left: Double, top: Double, bw: Double, bh: Double,
        w: Int, h: Int, s: Double, inBand: (Int, Int) -> Boolean,
    ): Double {
        val x0 = (left - 2 * s).toInt().coerceAtLeast(0)
        val y0 = (top - 2 * s).toInt().coerceAtLeast(0)
        val x1 = (left + bw + 2 * s).toInt().coerceAtMost(w - 1)
        val y1 = (top + bh + 2 * s).toInt().coerceAtMost(h - 1)
        var sum = 0.0
        var count = 0
        for (y in y0..y1 step 4) for (x in x0..x1 step 4) {
            if (!inBand(x, y)) continue
            sum += glare.count { it[y * w + x] }.toDouble() / glare.size
            count++
        }
        return if (count == 0) 0.0 else sum / count
    }
}

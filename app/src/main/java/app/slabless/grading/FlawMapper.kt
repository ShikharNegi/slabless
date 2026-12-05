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
    /** A fold line crossing the border ([CreaseFinder]). */
    CREASE,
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
 * - A top-hat only sees things narrower than itself (0.5 mm), so whitening and chips are also looked for
 *   whole: where the border is steadily lighter than it usually is at the same depth in from the cut edge.
 *   Only patches starting at the cut edge count there (a light printed shape inside the border isn't wear).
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
    /** Tests only: called with every candidate mark, what became of it, and its [Shape]. */
    @Volatile internal var onComponent: ((FlawMark, String, Shape) -> Unit)? = null
    /** Tests only: called with each map the marks are looked for in (name, one byte per pixel, width, height). */
    @Volatile internal var onMap: ((String, ByteArray, Int, Int) -> Unit)? = null

    /** A candidate mark's line shape: angle of its long axis (0° = along the top edge), length and thickness, mm. */
    internal data class Shape(val angleDeg: Double, val lengthMm: Double, val thicknessMm: Double)

    internal fun shapeOf(labels: IntArray, c: Int, left: Int, top: Int, bw: Int, bh: Int, w: Int, s: Double): Shape {
        var n = 0.0; var mx = 0.0; var my = 0.0
        for (y in top until top + bh) for (x in left until left + bw) if (labels[y * w + x] == c) { n++; mx += x; my += y }
        if (n == 0.0) return Shape(0.0, 0.0, 0.0)
        mx /= n; my /= n
        var sxx = 0.0; var syy = 0.0; var sxy = 0.0
        for (y in top until top + bh) for (x in left until left + bw) if (labels[y * w + x] == c) {
            sxx += (x - mx) * (x - mx); syy += (y - my) * (y - my); sxy += (x - mx) * (y - my)
        }
        sxx /= n; syy /= n; sxy /= n
        val tr = sxx + syy
        val det = sxx * syy - sxy * sxy
        val l1 = tr / 2 + kotlin.math.sqrt(max(0.0, tr * tr / 4 - det))
        val l2 = max(0.0, tr / 2 - kotlin.math.sqrt(max(0.0, tr * tr / 4 - det)))
        val angle = Math.toDegrees(0.5 * kotlin.math.atan2(2 * sxy, sxx - syy))
        // a uniform bar of length L has variance L²/12 along it
        return Shape(angle, kotlin.math.sqrt(12 * l1) / s, kotlin.math.sqrt(12 * l2) / s)
    }

    /**
     * The border band checked: from just inside the cut edge to just short of the border's inner
     * end (the measured width less [BAND_INNER_GAP_MM], at most [BAND_TO_MM]).
     */
    private const val BAND_FROM_MM = 0.25
    private const val BAND_TO_MM = 2.8
    private const val BAND_INNER_GAP_MM = 0.3
    private const val ALONG_MM = 8.0
    private const val TOP_HAT_PX = 15.0
    /** Depth steps (px) of the border's brightness profile that whitening is measured against. */
    private const val DEPTH_BIN_PX = 3.0
    private const val PASS_FINE = 0
    private const val PASS_WHITE = 1
    private const val PASS_ANGLE = 2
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
    /** Trading cards' corners are rounded with about this radius (3.5 mm fits all the test cards better than 3). */
    private const val CORNER_RADIUS_MM = 3.5
    /** The rim: the outer part of the rounded corner, this deep. */
    private const val RIM_MM = 0.8
    private const val RIM_MAX_AREA_MM2 = 0.8
    private const val RIM_SHARE = 0.6
    /**
     * A white spot this small still counts at the corner when it is this clear and starts this far inside the
     * rounded corner's curve (the rim's sheen straddles the curve; on the clean close-ups no white spot that
     * starts inside it reached contrast 20).
     */
    private const val FLECK_MIN_AREA_MM2 = 0.1
    private const val FLECK_MIN_CONTRAST = 40.0
    private const val FLECK_INSIDE_MM = 0.1
    /** Table colour is sampled this far out from the card's edges... */
    private const val TABLE_FROM_MM = 0.3
    /** ...up to this short of the edge... */
    private const val TABLE_GAP_MM = 0.5
    /** ...along this length of each side past the corner. */
    private const val TABLE_ALONG_MM = 8.0
    private const val TABLE_SPREAD_SCALE = 1.2
    private const val TABLE_MIN_DE = 8.0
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
    /**
     * Steady detail ([printDetail]) under an ANGLE mark running along the edge that makes it print, not a scratch.
     * The copyright line on a silver border read 4.5–10.4 (video1–3, frames shrunk by Windows' decoder, so the
     * phone's are sharper); line-shaped ANGLE marks on plain border 1.3–1.6.
     */
    private const val PRINT_DETAIL_MADS = 3.0
    private const val LINE_MIN_MM = 3.0
    private const val LINE_ASPECT = 3.0
    /**
     * A light-catching mark at least this colourful when lit, and no more than [HOLO_FADE] less than
     * usual, is foil or ink catching the light: a scratch reflects the torch white, washing the colour out.
     */
    private const val HOLO_MIN_CHROMA = 25.0
    private const val HOLO_FADE = 5.0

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
        // The card's corner is rounded, so the square band's corner holds a little table. Where that
        // table looks like table (its colour across the frames matches the table beside the card) it
        // is left out of the band like the cut edges are: a red mat is brighter than a dark-blue
        // border and showed up as a "mark" at every corner. A worn or bent corner sticks out past the
        // ideal curve but is white or grey, not table-coloured, so it stays in. The rim along the
        // curve catches the torch like the straight cut edges do: small marks lying mostly on it are
        // that sheen, not damage.
        val r = CORNER_RADIUS_MM * s
        val c0 = cornerMm * s + r
        val rimIn = (r - RIM_MM * s) * (r - RIM_MM * s)
        val table = tableBeyondCurve(frames, w, h, s, cornerMm, c0, r - BAND_FROM_MM * s)
        fun inBand(x: Int, y: Int) = x >= edge && y >= edge && (x < innerX || y < innerY) && !table[y * w + x]
        /** mm in from the card's outline, rounded corner included. */
        fun depthMm(x: Int, y: Int) = (if (x < c0 && y < c0) r - kotlin.math.hypot(c0 - x, c0 - y) else min(x, y) - cornerMm * s) / s

        /** How close to the outline a candidate comes, mm. */
        fun shallowest(labels: IntArray, c: Int, left: Int, top: Int, bw: Int, bh: Int): Double {
            var best = Double.MAX_VALUE
            for (yy in top until top + bh) for (xx in left until left + bw) if (labels[yy * w + xx] == c) best = min(best, depthMm(xx, yy))
            return best
        }

        fun onRim(x: Int, y: Int) = x < c0 && y < c0 && (c0 - x) * (c0 - x) + (c0 - y) * (c0 - y) > rimIn

        val tops = ArrayList<ByteArray>(n)
        val glare = ArrayList<BooleanArray>(n)
        val valid = ArrayList<BooleanArray>(n)
        val seen = IntArray(w * h)
        val topKernel = Imgproc.getStructuringElement(Imgproc.MORPH_ELLIPSE, Size(TOP_HAT_PX, TOP_HAT_PX))
        val grays = ArrayList<ByteArray>(n)
        // Where a frame has no picture (black, outside what the close-up showed), the top-hat's
        // neighbourhood reaches into black and makes the border beside it look bright: only pixels
        // at least that far from a frame's uncovered part count for that frame.
        val coverKernel = Imgproc.getStructuringElement(Imgproc.MORPH_RECT, Size(TOP_HAT_PX + 4, TOP_HAT_PX + 4))
        for (frame in frames) {
            val gray = Mat()
            Imgproc.cvtColor(frame, gray, Imgproc.COLOR_BGR2GRAY)
            val cover = Mat()
            Imgproc.threshold(gray, cover, 0.0, 255.0, Imgproc.THRESH_BINARY)
            Imgproc.erode(cover, cover, coverKernel)
            val c = ByteArray(w * h).also { cover.get(0, 0, it) }
            cover.release()
            val ok = BooleanArray(w * h) { c[it].toInt() != 0 }
            valid += ok
            for (i in ok.indices) if (ok[i]) seen[i]++
            val top = Mat()
            Imgproc.morphologyEx(gray, top, Imgproc.MORPH_TOPHAT, topKernel)
            tops += ByteArray(w * h).also { top.get(0, 0, it) }
            grays += ByteArray(w * h).also { gray.get(0, 0, it) }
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
        coverKernel.release()

        val persist = ByteArray(w * h)
        val steady = IntArray(w * h)
        val flash = ByteArray(w * h)
        val clear = IntArray(w * h)
        val vals = IntArray(n)
        val grayVals = IntArray(n)
        for (i in 0 until w * h) {
            var k = 0
            for (f in 0 until n) if (valid[f][i] && !glare[f][i]) {
                grayVals[k] = grays[f][i].toInt() and 0xff
                vals[k++] = tops[f][i].toInt() and 0xff
            }
            clear[i] = k
            if (k < 3) continue
            vals.sort(0, k)
            grayVals.sort(0, k)
            val median = vals[k / 2]
            val high = vals[k - 1 - k / 6] // ignores the brightest ~15%: a single flash of glare
            persist[i] = median.toByte()
            steady[i] = grayVals[k / 2]
            flash[i] = (high - median).coerceIn(0, 255).toByte()
        }
        val minClear = max(3.0, n * MIN_CLEAR)
        fun checked(i: Int) = seen[i] > n * 0.6 && clear[i] >= minClear
        val lighter = lighterThanBorder(steady, w, h, s, cornerMm, c0, r) { x, y -> inBand(x, y) && checked(y * w + x) }

        // How much printed detail the border usually shows (the steady top-hat, before the long-run removal and
        // local normalising that the mark search uses): its median and spread over the band, for [printDetail].
        val (persistMedian, persistMad) = run {
            val sample = ArrayList<Int>()
            for (y in 0 until h step 2) for (x in 0 until w step 2) {
                val i = y * w + x
                if (inBand(x, y) && checked(i)) sample += persist[i].toInt() and 0xff
            }
            if (sample.isEmpty()) 0.0 to 1.0 else {
                sample.sort()
                val m = sample[sample.size / 2].toDouble()
                m to max(1.0, sample.map { abs(it - m) }.sorted()[sample.size / 2])
            }
        }

        /** Mean steady detail inside a box, in the band's spreads above its usual level: high over printed text. */
        fun printDetail(left: Int, top: Int, bw: Int, bh: Int): Double {
            var sum = 0.0
            var cnt = 0
            for (yy in top until top + bh) for (xx in left until left + bw) {
                val i = yy * w + xx
                if (!inBand(xx, yy) || !checked(i)) continue
                sum += persist[i].toInt() and 0xff
                cnt++
            }
            return if (cnt == 0) 0.0 else (sum / cnt - persistMedian) / persistMad
        }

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
        val whiteMarks = ArrayList<FlawMark>()
        // The fine top-hat sees specks and thin lines, but nothing of a patch wider than itself: whitening or a
        // chip a millimetre or two across was missed whole (Dec 2026: a corner worn white read as clean). The
        // lighter-than-the-border map sees such patches whole. It also sees printed shapes in the border (a
        // label's light end), which whitening isn't: whitening starts at the cut edge.
        for ((pass, raw) in listOf(PASS_FINE to persist, PASS_WHITE to lighter, PASS_ANGLE to flash)) {
            val kind = if (pass == PASS_ANGLE) MarkKind.ANGLE else MarkKind.PERSISTENT
            val data = normaliseLocally(withoutLongRuns(raw, w, h, innerX, innerY, s), w, h, s)
            onMap?.let { report ->
                val name = listOf("fine", "white", "angle")[pass]
                report("$name-raw", raw, w, h)
                report(name, data, w, h)
                report("$name-band", ByteArray(w * h) { i -> if (inBand(i % w, i / w) && checked(i)) -1 else 0 }, w, h)
            }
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
                if (area < (if (pass == PASS_WHITE) FLECK_MIN_AREA_MM2 else MIN_AREA_MM2)) continue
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
                fun note(verdict: String) = onComponent?.invoke(mark, if (pass == PASS_WHITE) "[white] $verdict" else verdict, shapeOf(labelData, c, left.toInt(), top.toInt(), bw.toInt(), bh.toInt(), w, s))
                // depth across the border and length along it, for the side edge and the top edge
                val sideDeep = mark.xMm < 0.6 && mark.widthMm >= GRAIN_DEPTH_SHARE * (depthX - BAND_FROM_MM)
                val topDeep = mark.yMm < 0.6 && mark.heightMm >= GRAIN_DEPTH_SHARE * (depthY - BAND_FROM_MM)
                val fillsDepth = sideDeep || topDeep
                // A chip or fold at the corner is compact; a long patch starting there is grain. The
                // corner is rounded, so a spot on its curve can start up to its radius along one edge
                // (a white fleck 2 mm along on a white mat, card-videos16); a patch as deep as the border
                // there is still the grain beside glare.
                val atCorner = mark.lengthMm <= CORNER_MAX_MM && min(mark.xMm, mark.yMm) < CORNER_ZONE_MM &&
                    (max(mark.xMm, mark.yMm) < CORNER_ZONE_MM || (max(mark.xMm, mark.yMm) < CORNER_RADIUS_MM && !fillsDepth))
                // Damage is shallow (edge whitening), narrow (a scratch across the border) or compact
                // (a chip): a patch as deep as the border and long along it is the stock's grain.
                val patch = (sideDeep && mark.heightMm >= GRAIN_LENGTH_MM) || (topDeep && mark.widthMm >= GRAIN_LENGTH_MM)
                if (!atCorner && patch) { note("!atCorner && patch"); continue }
                // A white fleck chipped out just inside the rounded corner (video6, Dec 5: ~0.2 mm², 0.1–0.9 mm in
                // from the curve on a dark-blue back) is small and lies on the rim, but the rim's sheen straddles the
                // curve and is fainter: a clear spot that starts inside the curve is a chip.
                val fleck = pass == PASS_WHITE && atCorner && mark.contrast >= FLECK_MIN_CONTRAST &&
                    shallowest(labelData, c, left.toInt(), top.toInt(), bw.toInt(), bh.toInt()) >= FLECK_INSIDE_MM
                if (area < MIN_AREA_MM2 && !fleck) continue
                if (atCorner && area < RIM_MAX_AREA_MM2 && !fleck) {
                    var on = 0
                    var all = 0
                    for (yy in top.toInt() until (top + bh).toInt()) for (xx in left.toInt() until (left + bw).toInt()) {
                        if (labelData[yy * w + xx] != c) continue
                        all++
                        if (onRim(xx, yy)) on++
                    }
                    if (all > 0 && on >= RIM_SHARE * all) { note("all > 0 && on >= RIM_SHARE * all"); continue }
                }
                val nearGlare = glareNear(glare, left, top, bw, bh, w, h, s, ::inBand) >= GLARE_GRAIN_SHARE
                if (!atCorner && fillsDepth && nearGlare) { note("!atCorner && fillsDepth && nearGlare"); continue }
                // beside glare the stock's grain lights up in small specks: only clear marks count there
                if (!atCorner && nearGlare && area < GLARE_MIN_AREA_MM2) { note("!atCorner && nearGlare && area < GLARE_MIN_AREA_MM2"); continue }
                // Printing (the copyright line, frame lines) looks the same at every tilt; a scratch
                // catches the light only at some. A mark seen in every frame, away from the cut edge
                // and running along it like a line of text, is print.
                val printAlongSide = mark.xMm >= EDGE_TOUCH_MM && mark.heightMm >= PRINT_MIN_MM && mark.heightMm >= LINE_ASPECT * mark.widthMm
                val printAlongTop = mark.yMm >= EDGE_TOUCH_MM && mark.widthMm >= PRINT_MIN_MM && mark.widthMm >= LINE_ASPECT * mark.heightMm
                if (kind == MarkKind.PERSISTENT && !atCorner && (printAlongSide || printAlongTop)) { note("kind == MarkKind.PERSISTENT && !atCorner && (printAlongSide "); continue }
                // A long, faint strip along an edge is the cut edge or grain along that side (seen on
                // several clean cards); real edge damage that long stands out more.
                val alongEdge = (mark.xMm < EDGE_TOUCH_MM && mark.heightMm >= STRIP_MIN_MM) || (mark.yMm < EDGE_TOUCH_MM && mark.widthMm >= STRIP_MIN_MM)
                if (!atCorner && alongEdge && mark.contrast < STRIP_MAX_CONTRAST) { note("!atCorner && alongEdge && mark.contrast < STRIP_MAX_CONTRAST"); continue }
                if (kind == MarkKind.ANGLE) {
                    // Printed text in a foil border (the copyright line on a silver border, video3): the foil between
                    // the letters shines at some tilts and the ink doesn't, so the line flashes like a scratch that
                    // catches the light. A scratch on a plain border hardly shows in the steady picture; text does.
                    if (printAlongSide || printAlongTop) {
                        val detail = printDetail(left.toInt(), top.toInt(), bw.toInt(), bh.toInt())
                        if (detail >= PRINT_DETAIL_MADS) { note("print along the edge, lit at some tilts (detail %.1f)".format(detail)); continue }
                    }
                    val line = mark.lengthMm >= LINE_MIN_MM && mark.lengthMm >= LINE_ASPECT * min(mark.widthMm, mark.heightMm)
                    if (!line) { note("!line"); continue }
                    // Holo foil splits the torch's light into colour as it turns toward it; a scratch
                    // catches it white. A mark whose light stays colourful is the foil's pattern (a holo
                    // confetti border, card-videos12), not damage.
                    if (holoFlash(frames, labelData, c, left.toInt(), top.toInt(), bw.toInt(), bh.toInt(), w, valid, glare)) { note("holoFlash(frames, labelData, c, left.toInt(), top.toInt(), b"); continue }
                }
                if (pass == PASS_WHITE) {
                    if (shallowest(labelData, c, left.toInt(), top.toInt(), bw.toInt(), bh.toInt()) >= EDGE_TOUCH_MM) { note("not at the cut edge"); continue }
                    note("kept")
                    whiteMarks += mark
                    continue
                }
                note("kept")
                marks += mark
            }
            listOf(mask, labels, stats, centroids).forEach { it.release() }
        }
        // A patch both maps found counts once, as the lighter-than-the-border map sees it (whole).
        marks.removeAll { m -> m.kind == MarkKind.PERSISTENT && whiteMarks.any { it.overlaps(m) } }
        marks += whiteMarks
        marks += CreaseFinder.find(frames, depthX, depthY, s, cornerMm)
        return FlawMap(marks, if (bandPx == 0) 1.0 else uncheckedPx.toDouble() / bandPx)
    }

    /**
     * Whether the light component [c] of [labels] catches is coloured: per pixel, its chroma in the
     * frame where it's brightest (of the frames without glare) against its usual (median) chroma,
     * averaged over the mark. Lab chroma as OpenCV's 8-bit Lab gives it (a and b around 128).
     */
    private fun holoFlash(
        frames: List<Mat>, labels: IntArray, c: Int, left: Int, top: Int, bw: Int, bh: Int, w: Int,
        valid: List<BooleanArray>, glare: List<BooleanArray>,
    ): Boolean {
        val n = frames.size
        val labs = frames.map { f ->
            val roi = f.submat(top, top + bh, left, left + bw)
            val lab = Mat()
            Imgproc.cvtColor(roi, lab, Imgproc.COLOR_BGR2Lab)
            roi.release()
            ByteArray(bw * bh * 3).also { lab.get(0, 0, it); lab.release() }
        }
        val chroma = DoubleArray(n)
        var litSum = 0.0
        var usualSum = 0.0
        var count = 0
        for (yy in 0 until bh) for (xx in 0 until bw) {
            val i = (top + yy) * w + left + xx
            if (labels[i] != c) continue
            var k = 0
            var brightest = -1
            var litChroma = 0.0
            for (f in 0 until n) {
                if (!valid[f][i] || glare[f][i]) continue
                val j = (yy * bw + xx) * 3
                val l = labs[f][j].toInt() and 0xff
                val ch = kotlin.math.hypot((labs[f][j + 1].toInt() and 0xff) - 128.0, (labs[f][j + 2].toInt() and 0xff) - 128.0)
                chroma[k++] = ch
                if (l > brightest) { brightest = l; litChroma = ch }
            }
            if (k < 3) continue
            chroma.sort(0, k)
            litSum += litChroma
            usualSum += chroma[k / 2]
            count++
        }
        if (count == 0) return false
        val lit = litSum / count
        return lit >= HOLO_MIN_CHROMA && lit >= usualSum / count - HOLO_FADE
    }

    @Volatile var lastTableInfo = ""

    /**
     * Pixels in the corner square, outside a curve of [radius] (px) around ([c0], [c0]), whose
     * median colour across the frames is the table's: sampled in strips just beside the card's two
     * edges, away from the corner. Lab distance within [TABLE_SPREAD_SCALE] × the table's own spread
     * (wood grain varies) and at least [TABLE_MIN_DE].
     */
    private fun tableBeyondCurve(frames: List<Mat>, w: Int, h: Int, s: Double, cornerMm: Double, c0: Double, radius: Double): BooleanArray {
        val out = BooleanArray(w * h)
        val n = frames.size
        val labs = frames.map { f ->
            val lab = Mat()
            Imgproc.cvtColor(f, lab, Imgproc.COLOR_BGR2Lab)
            ByteArray(w * h * 3).also { lab.get(0, 0, it); lab.release() }
        }
        val grays = frames.map { f ->
            val g = Mat()
            Imgproc.cvtColor(f, g, Imgproc.COLOR_BGR2GRAY)
            ByteArray(w * h).also { g.get(0, 0, it); g.release() }
        }
        val ch = IntArray(n)
        fun median(x: Int, y: Int): IntArray? {
            val i = y * w + x
            val res = IntArray(3)
            for (c in 0..2) {
                var k = 0
                for (f in 0 until n) if (grays[f][i].toInt() != 0) ch[k++] = labs[f][i * 3 + c].toInt() and 0xff
                if (k < 3) return null
                java.util.Arrays.sort(ch, 0, k)
                res[c] = ch[k / 2]
            }
            return res
        }
        fun de(a: IntArray, b: IntArray): Double {
            // 8-bit Lab: L is scaled by 255/100
            val dl = (a[0] - b[0]) * 100.0 / 255
            val da = (a[1] - b[1]).toDouble()
            val db = (a[2] - b[2]).toDouble()
            return kotlin.math.sqrt(dl * dl + da * da + db * db)
        }
        val from = (TABLE_FROM_MM * s).toInt()
        val to = ((cornerMm - TABLE_GAP_MM) * s).toInt()
        val along = (TABLE_ALONG_MM * s).toInt()
        val start = c0.toInt()
        val samples = ArrayList<IntArray>()
        if (to > from) {
            for (a in start until minOf(start + along, maxOf(w, h)) step 3) for (d in from until to step 3) {
                if (a < h) median(d, a)?.let { samples += it } // beside the side edge
                if (a < w) median(a, d)?.let { samples += it } // beside the top edge
            }
        }
        if (samples.size < 20) {
            lastTableInfo = "table: too few samples"
            return out
        }
        val ref = IntArray(3) { c -> samples.map { it[c] }.sorted()[samples.size / 2] }
        val dists = samples.map { de(it, ref) }.sorted()
        val limit = maxOf(TABLE_MIN_DE, dists[(dists.size * 0.85).toInt()] * TABLE_SPREAD_SCALE)
        val r2 = radius * radius
        var count = 0
        val end = minOf(c0.toInt(), w, h)
        for (y in 0 until end) for (x in 0 until end) {
            val dx = c0 - x
            val dy = c0 - y
            if (dx * dx + dy * dy <= r2) continue
            val m = median(x, y) ?: continue
            if (de(m, ref) <= limit) {
                out[y * w + x] = true
                count++
            }
        }
        lastTableInfo = "table Lab %s spread85 %.1f limit %.1f px %d".format(ref.joinToString(","), dists[(dists.size * 0.85).toInt()], limit, count)
        return out
    }

    /**
     * How much lighter than the border each pixel steadily is ([steady]: its median brightness over the glare-free
     * frames): against the border's usual brightness at the same depth in from the card's outline (rounded corner
     * included), along the same edge. Whitening and chips are the white core showing; this sees a patch whole, which a
     * top-hat narrower than the patch doesn't, and it never compares the border with the table or the art beside it.
     */
    private fun lighterThanBorder(
        steady: IntArray, w: Int, h: Int, s: Double, cornerMm: Double, c0: Double, r: Double,
        band: (Int, Int) -> Boolean,
    ): ByteArray {
        val edge = cornerMm * s
        fun depth(x: Int, y: Int) = if (x < c0 && y < c0) r - kotlin.math.hypot(c0 - x, c0 - y) else min(x, y) - edge
        val bins = (BAND_TO_MM * s / DEPTH_BIN_PX).toInt() + 2
        fun bin(x: Int, y: Int) = (depth(x, y) / DEPTH_BIN_PX).toInt().coerceIn(0, bins - 1)
        // one profile per edge: the side (vertical) edge where x < y, the top edge otherwise
        val samples = Array(2) { Array(bins) { ArrayList<Int>() } }
        for (y in 0 until h step 2) for (x in 0 until w step 2) {
            if (band(x, y)) samples[if (x < y) 0 else 1][bin(x, y)] += steady[y * w + x]
        }
        val profile = Array(2) { e ->
            IntArray(bins) { b -> samples[e][b].let { l -> if (l.size < 20) -1 else l.sorted()[l.size / 2] } }
        }
        // a depth with too few samples takes the nearest one that has them
        for (e in 0..1) {
            for (b in 1 until bins) if (profile[e][b] < 0) profile[e][b] = profile[e][b - 1]
            for (b in bins - 2 downTo 0) if (profile[e][b] < 0) profile[e][b] = profile[e][b + 1]
        }
        val out = ByteArray(w * h)
        for (y in 0 until h) for (x in 0 until w) {
            if (!band(x, y)) continue
            val ref = profile[if (x < y) 0 else 1][bin(x, y)]
            if (ref < 0) continue
            out[y * w + x] = (steady[y * w + x] - ref).coerceIn(0, 255).toByte()
        }
        return out
    }

    private fun FlawMark.overlaps(o: FlawMark) =
        xMm < o.xMm + o.widthMm && o.xMm < xMm + widthMm && yMm < o.yMm + o.heightMm && o.yMm < yMm + heightMm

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

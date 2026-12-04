package app.slabless.ui.trade

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import app.slabless.data.trade.TradeLook
import app.slabless.data.trade.TradeSize
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/** One card on the picture: [picture] is a card picture address (TCGdex URL or own picture), loaded by the caller. */
data class TradeCardFace(
    val name: String,
    /** "EMC 089/197". */
    val number: String,
    /** "Reverse holo · Near mint", "Any version". */
    val detail: String,
    val quantity: Int = 1,
    /** Shown when the look has prices on; null = no Cardmarket price. */
    val price: String? = null,
    val picture: String? = null,
)

/** Everything on the shared picture. [date] is today's, also the prices' date ("2 Dec 2026"). */
data class TradePictureContent(
    val look: TradeLook,
    val date: String,
    val have: List<TradeCardFace>,
    val want: List<TradeCardFace>,
)

/** Inter and JetBrains Mono, as bundled (the mockup's 700–800 weights are drawn with the semibold). */
class TradeFonts(val regular: Typeface, val medium: Typeface, val semibold: Typeface, val mono: Typeface)

/**
 * Draws the trade sheet as one or more pictures to post (mockup approved Dec 2026, "sticker look"): a bright gradient,
 * a HAVE and a WANT sticker, cards as white tiles tilted a little, "Made with Slabless" at the bottom. More cards than
 * fit go on further pictures ("1 of 2"); few cards are drawn as big as fits ([plan]). Drawn with Android's Canvas, like the pre-grade summary image.
 */
object TradePicture {

    const val INK = 0xFF16181B.toInt()
    private const val DETAIL_INK = 0xFF4A505A.toInt()
    private const val WHITE = 0xFFFFFFFF.toInt()
    private val TILTS = floatArrayOf(-2.5f, 1.5f, -1f, 2f, -1.5f)

    /** Gap between HAVE and WANT when they sit side by side. */
    private const val SIDE_GAP = 56f

    /** Width of TCGdex's small card pictures; faces drawn wider than this get the large ones ([Plan.wantsLargePictures]). */
    private const val SMALL_PICTURE_W = 245f

    /** Sizes from the mockup, per picture size. [maxTile]: the widest a card may be drawn, as a share of the content width. */
    internal data class Metrics(
        val w: Int, val h: Int, val pad: Float, val cols: Int, val gap: Float, val head: Float, val note: Float,
        val label: Float, val name: Float, val small: Float, val rowsGap: Float, val sectionGap: Float, val topGap: Float,
        val maxTile: Float,
    ) {
        val contentW: Float get() = w - 2 * pad
        /** Today's tile: [cols] per row across the picture, the smallest a card is ever drawn. */
        val tileW: Float get() = (contentW - (cols - 1) * gap) / cols
        val labelH: Float get() = label * 1.2f + 14f
        val sectionHeadH: Float get() = labelH + 26f
        val footerH: Float get() = 40f

        /** Room for the sections: between the header (of height [headerH]) and the footer. */
        fun room(headerH: Float): Float = h - 2 * pad - headerH - footerH - 16f

        val standard: Grid get() = Grid(cols, tileW, 1f, side = false, fitted = false)

        companion object {
            fun of(size: TradeSize) = when (size) {
                TradeSize.STORY -> Metrics(1080, 1920, 72f, 4, 28f, 100f, 34f, 46f, 24f, 19f, 30f, 48f, 48f, maxTile = 0.60f)
                TradeSize.POST -> Metrics(1080, 1350, 56f, 5, 22f, 84f, 30f, 40f, 21f, 17f, 26f, 38f, 36f, maxTile = 0.42f)
            }
        }
    }

    /**
     * How cards are laid out: [cols] per row, [tileW] wide, text and spacing ×[k]. [side]: HAVE and WANT side by side,
     * each in its half. [fitted]: sized to fit everything on one picture, so rows and the whole block are centred;
     * otherwise today's grid from the top-left, over as many pictures as it takes.
     */
    internal data class Grid(val cols: Int, val tileW: Float, val k: Float, val side: Boolean, val fitted: Boolean) {
        fun tileH(m: Metrics, pictures: Boolean, prices: Boolean): Float {
            val pic = if (pictures) (tileW - 20f * k) * 88f / 63f + 6f * k else 0f
            val inline = if (prices && !pictures) (m.small * 1.35f + 10f) * k else 0f
            return 10f * k + pic + (m.name * 1.2f + 3f + m.small * 1.2f * 2 + 3f + 12f) * k + inline
        }

        /** Width of the card picture inside the tile. */
        val faceW: Float get() = tileW - 28f * k

        /** Width the first [n] cards of a section take: up to [cols] tiles and the gaps between them. */
        fun usedW(m: Metrics, n: Int): Float = min(cols, n).let { it * tileW + (it - 1) * m.gap }

        /** Height of a section of [n] cards, with the gap above it ([first]: the top gap, else the gap between sections). */
        fun sectionH(m: Metrics, n: Int, tileH: Float, first: Boolean): Float {
            val rows = (n + cols - 1) / cols
            return (if (first) m.topGap else m.sectionGap) + m.sectionHeadH + rows * tileH + (rows - 1) * m.rowsGap
        }

        /** Height of sections of [counts] cards: stacked, or the taller one when side by side. */
        fun blockH(m: Metrics, counts: List<Int>, tileH: Float): Float =
            if (side) counts.maxOfOrNull { sectionH(m, it, tileH, first = true) } ?: 0f
            else counts.withIndex().sumOf { (i, n) -> sectionH(m, n, tileH, first = i == 0).toDouble() }.toFloat()
    }

    /** A section on one picture: [cards] in rows of the column count; [continued] when it started on an earlier one. */
    data class PageSection(val want: Boolean, val cards: List<TradeCardFace>, val continued: Boolean)

    /** How the sheet is drawn: the [grid] and which cards go on which picture. */
    data class Plan internal constructor(internal val grid: Grid, val pages: List<List<PageSection>>) {
        /** Cards are drawn wider than TCGdex's small pictures: load the large ones so they stay sharp. */
        val wantsLargePictures: Boolean get() = grid.faceW > SMALL_PICTURE_W * 1.1f
    }

    /**
     * Few cards are drawn as big as fits (mockup approved Dec 2026, owner's feedback: one card was a small tile in the
     * corner): for every per-row count up to today's, the widest card that still fits everything on one picture, no
     * wider than [Metrics.maxTile] (so 2 cards are never bigger than 1); with both HAVE and WANT, also with the two
     * side by side; the widest of all wins. Never smaller than today's tile: then today's grid over several pictures.
     */
    internal fun plan(content: TradePictureContent, m: Metrics, headerH: Float): Plan {
        val sections = listOf(false to content.have, true to content.want).filter { it.second.isNotEmpty() }
        val fitted = fit(content.look, m, m.room(headerH), sections.map { it.second.size })
        return if (fitted != null) {
            Plan(fitted, listOf(sections.map { (want, cards) -> PageSection(want, cards, continued = false) }))
        } else {
            Plan(m.standard, paginate(content, m, headerH))
        }
    }

    private fun fit(look: TradeLook, m: Metrics, room: Float, counts: List<Int>): Grid? {
        if (counts.isEmpty()) return null
        val stacked = widest(look, m, m.contentW, room, counts, side = false)
        val side = if (counts.size == 2) widest(look, m, (m.contentW - SIDE_GAP) / 2, room, counts, side = true) else null
        val best = if (side != null && (stacked == null || side.tileW > stacked.tileW + 0.5f)) side else stacked
        return best?.takeIf { it.tileW >= m.tileW - 0.5f }
    }

    /** The widest grid whose cards fit [room] within [areaW] per section, over every per-row count up to today's. */
    private fun widest(look: TradeLook, m: Metrics, areaW: Float, room: Float, counts: List<Int>, side: Boolean): Grid? {
        fun grid(cols: Int, w: Float) = Grid(cols, w, scale(look, m, w), side, fitted = true)
        fun fits(g: Grid) = g.blockH(m, counts, g.tileH(m, look.pictures, look.prices)) <= room
        var best: Grid? = null
        for (cols in 1..m.cols) {
            var hi = min(m.contentW * m.maxTile, (areaW - (cols - 1) * m.gap) / cols)
            if (hi <= 0f) break
            var lo = 0f
            if (fits(grid(cols, hi))) {
                lo = hi
            } else {
                repeat(24) {
                    val mid = (lo + hi) / 2
                    if (fits(grid(cols, mid))) lo = mid else hi = mid
                }
            }
            if (lo > 0f && (best == null || lo > best.tileW + 0.5f)) best = grid(cols, lo)
        }
        return best
    }

    /** Text and spacing grow with the card (up to 1.9×); without pictures tiles are text only and only get wider. */
    private fun scale(look: TradeLook, m: Metrics, tileW: Float): Float =
        if (!look.pictures) 1f else (tileW / m.tileW * 0.62f).coerceIn(1f, 1.9f)

    /**
     * Splits the cards over pictures in today's grid: rows are added while they fit under the header (of height
     * [headerH]) and above the footer; a section that doesn't fit a row more goes on to the next picture. Pure, so
     * it's tested directly.
     */
    internal fun paginate(content: TradePictureContent, m: Metrics, headerH: Float): List<List<PageSection>> {
        val tileH = m.standard.tileH(m, content.look.pictures, content.look.prices)
        val room = m.room(headerH)
        val pages = mutableListOf<MutableList<PageSection>>()
        var page = mutableListOf<PageSection>()
        var used = 0f
        for ((want, cards) in listOf(false to content.have, true to content.want)) {
            if (cards.isEmpty()) continue
            val rows = cards.chunked(m.cols)
            var i = 0
            var continued = false
            while (i < rows.size) {
                val headCost = (if (page.isEmpty()) m.topGap else m.sectionGap) + m.sectionHeadH
                if (page.isNotEmpty() && used + headCost + tileH > room) {
                    pages += page; page = mutableListOf(); used = 0f
                    continue
                }
                used += headCost + tileH
                val taken = mutableListOf(rows[i])
                i++
                while (i < rows.size && used + m.rowsGap + tileH <= room) {
                    used += m.rowsGap + tileH
                    taken += rows[i]
                    i++
                }
                page += PageSection(want, taken.flatten(), continued)
                continued = true
                if (i < rows.size) { pages += page; page = mutableListOf(); used = 0f }
            }
        }
        if (page.isNotEmpty() || pages.isEmpty()) pages += page
        return pages
    }

    /** The pictures, in order. [picture] gives a loaded card picture for an address (null: drawn as a blank card). */
    fun render(content: TradePictureContent, fonts: TradeFonts, picture: (String) -> Bitmap?): List<Bitmap> {
        val m = Metrics.of(content.look.size)
        val header = Header(content, m, fonts)
        val plan = plan(content, m, header.height)
        return plan.pages.mapIndexed { index, sections ->
            val bmp = Bitmap.createBitmap(m.w, m.h, Bitmap.Config.ARGB_8888)
            Drawer(Canvas(bmp), content, m, fonts, picture, plan.grid).draw(header, sections, index, plan.pages.size)
            bmp
        }
    }

    /** How the sheet will be drawn (pictures, card size), without drawing it. */
    fun plan(content: TradePictureContent, fonts: TradeFonts): Plan {
        val m = Metrics.of(content.look.size)
        return plan(content, m, Header(content, m, fonts).height)
    }

    /** Number of pictures the sheet makes. */
    fun pageCount(content: TradePictureContent, fonts: TradeFonts): Int = plan(content, fonts).pages.size

    private fun paint(size: Float, color: Int, face: Typeface, spacingPx: Float = 0f) = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = size
        this.color = color
        typeface = face
        letterSpacing = spacingPx / size
    }

    private fun layout(text: String, paint: TextPaint, width: Float, maxLines: Int): StaticLayout =
        StaticLayout.Builder.obtain(text, 0, text.length, paint, width.roundToInt().coerceAtLeast(1))
            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .setMaxLines(maxLines)
            .setEllipsize(TextUtils.TruncateAt.END)
            .setIncludePad(false)
            .build()

    /** The top: pill and date, title, note; measured once so pagination knows its height. */
    private class Header(content: TradePictureContent, m: Metrics, fonts: TradeFonts) {
        val pillPaint = paint(m.small, INK, fonts.semibold, 2f)
        val datePaint = paint(m.small, WHITE, fonts.medium)
        val pillH = m.small * 1.3f + 20f
        val title = layout(content.look.title.ifBlank { TradeLook.DEFAULT_TITLE }, paint(m.head, WHITE, fonts.semibold, -2f), m.w - 2 * m.pad, 2)
        val note = content.look.note.trim().takeIf { it.isNotEmpty() }?.let { layout(it, paint(m.note, WHITE, fonts.medium), m.w - 2 * m.pad, 2) }
        val height = pillH + 22f + title.height + (note?.let { 14f + it.height } ?: 0f)
    }

    private class Drawer(
        val c: Canvas,
        val content: TradePictureContent,
        val m: Metrics,
        val fonts: TradeFonts,
        val picture: (String) -> Bitmap?,
        val g: Grid,
    ) {
        val look = content.look
        val k = g.k
        val fill = Paint(Paint.ANTI_ALIAS_FLAG)
        val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

        fun draw(header: Header, sections: List<PageSection>, index: Int, count: Int) {
            background()
            val left = m.pad
            val right = m.w - m.pad
            var y = m.pad
            // "TRADE LIST" pill and the date (and which picture this is)
            val pillText = "TRADE LIST"
            val pillW = header.pillPaint.measureText(pillText) + 40f
            fill.color = WHITE
            c.drawRoundRect(RectF(left, y, left + pillW, y + header.pillH), header.pillH / 2, header.pillH / 2, fill)
            textCentered(pillText, header.pillPaint, left + pillW / 2, y + header.pillH / 2)
            val date = if (count > 1) "${content.date} · ${index + 1} of $count" else content.date
            val dw = header.datePaint.measureText(date)
            textCentered(date, header.datePaint, right - dw / 2, y + header.pillH / 2)
            y += header.pillH + 22f
            drawLayout(header.title, left, y)
            y += header.title.height
            header.note?.let { y += 14f; drawLayout(it, left, y); y += it.height }

            val tileH = g.tileH(m, look.pictures, look.prices)
            if (g.fitted) {
                // centred between the header and the footer, a little above the middle (reads better)
                val block = g.blockH(m, sections.map { it.cards.size }, tileH)
                y += max(0f, (m.room(header.height) - block) / 2f) * 0.85f
            }
            val top = y
            val halfW = (m.contentW - SIDE_GAP) / 2
            val stackedW = sections.maxOfOrNull { g.usedW(m, it.cards.size) } ?: 0f
            sections.forEachIndexed { i, s ->
                // where this section's tiles start, and how wide its widest row is
                val (x0, w) = when {
                    g.side -> { y = top; g.usedW(m, s.cards.size).let { left + i * (halfW + SIDE_GAP) + (halfW - it) / 2 to it } }
                    g.fitted -> left + (m.contentW - stackedW) / 2 to stackedW
                    else -> left to m.contentW
                }
                y += if (i == 0 || g.side) m.topGap else m.sectionGap
                sectionHead(s, x0, y)
                y += m.sectionHeadH
                s.cards.chunked(g.cols).forEachIndexed { r, row ->
                    if (r > 0) y += m.rowsGap
                    // a row that isn't full is centred under the others
                    val offset = if (g.fitted) (w - g.usedW(m, row.size)) / 2 else 0f
                    row.forEachIndexed { col, card ->
                        val x = x0 + offset + col * (g.tileW + m.gap)
                        tile(card, x, y, tileH, s.want, TILTS[(r * g.cols + col) % TILTS.size])
                    }
                    y += tileH
                }
            }
            footer()
        }

        fun background() {
            val stops = look.style.stops.map { it.toInt() }.toIntArray()
            // CSS 160deg: pointing down and a little right; the line spans the box as CSS's does
            val a = Math.toRadians(160.0)
            val dx = sin(a).toFloat()
            val dy = (-cos(a)).toFloat()
            val len = abs(m.w * dx) + abs(m.h * dy)
            val cx = m.w / 2f
            val cy = m.h / 2f
            fill.shader = LinearGradient(cx - dx * len / 2, cy - dy * len / 2, cx + dx * len / 2, cy + dy * len / 2, stops, floatArrayOf(0f, 0.52f, 1f), Shader.TileMode.CLAMP)
            c.drawRect(0f, 0f, m.w.toFloat(), m.h.toFloat(), fill)
            fill.shader = null
            // dark tints only: light ones would take white text under 4.5:1
            fill.color = 0x1F000000
            c.drawCircle(m.w - 130f, 150f, 310f, fill)
            fill.color = 0x1A000000
            c.drawCircle(50f, m.h - 310f, 190f, fill)
            fill.color = 0x33000000
            val ox = m.w - 40f - 300f
            var yy = 40f + 11f
            while (yy < 40f + 220f) {
                var xx = ox + 11f
                while (xx < ox + 300f) { c.drawCircle(xx, yy, 2.75f, fill); xx += 22f }
                yy += 22f
            }
        }

        fun sectionHead(s: PageSection, x: Float, y: Float) {
            val sticker = (if (s.want) look.style.want else look.style.have).toInt()
            val label = if (s.want) "WANT" else "HAVE"
            val p = paint(m.label, INK, fonts.semibold, 1f)
            val w = p.measureText(label) + 44f
            val h = m.labelH
            c.save()
            c.rotate(-3f, x + w / 2, y + h / 2)
            fill.color = 0x38000000
            c.drawRoundRect(RectF(x, y + 6f, x + w, y + h + 6f), 12f, 12f, fill)
            fill.color = sticker
            c.drawRoundRect(RectF(x, y, x + w, y + h), 12f, 12f, fill)
            textCentered(label, p, x + w / 2, y + h / 2)
            c.restore()
            val all = if (s.want) content.want else content.have
            val n = all.sumOf { it.quantity }
            val count = if (s.continued) "continued" else "$n ${if (n == 1) "card" else "cards"}"
            val cp = paint(m.note, WHITE, fonts.semibold)
            val cw = cp.measureText(count)
            textCentered(count, cp, x + w + 18f + cw / 2, y + h / 2)
        }

        fun tile(card: TradeCardFace, x: Float, y: Float, h: Float, want: Boolean, tilt: Float) {
            val w = g.tileW
            val p = 10f * k
            c.save()
            c.rotate(tilt, x + w / 2, y + h / 2)
            val box = RectF(x, y, x + w, y + h)
            fill.color = WHITE
            fill.setShadowLayer(30f * k, 0f, 14f * k, 0x4D000000)
            c.drawRoundRect(box, 16f * k, 16f * k, fill)
            fill.clearShadowLayer()
            var ty = y + p
            val inner = w - 2 * p
            if (look.pictures) {
                val fh = inner * 88f / 63f
                val frame = RectF(x + p, ty, x + p + inner, ty + fh)
                fill.shader = LinearGradient(
                    frame.left, frame.top, frame.right, frame.bottom,
                    intArrayOf(0xFFE9ECF1.toInt(), 0xFF8B919B.toInt(), 0xFFDADFE6.toInt()), floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP,
                )
                c.drawRoundRect(frame, 8f * k, 8f * k, fill)
                fill.shader = null
                val face = RectF(frame.left + 4f * k, frame.top + 4f * k, frame.right - 4f * k, frame.bottom - 4f * k)
                val bmp = card.picture?.let(picture)
                if (bmp != null) cardPicture(bmp, face) else blankFace(face)
                if (look.prices && card.price != null) {
                    pricePill(card.price, face.right - 8f * k, face.bottom - 8f * k, alignRight = true)
                }
                ty += fh + 6f * k
            }
            val name = m.name * k
            val small = m.small * k
            drawLayout(layout(card.name, paint(name, INK, fonts.semibold), inner, 1), x + p, ty)
            ty += name * 1.2f + 3f * k
            val smallLine = small * 1.2f
            drawLayout(layout(card.number, paint(small, DETAIL_INK, fonts.mono), inner, 1), x + p, ty)
            ty += smallLine
            drawLayout(layout(card.detail, paint(small, DETAIL_INK, fonts.regular), inner, 1), x + p, ty)
            ty += smallLine + 3f * k
            if (look.prices && !look.pictures && card.price != null) {
                pricePill(card.price, x + p, ty + 4f * k, alignRight = false)
            }
            if (card.quantity > 1) {
                val cx = x + w - 15f * k
                val cy = y + 15f * k
                c.save()
                c.rotate(8f, cx, cy)
                fill.color = 0x40000000
                c.drawCircle(cx, cy + 4f * k, 27f * k, fill)
                fill.color = (if (want) look.style.want else look.style.have).toInt()
                c.drawCircle(cx, cy, 27f * k, fill)
                textCentered("×${card.quantity}", paint(name, INK, fonts.mono).apply { isFakeBoldText = true }, cx, cy)
                c.restore()
            }
            c.restore()
        }

        /** Centre-crops the picture into the face's rounded rectangle. */
        fun cardPicture(bmp: Bitmap, face: RectF) {
            val scale = max(face.width() / bmp.width, face.height() / bmp.height)
            val sw = face.width() / scale
            val sh = face.height() / scale
            val sx = (bmp.width - sw) / 2
            val sy = (bmp.height - sh) / 2
            c.save()
            val clip = Path().apply { addRoundRect(face, 5f * k, 5f * k, Path.Direction.CW) }
            c.clipPath(clip)
            c.drawBitmap(bmp, android.graphics.Rect(sx.roundToInt(), sy.roundToInt(), (sx + sw).roundToInt(), (sy + sh).roundToInt()), face, bitmapPaint)
            c.restore()
        }

        /** No picture (none on TCGdex, or offline): a plain grey card with an outline inside. */
        fun blankFace(face: RectF) {
            fill.color = 0xFFC9CED6.toInt()
            c.drawRoundRect(face, 5f * k, 5f * k, fill)
            fill.color = 0xFFE3E6EB.toInt()
            val inset = min(face.width(), face.height()) * 0.12f
            c.drawRoundRect(RectF(face.left + inset, face.top + inset, face.right - inset, face.top + face.height() * 0.55f), 4f, 4f, fill)
        }

        fun pricePill(text: String, x: Float, y: Float, alignRight: Boolean) {
            val p = paint(m.small * k, WHITE, fonts.mono).apply { isFakeBoldText = true }
            val w = p.measureText(text) + 18f * k
            val h = (m.small * 1.35f + 6f) * k
            val left = if (alignRight) x - w else x
            val top = if (alignRight) y - h else y
            fill.color = INK
            c.drawRoundRect(RectF(left, top, left + w, top + h), 6f * k, 6f * k, fill)
            textCentered(text, p, left + w / 2, top + h / 2)
        }

        fun footer() {
            val bottom = m.h - m.pad
            val mid = bottom - m.footerH / 2
            val brandP = paint(m.small, WHITE, fonts.semibold)
            val brand = "Made with Slabless"
            val bw = brandP.measureText(brand)
            val logo = 34f
            val brandLeft = m.w - m.pad - bw
            textCentered(brand, brandP, brandLeft + bw / 2, mid)
            logo(brandLeft - 10f - logo, mid - logo / 2, logo)
            val note = if (look.prices) "Prices: Cardmarket trend on ${content.date}, a guide only" else "Condition as judged by the owner"
            val np = paint(m.small, WHITE, fonts.medium)
            val l = layout(note, np, brandLeft - 10f - logo - 24f - m.pad, 2)
            drawLayout(l, m.pad, mid - l.height / 2f)
        }

        /** The "Open slab" logo in its home-screen colours (case outline, orange label strip, blue card stepping out). */
        fun logo(x: Float, y: Float, size: Float) {
            val s = size / 64f
            c.save()
            c.translate(x, y)
            c.scale(s, s)
            fill.color = 0xFFF28A2E.toInt()
            val strip = Path().apply {
                addRoundRect(RectF(10f, 4f, 46f, 16f), floatArrayOf(6f, 6f, 6f, 6f, 0f, 0f, 0f, 0f), Path.Direction.CW)
            }
            c.drawPath(strip, fill)
            val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 3.5f; color = WHITE }
            c.drawRoundRect(RectF(10f, 4f, 46f, 60f), 6f, 6f, stroke)
            c.rotate(14f, 37f, 40f)
            fill.color = 0xFF2B8FD6.toInt()
            val card = RectF(24f, 22f, 50f, 58f)
            c.drawRoundRect(card, 4f, 4f, fill)
            c.drawRoundRect(card, 4f, 4f, stroke)
            c.restore()
        }

        fun drawLayout(l: StaticLayout, x: Float, y: Float) {
            c.save()
            c.translate(x, y)
            l.draw(c)
            c.restore()
        }

        fun textCentered(text: String, p: TextPaint, cx: Float, cy: Float) {
            val fm = p.fontMetrics
            val w = p.measureText(text)
            c.drawText(text, cx - w / 2, cy - (fm.ascent + fm.descent) / 2, p)
        }
    }
}

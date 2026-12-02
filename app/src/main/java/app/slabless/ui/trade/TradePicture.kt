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
 * fit go on further pictures ("1 of 2"). Drawn with Android's Canvas, like the pre-grade summary image.
 */
object TradePicture {

    const val INK = 0xFF16181B.toInt()
    private const val DETAIL_INK = 0xFF4A505A.toInt()
    private const val WHITE = 0xFFFFFFFF.toInt()
    private val TILTS = floatArrayOf(-2.5f, 1.5f, -1f, 2f, -1.5f)

    /** Sizes from the mockup, per picture size. */
    internal data class Metrics(
        val w: Int, val h: Int, val pad: Float, val cols: Int, val gap: Float, val head: Float, val note: Float,
        val label: Float, val name: Float, val small: Float, val rowsGap: Float, val sectionGap: Float, val topGap: Float,
    ) {
        val tileW: Float get() = (w - 2 * pad - (cols - 1) * gap) / cols
        val labelH: Float get() = label * 1.2f + 14f
        val sectionHeadH: Float get() = labelH + 26f
        val footerH: Float get() = 40f

        fun tileH(pictures: Boolean, prices: Boolean): Float {
            val pic = if (pictures) (tileW - 20f) * 88f / 63f + 6f else 0f
            val inline = if (prices && !pictures) small * 1.35f + 10f else 0f
            return 10f + pic + name * 1.2f + 3f + small * 1.2f * 2 + 3f + inline + 12f
        }

        companion object {
            fun of(size: TradeSize) = when (size) {
                TradeSize.STORY -> Metrics(1080, 1920, 72f, 4, 28f, 100f, 34f, 46f, 24f, 19f, 30f, 48f, 48f)
                TradeSize.POST -> Metrics(1080, 1350, 56f, 5, 22f, 84f, 30f, 40f, 21f, 17f, 26f, 38f, 36f)
            }
        }
    }

    /** A section on one picture: [cards] in rows of the column count; [continued] when it started on an earlier one. */
    data class PageSection(val want: Boolean, val cards: List<TradeCardFace>, val continued: Boolean)

    /**
     * Splits the cards over pictures: rows are added while they fit under the header (of height [headerH]) and above
     * the footer; a section that doesn't fit a row more goes on to the next picture. Pure, so it's tested directly.
     */
    internal fun paginate(content: TradePictureContent, m: Metrics, headerH: Float): List<List<PageSection>> {
        val tileH = m.tileH(content.look.pictures, content.look.prices)
        val room = m.h - 2 * m.pad - headerH - m.footerH - 16f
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
        val pages = paginate(content, m, header.height)
        return pages.mapIndexed { index, sections ->
            val bmp = Bitmap.createBitmap(m.w, m.h, Bitmap.Config.ARGB_8888)
            Drawer(Canvas(bmp), content, m, fonts, picture).draw(header, sections, index, pages.size)
            bmp
        }
    }

    /** Number of pictures the sheet makes. */
    fun pageCount(content: TradePictureContent, fonts: TradeFonts): Int {
        val m = Metrics.of(content.look.size)
        return paginate(content, m, Header(content, m, fonts).height).size
    }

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
    ) {
        val look = content.look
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

            val tileH = m.tileH(look.pictures, look.prices)
            sections.forEachIndexed { i, s ->
                y += if (i == 0) m.topGap else m.sectionGap
                sectionHead(s, left, y)
                y += m.sectionHeadH
                s.cards.chunked(m.cols).forEachIndexed { r, row ->
                    if (r > 0) y += m.rowsGap
                    row.forEachIndexed { col, card ->
                        val x = left + col * (m.tileW + m.gap)
                        tile(card, x, y, tileH, s.want, TILTS[(r * m.cols + col) % TILTS.size])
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
            val w = m.tileW
            c.save()
            c.rotate(tilt, x + w / 2, y + h / 2)
            val box = RectF(x, y, x + w, y + h)
            fill.color = WHITE
            fill.setShadowLayer(30f, 0f, 14f, 0x4D000000)
            c.drawRoundRect(box, 16f, 16f, fill)
            fill.clearShadowLayer()
            var ty = y + 10f
            val inner = w - 20f
            if (look.pictures) {
                val fh = inner * 88f / 63f
                val frame = RectF(x + 10f, ty, x + 10f + inner, ty + fh)
                fill.shader = LinearGradient(
                    frame.left, frame.top, frame.right, frame.bottom,
                    intArrayOf(0xFFE9ECF1.toInt(), 0xFF8B919B.toInt(), 0xFFDADFE6.toInt()), floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP,
                )
                c.drawRoundRect(frame, 8f, 8f, fill)
                fill.shader = null
                val face = RectF(frame.left + 4f, frame.top + 4f, frame.right - 4f, frame.bottom - 4f)
                val bmp = card.picture?.let(picture)
                if (bmp != null) cardPicture(bmp, face) else blankFace(face)
                if (look.prices && card.price != null) {
                    pricePill(card.price, face.right - 8f, face.bottom - 8f, alignRight = true)
                }
                ty += fh + 6f
            }
            val nameP = paint(m.name, INK, fonts.semibold)
            drawLayout(layout(card.name, nameP, inner, 1), x + 10f, ty)
            ty += m.name * 1.2f + 3f
            val smallLine = m.small * 1.2f
            drawLayout(layout(card.number, paint(m.small, DETAIL_INK, fonts.mono), inner, 1), x + 10f, ty)
            ty += smallLine
            drawLayout(layout(card.detail, paint(m.small, DETAIL_INK, fonts.regular), inner, 1), x + 10f, ty)
            ty += smallLine + 3f
            if (look.prices && !look.pictures && card.price != null) {
                pricePill(card.price, x + 10f, ty + 4f, alignRight = false)
            }
            if (card.quantity > 1) {
                val cx = x + w - 15f
                val cy = y + 15f
                c.save()
                c.rotate(8f, cx, cy)
                fill.color = 0x40000000
                c.drawCircle(cx, cy + 4f, 27f, fill)
                fill.color = (if (want) look.style.want else look.style.have).toInt()
                c.drawCircle(cx, cy, 27f, fill)
                textCentered("×${card.quantity}", paint(m.name, INK, fonts.mono).apply { isFakeBoldText = true }, cx, cy)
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
            val clip = Path().apply { addRoundRect(face, 5f, 5f, Path.Direction.CW) }
            c.clipPath(clip)
            c.drawBitmap(bmp, android.graphics.Rect(sx.roundToInt(), sy.roundToInt(), (sx + sw).roundToInt(), (sy + sh).roundToInt()), face, bitmapPaint)
            c.restore()
        }

        /** No picture (none on TCGdex, or offline): a plain grey card with an outline inside. */
        fun blankFace(face: RectF) {
            fill.color = 0xFFC9CED6.toInt()
            c.drawRoundRect(face, 5f, 5f, fill)
            fill.color = 0xFFE3E6EB.toInt()
            val inset = min(face.width(), face.height()) * 0.12f
            c.drawRoundRect(RectF(face.left + inset, face.top + inset, face.right - inset, face.top + face.height() * 0.55f), 4f, 4f, fill)
        }

        fun pricePill(text: String, x: Float, y: Float, alignRight: Boolean) {
            val p = paint(m.small, WHITE, fonts.mono).apply { isFakeBoldText = true }
            val w = p.measureText(text) + 18f
            val h = m.small * 1.35f + 6f
            val left = if (alignRight) x - w else x
            val top = if (alignRight) y - h else y
            fill.color = INK
            c.drawRoundRect(RectF(left, top, left + w, top + h), 6f, 6f, fill)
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

package app.slabless.ui.grades.share

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.compose.ui.graphics.asAndroidBitmap
import app.slabless.grading.CardCorner
import app.slabless.grading.CardEdge
import app.slabless.grading.CardFace
import app.slabless.grading.CardGeometry
import app.slabless.grading.Centering
import app.slabless.grading.OutlineCheck
import app.slabless.grading.EdgeLine
import app.slabless.grading.EdgeLines
import app.slabless.grading.GradeCategory
import app.slabless.grading.GradeEstimate
import app.slabless.grading.GradeEstimator
import app.slabless.grading.ReportContent
import app.slabless.grading.ReportCrops
import app.slabless.grading.UnitRect
import app.slabless.grading.FlawSeverity
import app.slabless.grading.FlawType
import app.slabless.grading.SurfaceVerdict
import app.slabless.grading.UserFlaw
import app.slabless.grading.UserFlawPicture
import app.slabless.grading.UserFlaws
import app.slabless.ui.grades.PreGradeResultUi
import app.slabless.data.grading.closeUpCorners
import app.slabless.ui.grades.ratioText
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlin.math.roundToInt

/**
 * One side as it goes into a shared report: its saved picture (with [margin] units of table) and
 * centering; [edgesUnclear] when that centering isn't counted (the card's edges were unclear).
 */
class ReportSide(
    val face: CardFace,
    val picture: Bitmap?,
    val margin: Int,
    /** The borders as measured (the lines drawn). */
    val centering: Centering?,
    val edgesUnclear: OutlineCheck? = null,
    /** What the ratio and grade come from: against the e-Card template when [eCard]. */
    val graded: Centering? = centering,
    val eCard: Boolean = false,
)

/**
 * What the share image and PDF are made from: a snapshot of the result page. Shared files are
 * always drawn in fixed light colours (they're read outside the app, often printed), with every
 * text colour at 4.5:1 or better on its background.
 */
class PreGradeReport(
    val title: String,
    val date: String,
    val estimate: GradeEstimate?,
    val sides: List<ReportSide>,
    val userFlaws: List<UserFlaw>,
    /** Corners checked up close; null for a quick check. */
    val measured: Set<Pair<CardFace, CardCorner>>?,
    /** The surface check ran; possible marks it found that weren't checked on the card. */
    val surfaceChecked: Boolean = false,
    val surfaceToCheck: Int = 0,
    /** How much of each side the surface check covered, percent. */
    val surfaceCoverage: Map<CardFace, Int> = emptyMap(),
) {
    /** A detailed check (close-ups) rather than a quick one. */
    val detailed: Boolean get() = measured != null

    fun side(face: CardFace) = sides.firstOrNull { it.face == face }

    /** Sides whose centering isn't counted (their edges were unclear against the surface). */
    val doubtful: List<CardFace> get() = sides.filter { it.edgesUnclear != null }.map { it.face }

    companion object {
        fun of(ui: PreGradeResultUi): PreGradeReport {
            val p = ui.row.preGrade
            fun side(face: CardFace, s: app.slabless.ui.grades.SideUi?) =
                s?.let { ReportSide(
                    face, it.bitmap?.asAndroidBitmap(), it.image?.margin ?: 0, it.centering, it.edgesUnclear,
                    it.graded, it.layout == app.slabless.ui.grades.LayoutNote.ECARD,
                ) }
            return PreGradeReport(
                title = ui.row.card?.name ?: "Pre-grade",
                date = Instant.ofEpochMilli(p.createdAt).atZone(ZoneId.systemDefault()).toLocalDate()
                    .format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)),
                estimate = ui.estimate,
                sides = listOfNotNull(side(CardFace.FRONT, ui.front), side(CardFace.BACK, ui.back)),
                // marks confirmed from the surface check are listed with the flaws added by hand
                userFlaws = ui.userFlaws + ui.surface?.marks.orEmpty().mapNotNull { m ->
                    m.answer?.takeIf { it.verdict == SurfaceVerdict.FLAW }?.let { a ->
                        UserFlaw(m.face, a.type ?: FlawType.SCRATCH, a.severity ?: FlawSeverity.LIGHT, m.mark.xMm, m.mark.yMm, confirmed = true)
                    }
                },
                measured = p.closeUpCorners(),
                surfaceChecked = ui.surface != null,
                surfaceToCheck = ui.surface?.toCheck ?: 0,
                surfaceCoverage = ui.surface?.unchecked?.mapValues { ReportContent.checkedPercent(it.value) }.orEmpty(),
            )
        }
    }
}

/** Shared files are read by others: "added by you" becomes "added by hand", "you confirmed it" "confirmed by hand". */
internal fun forOthers(text: String) = text.replace("added by you", "added by hand").replace("you confirmed it", "confirmed by hand")

/** Fixed colours for shared files. Text colours all pass 4.5:1 on [PAPER] and [TILE]. */
internal object Ink {
    const val PAPER = 0xFFFFFFFF.toInt()
    const val TILE = 0xFFF2F3F5.toInt()
    const val LINE = 0xFFC9CCD2.toInt()
    const val TEXT = 0xFF1B1C1F.toInt()
    const val MUTED = 0xFF4F535B.toInt()
    const val WARNING = 0xFFB3261E.toInt()
    /** Measured border lines on the picture (not text). */
    const val BORDER_LINE = 0xFF1E88E5.toInt()
}

/** Small drawing helpers on a plain Android [Canvas] (a bitmap's or a PDF page's). */
internal class Painter(val canvas: Canvas) {
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

    private fun layout(text: String, width: Float, size: Float, color: Int, bold: Boolean, align: Layout.Alignment, maxLines: Int): StaticLayout {
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = size
            this.color = color
            typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
        }
        return StaticLayout.Builder.obtain(text, 0, text.length, paint, width.roundToInt().coerceAtLeast(1))
            .setAlignment(align)
            .setMaxLines(maxLines)
            .setEllipsize(android.text.TextUtils.TruncateAt.END)
            .setLineSpacing(0f, 1.1f)
            .build()
    }

    /** Draws wrapped text with its top at [y]; returns its height. */
    fun text(
        text: String, x: Float, y: Float, width: Float, size: Float, color: Int = Ink.TEXT,
        bold: Boolean = false, align: Layout.Alignment = Layout.Alignment.ALIGN_NORMAL, maxLines: Int = Int.MAX_VALUE,
    ): Float {
        val l = layout(text, width, size, color, bold, align, maxLines)
        canvas.save()
        canvas.translate(x, y)
        l.draw(canvas)
        canvas.restore()
        return l.height.toFloat()
    }

    fun measure(text: String, width: Float, size: Float, bold: Boolean = false): Float =
        layout(text, width, size, Ink.TEXT, bold, Layout.Alignment.ALIGN_NORMAL, Int.MAX_VALUE).height.toFloat()

    fun box(r: RectF, radius: Float, fillColor: Int?, stroke: Int? = null, strokeWidth: Float = 1f) {
        if (fillColor != null) {
            fill.style = Paint.Style.FILL; fill.color = fillColor; fill.pathEffect = null
            canvas.drawRoundRect(r, radius, radius, fill)
        }
        if (stroke != null) {
            fill.style = Paint.Style.STROKE; fill.color = stroke; fill.strokeWidth = strokeWidth; fill.pathEffect = null
            canvas.drawRoundRect(r, radius, radius, fill)
        }
    }

    /** [rect] (picture units) of a side's picture, drawn into [dst], turned by [rotation] (0, 90 or -90). */
    fun crop(side: ReportSide, rect: UnitRect, dst: RectF, rotation: Int = 0, radius: Float = 4f) {
        val picture = side.picture
        if (picture == null) {
            box(dst, radius, Ink.TILE, Ink.LINE)
            return
        }
        val src = srcRect(picture, side.margin, rect)
        // A cropped copy, so a PDF embeds only this piece rather than the whole picture each time.
        // Scaled down to at most twice the drawn size (sharp in print, keeps the PDF small).
        val turned = rotation != 0
        val maxW = ((if (turned) dst.height() else dst.width()) * 2).roundToInt().coerceAtLeast(1)
        val cut = Bitmap.createBitmap(picture, src.left, src.top, src.width(), src.height())
        val piece = if (cut.width > maxW) {
            Bitmap.createScaledBitmap(cut, maxW, (cut.height * maxW.toFloat() / cut.width).roundToInt().coerceAtLeast(1), true)
                .also { if (cut !== picture) cut.recycle() }
        } else {
            cut
        }
        canvas.save()
        canvas.clipPath(Path().apply { addRoundRect(dst, radius, radius, Path.Direction.CW) })
        when (rotation) {
            0 -> canvas.drawBitmap(piece, null, dst, bitmapPaint)
            90 -> {
                canvas.translate(dst.right, dst.top); canvas.rotate(90f)
                canvas.drawBitmap(piece, null, RectF(0f, 0f, dst.height(), dst.width()), bitmapPaint)
            }
            else -> {
                canvas.translate(dst.left, dst.bottom); canvas.rotate(-90f)
                canvas.drawBitmap(piece, null, RectF(0f, 0f, dst.height(), dst.width()), bitmapPaint)
            }
        }
        canvas.restore()
        if (piece !== picture) piece.recycle()
    }

    /** Outlines [spot] (picture units) on a crop of [crop] drawn into [dst]. */
    fun ring(crop: UnitRect, spot: UnitRect, dst: RectF, width: Float) {
        val k = dst.width() / crop.width.toFloat()
        val pad = 1.5f * CardGeometry.PX_PER_MM.toFloat() * k
        val r = RectF(
            dst.left + (spot.x - crop.x).toFloat() * k - pad, dst.top + (spot.y - crop.y).toFloat() * k - pad,
            dst.left + (spot.x - crop.x + spot.width).toFloat() * k + pad, dst.top + (spot.y - crop.y + spot.height).toFloat() * k + pad,
        )
        box(r, pad, null, Ink.WARNING, width)
    }

    /** The whole side with its measured lines (dashed white: card edge; solid blue: border end). */
    fun cardWithLines(side: ReportSide, x: Float, y: Float, width: Float, lineWidth: Float): Float {
        val unitsW = CardGeometry.WIDTH_PX + 2f * side.margin
        val unitsH = CardGeometry.HEIGHT_PX + 2f * side.margin
        val height = width * unitsH / unitsW
        val dst = RectF(x, y, x + width, y + height)
        val picture = side.picture
        if (picture == null) {
            box(dst, 6f, Ink.TILE, Ink.LINE)
            return height
        }
        // Scaled to about twice the drawn size: sharp in print, small in a PDF.
        val target = (width * 2).roundToInt().coerceAtMost(picture.width)
        val scaled = if (target < picture.width) Bitmap.createScaledBitmap(picture, target, (target * picture.height.toFloat() / picture.width).roundToInt(), true) else picture
        canvas.save()
        canvas.clipPath(Path().apply { addRoundRect(dst, 6f, 6f, Path.Direction.CW) })
        canvas.drawBitmap(scaled, null, dst, bitmapPaint)
        side.centering?.let { c ->
            val lines = EdgeLines.of(c, side.margin)
            val k = width / unitsW
            val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
            EdgeLine.entries.forEach { l ->
                val p = lines[l].toFloat() * k
                val (a, b) = if (l.vertical) floatArrayOf(x + p, y) to floatArrayOf(x + p, y + height) else floatArrayOf(x, y + p) to floatArrayOf(x + width, y + p)
                line.pathEffect = if (l.outer) DashPathEffect(floatArrayOf(lineWidth * 4, lineWidth * 2.5f), 0f) else null
                line.color = 0xB3000000.toInt(); line.strokeWidth = lineWidth * 2.2f
                canvas.drawLine(a[0], a[1], b[0], b[1], line)
                line.color = if (l.outer) 0xFFFFFFFF.toInt() else Ink.BORDER_LINE; line.strokeWidth = lineWidth
                canvas.drawLine(a[0], a[1], b[0], b[1], line)
            }
        }
        canvas.restore()
        if (scaled !== picture) scaled.recycle()
        return height
    }

    /** The red-outlined "estimate only" box; returns its height. */
    fun warning(x: Float, y: Float, width: Float, titleSize: Float, textSize: Float, pad: Float): Float {
        val inner = width - 2 * pad
        val h = pad * 2 + measure(ReportContent.WARNING_TITLE, inner, titleSize, bold = true) + titleSize * 0.3f + measure(ReportContent.WARNING_TEXT, inner, textSize)
        box(RectF(x, y, x + width, y + h), pad * 0.8f, Ink.PAPER, Ink.WARNING, (titleSize / 8f).coerceAtLeast(1f))
        var yy = y + pad
        yy += text(ReportContent.WARNING_TITLE, x + pad, yy, inner, titleSize, Ink.WARNING, bold = true) + titleSize * 0.3f
        text(ReportContent.WARNING_TEXT, x + pad, yy, inner, textSize)
        return h
    }

    /** Four sub-grade tiles across [width]; returns their height. */
    fun subGrades(e: GradeEstimate, x: Float, y: Float, width: Float, height: Float, gap: Float, labelSize: Float, gradeSize: Float) {
        val w = (width - 3 * gap) / 4
        GradeCategory.entries.forEachIndexed { i, c ->
            val left = x + i * (w + gap)
            box(RectF(left, y, left + w, y + height), labelSize * 0.8f, Ink.TILE, Ink.LINE)
            val pad = labelSize * 0.7f
            var yy = y + pad
            yy += text(c.label, left + pad, yy, w - 2 * pad, labelSize, Ink.MUTED, maxLines = 1)
            val g = e.categories[c]
            yy += text(g?.toString() ?: "–", left + pad, yy, w - 2 * pad, gradeSize, bold = true, maxLines = 1)
            if (g == null) text("Not checked", left + pad, yy, w - 2 * pad, labelSize * 0.9f, Ink.MUTED, maxLines = 1)
        }
    }

    companion object {
        fun srcRect(picture: Bitmap, margin: Int, r: UnitRect): Rect {
            val scale = picture.width / (CardGeometry.WIDTH_PX + 2.0 * margin)
            val x = (r.x * scale).roundToInt().coerceIn(0, picture.width - 1)
            val y = (r.y * scale).roundToInt().coerceIn(0, picture.height - 1)
            val w = (r.width * scale).roundToInt().coerceIn(1, picture.width - x)
            val h = (r.height * scale).roundToInt().coerceIn(1, picture.height - y)
            return Rect(x, y, x + w, y + h)
        }
    }
}

/** One portrait picture for messaging apps: card, estimate, sub-grades, main reasons, warning. */
object SummaryImage {
    const val WIDTH = 1080
    private const val MIN_HEIGHT = 1350
    private const val MAX_HEIGHT = 2200

    fun render(r: PreGradeReport): Bitmap {
        val tall = Bitmap.createBitmap(WIDTH, MAX_HEIGHT, Bitmap.Config.ARGB_8888)
        val used = draw(Canvas(tall), r)
        val height = used.roundToInt().coerceIn(MIN_HEIGHT, MAX_HEIGHT)
        val out = Bitmap.createBitmap(tall, 0, 0, WIDTH, height)
        if (out !== tall) tall.recycle()
        return out
    }

    /** Draws the summary; returns the height used. */
    internal fun draw(canvas: Canvas, r: PreGradeReport): Float {
        canvas.drawColor(Ink.PAPER)
        val p = Painter(canvas)
        val pad = 64f
        val w = WIDTH - 2 * pad
        var y = pad
        y += p.text("SLABLESS · PRE-GRADE ESTIMATE", pad, y, w, 28f, Ink.MUTED, bold = true) + 14f
        y += p.text(r.title, pad, y, w, 58f, bold = true, maxLines = 2) + 6f
        y += p.text(r.date + if (r.detailed) " · detailed check" else " · quick check", pad, y, w, 32f, Ink.MUTED) + 32f
        y += p.warning(pad, y, w, 34f, 28f, 26f) + 40f

        val e = r.estimate
        val front = r.side(CardFace.FRONT)
        val picW = 460f
        val picH = front?.let { p.cardWithLines(it, pad, y, picW, 3f) } ?: 0f
        val colX = pad + picW + 44f
        val colW = WIDTH - pad - colX
        var cy = y
        cy += p.text("ESTIMATED GRADE", colX, cy, colW, 28f, Ink.MUTED, bold = true)
        if (e == null) {
            p.text(noEstimate(front), colX, cy + 12f, colW, 34f)
        } else {
            cy += p.text(ReportContent.range(e), colX, cy, colW, 170f, bold = true, maxLines = 1)
            cy += p.text("Most likely ${e.likely}", colX, cy, colW, 44f, bold = true) + 8f
            cy += p.text("On a 1–10 scale", colX, cy, colW, 30f, Ink.MUTED)
            cy += p.text("Confidence ${e.confidence.label.lowercase()}", colX, cy, colW, 30f, Ink.MUTED) + 20f
            front?.graded?.let { c ->
                cy += p.text("Front centering", colX, cy, colW, 28f, Ink.MUTED)
                cy += p.text("${ratioText(c.leftRightPercent)} · ${ratioText(c.topBottomPercent)}", colX, cy, colW, 36f, bold = true)
                if (front.eCard) cy += p.text(ReportContent.ECARD_SUMMARY, colX, cy, colW, 26f, Ink.MUTED)
                front.edgesUnclear?.let { cy += p.text(ReportContent.edgesUnclearShort(it), colX, cy, colW, 26f, Ink.MUTED) }
            }
        }
        y = maxOf(y + picH, cy) + 40f

        if (e != null) {
            p.subGrades(e, pad, y, w, 170f, 20f, 28f, 64f)
            y += 170f + 40f
            if (e.reasons.isNotEmpty()) {
                y += p.text("What's holding it back", pad, y, w, 38f, bold = true) + 12f
                e.reasons.take(3).forEach { reason ->
                    p.text("•", pad, y, 30f, 32f)
                    y += p.text(forOthers(reason.text), pad + 34f, y, w - 34f, 32f, maxLines = 2) + 10f
                }
                y += 20f
            } else {
                y += p.text("Nothing flagged.", pad, y, w, 32f, Ink.MUTED) + 20f
            }
            ReportContent.centeringLeftOut(r.doubtful, e)?.let { y += p.text(it, pad, y, w, 28f, Ink.MUTED) + 12f }
            ReportContent.scopeNote(e)?.let { y += p.text(it, pad, y, w, 28f, Ink.MUTED) + 20f }
            if (r.userFlaws.isNotEmpty()) {
                y += p.text("Includes ${r.userFlaws.size} flaw${if (r.userFlaws.size == 1) "" else "s"} added by hand.", pad, y, w, 28f, Ink.MUTED) + 20f
            }
        }
        y += 10f
        y += p.text("Made with Slabless on a phone. Not a grade from any grading company.", pad, y, w, 26f, Ink.MUTED)
        return y + pad
    }
}

/** The 3-page A4 report: overview + centering; corners and edges; surface, findings, method. */
object ReportPages {
    /** A4 in PDF points (1/72 inch). */
    const val WIDTH = 595
    const val HEIGHT = 842
    const val COUNT = 3
    private const val M = 36f
    private const val CW = WIDTH - 2 * M
    private const val FOOT = HEIGHT - M + 8f

    fun draw(canvas: Canvas, r: PreGradeReport, page: Int) {
        canvas.drawColor(Ink.PAPER)
        val p = Painter(canvas)
        var y = header(p, r, page)
        when (page) {
            0 -> overview(p, r, y)
            1 -> cornersAndEdges(p, r, y)
            else -> findings(p, r, y)
        }
        p.text("Estimate only · not an official grade", M, FOOT, CW / 2, 8f, Ink.MUTED)
        p.text("Page ${page + 1} of $COUNT", M + CW / 2, FOOT, CW / 2, 8f, Ink.MUTED, align = Layout.Alignment.ALIGN_OPPOSITE)
    }

    private fun header(p: Painter, r: PreGradeReport, page: Int): Float {
        var y = M
        p.text("SLABLESS · PRE-GRADE REPORT", M, y, CW / 2, 8f, Ink.MUTED, bold = true)
        p.text(r.date + if (r.detailed) " · detailed check" else " · quick check", M + CW / 2, y, CW / 2, 8f, Ink.MUTED, align = Layout.Alignment.ALIGN_OPPOSITE)
        y += 16f
        if (page == 0) {
            y += p.text(r.title, M, y, CW, 20f, bold = true, maxLines = 2) + 10f
        } else {
            y += p.text(r.title, M, y, CW, 11f, bold = true, maxLines = 1) + 12f
        }
        return y
    }

    private fun sectionTitle(p: Painter, title: String, grade: Int?, y: Float): Float {
        val h = p.text(title, M, y, CW - 40f, 14f, bold = true)
        grade?.let { p.text("$it", M + CW - 40f, y, 40f, 14f, bold = true, align = Layout.Alignment.ALIGN_OPPOSITE) }
        p.canvas.drawLine(M, y + h + 3f, M + CW, y + h + 3f, Paint().apply { color = Ink.LINE; strokeWidth = 0.75f })
        return h + 10f
    }

    private fun overview(p: Painter, r: PreGradeReport, top: Float) {
        var y = top
        y += p.warning(M, y, CW, 10.5f, 9f, 10f) + 14f
        val e = r.estimate
        if (e == null) {
            y += p.text(noEstimate(r.side(CardFace.FRONT)), M, y, CW, 11f) + 14f
        } else {
            p.text("ESTIMATED GRADE", M, y, CW, 8f, Ink.MUTED, bold = true)
            y += 12f
            val rangeH = p.text(ReportContent.range(e), M, y, 150f, 52f, bold = true, maxLines = 1)
            var ry = y + 10f
            ry += p.text("Most likely ${e.likely}", M + 150f, ry, CW - 150f, 15f, bold = true) + 2f
            ry += p.text("On a 1–10 scale · confidence ${e.confidence.label.lowercase()}", M + 150f, ry, CW - 150f, 9.5f, Ink.MUTED)
            y += maxOf(rangeH, ry - y) + 6f
            ReportContent.centeringLeftOut(r.doubtful, e)?.let { y += p.text(it, M, y, CW, 9f, Ink.MUTED) + 4f }
            ReportContent.scopeNote(e)?.let { y += p.text("$it Flaws marked by hand are included.", M, y, CW, 9f, Ink.MUTED) + 10f }
            p.subGrades(e, M, y, CW, 54f, 8f, 8.5f, 20f)
            y += 54f + 16f
            y += p.text("What's holding it back", M, y, CW, 11.5f, bold = true) + 4f
            if (e.reasons.isEmpty()) {
                y += p.text("Nothing flagged.", M, y, CW, 10f, Ink.MUTED) + 4f
            }
            e.reasons.take(6).forEach { reason ->
                p.text("•", M, y, 10f, 10f)
                y += p.text(forOthers(reason.text), M + 12f, y, CW - 12f, 10f, maxLines = 2) + 3f
            }
            y += 12f
        }

        y += sectionTitle(p, "Centering", e?.categories?.get(GradeCategory.CENTERING), y)
        val colW = (CW - 16f) / 2
        var bottom = y
        r.sides.forEachIndexed { i, side ->
            val x = M + i * (colW + 16f)
            val picW = 104f
            val picH = p.cardWithLines(side, x, y, picW, 1f)
            val tx = x + picW + 10f
            val tw = colW - picW - 10f
            var ty = y
            val c = side.centering
            val g = side.graded ?: c
            val grade = g?.takeIf { side.edgesUnclear == null }?.let { GradeEstimator.centeringGrade(it, side.face) }
            ty += p.text(grade?.let { "${side.face.label} · $it" } ?: side.face.label, tx, ty, tw, 11.5f, bold = true) + 4f
            if (c == null) {
                ty += p.text("Centering couldn't be measured.", tx, ty, tw, 9f, Ink.MUTED)
            } else {
                ty += p.text("Left/right", tx, ty, tw, 8.5f, Ink.MUTED)
                ty += p.text(ratioText(g!!.leftRightPercent), tx, ty, tw, 13f, bold = true) + 3f
                ty += p.text("Top/bottom", tx, ty, tw, 8.5f, Ink.MUTED)
                ty += p.text(ratioText(g.topBottomPercent), tx, ty, tw, 13f, bold = true) + 5f
                if (side.eCard) ty += p.text(ReportContent.ECARD_REPORT, tx, ty, tw, 8.5f) + 4f
                ty += p.text(
                    (if (side.eCard) "Borders as measured (mm)" else "Borders (mm)") +
                        "\nleft %.1f · right %.1f\ntop %.1f · bottom %.1f".format(c.leftMm, c.rightMm, c.topMm, c.bottomMm),
                    tx, ty, tw, 8.5f, Ink.MUTED,
                )
                side.edgesUnclear?.let { ty += 4f + p.text(ReportContent.edgesUnclearShort(it), tx, ty + 4f, tw, 8.5f, Ink.MUTED) }
            }
            bottom = maxOf(bottom, y + picH, ty)
        }
        p.text("Dashed white lines: card edge. Solid blue lines: where the printed border ends.", M, bottom + 8f, CW, 8.5f, Ink.MUTED)
    }

    private fun cornersAndEdges(p: Painter, r: PreGradeReport, top: Float) {
        val e = r.estimate
        var y = top
        y += sectionTitle(p, "Corners", e?.categories?.get(GradeCategory.CORNERS), y)
        val corners = e?.corners.orEmpty()
        when {
            !r.detailed -> y += p.text("Not checked up close (quick check). Close-ups from the video:", M, y, CW, 9f, Ink.MUTED) + 6f
            r.measured.isNullOrEmpty() -> y += p.text(
                "Detailed check, but none of the close-ups could be lined up, so corners and edges weren't measured. Close-ups from the video:",
                M, y, CW, 9f, Ink.MUTED,
            ) + 6f
        }
        val cell = (CW - 3 * 8f) / 4
        r.sides.forEach { side ->
            y += p.text("${side.face.label} corners", M, y, CW, 9.5f, Ink.MUTED, bold = true) + 4f
            val labels = app.slabless.grading.ReportContent.cornerGrades(side.face, corners, r.measured)
            CardCorner.entries.forEachIndexed { i, corner ->
                val x = M + i * (cell + 8f)
                p.crop(side, ReportCrops.corner(corner, side.margin), RectF(x, y, x + cell, y + cell))
                val label = if (labels.grades.containsKey(corner)) "${corner.label} · ${labels.grades[corner]?.toString() ?: "–"}" else corner.label
                p.text(label, x, y + cell + 3f, cell, 9f, align = Layout.Alignment.ALIGN_CENTER, maxLines = 1)
            }
            y += cell + 20f
            val missing = labels.missing
            if (missing.isNotEmpty() && missing.size < CardCorner.entries.size) {
                y += p.text(
                    "Not checked up close: ${missing.joinToString { it.label.lowercase() }} (the close-up couldn't be lined up).",
                    M, y, CW, 8.5f, Ink.MUTED,
                ) + 6f
            }
        }

        y += 6f
        y += sectionTitle(p, "Edges", e?.categories?.get(GradeCategory.EDGES), y)
        val edges = e?.edges.orEmpty()
        if (edges.isEmpty()) {
            y += p.text("Not checked up close (quick check). Strips from the video, card edge on top:", M, y, CW, 9f, Ink.MUTED) + 6f
        } else {
            y += p.text("Strips with 3 mm of table; left and right are turned so the card's edge is on top.", M, y, CW, 9f, Ink.MUTED) + 6f
        }
        val colW = (CW - 16f) / 2
        val startY = y
        r.sides.forEachIndexed { i, side ->
            val x = M + i * (colW + 16f)
            var sy = startY
            sy += p.text("${side.face.label} edges", x, sy, colW, 9.5f, Ink.MUTED, bold = true) + 4f
            val graded = edges.filter { it.face == side.face }.associate { it.edge to it.grade }
            CardEdge.entries.forEach { edge ->
                val rect = ReportCrops.edge(edge, side.margin)
                val turned = edge == CardEdge.LEFT || edge == CardEdge.RIGHT
                val ratio = if (turned) rect.width / rect.height else rect.height / rect.width
                val h = (colW * ratio).toFloat()
                p.crop(side, rect, RectF(x, sy, x + colW, sy + h), rotation = when (edge) { CardEdge.LEFT -> 90; CardEdge.RIGHT -> -90; else -> 0 }, radius = 3f)
                sy += h + 2f
                sy += p.text(graded[edge]?.let { "${edge.label} · $it" } ?: edge.label, x, sy, colW, 8.5f, Ink.MUTED) + 6f
            }
        }
    }

    private fun findings(p: Painter, r: PreGradeReport, top: Float) {
        val e = r.estimate
        var y = top
        val surface = e?.categories?.get(GradeCategory.SURFACE)
        y += sectionTitle(p, "Surface", surface, y)
        y += p.text(
            ReportContent.surfaceSummary(
                r.surfaceChecked, r.surfaceToCheck, r.userFlaws.count { it.confirmed }, surface, forOthers = true,
            ),
            M, y, CW, 9.5f, Ink.MUTED,
        ) + 14f
        // just under the summary (4 pt below it), then the usual 14 pt before Findings
        ReportContent.surfaceCoverage(r.surfaceCoverage, forOthers = true)?.let { y += p.text(it, M, y - 10f, CW, 9.5f, Ink.MUTED) + 4f }

        // Method and disclaimer sit at the bottom; findings fill the space above them.
        val method = ReportContent.method(r.detailed, r.surfaceChecked)
        val methodH = p.measure("How", CW, 14f, bold = true) + 10f +
            method.sumOf { p.measure(it, CW - 12f, 8.5f).toDouble() + 3 }.toFloat() + 10f +
            p.measure("Disclaimer", CW, 10f, bold = true) + 3f + p.measure(ReportContent.DISCLAIMER, CW, 8.5f)
        val limit = FOOT - 16f - methodH

        y += sectionTitle(p, "Findings", null, y)
        val found = e?.let { ReportContent.findings(it) }.orEmpty()
        val rows = r.userFlaws.map { f -> Row.User(f) } + found.map { Row.Found(it) }
        if (rows.isEmpty()) {
            y += p.text(
                if (e?.corners.isNullOrEmpty()) "Findings come from the detailed check's close-ups, and from flaws added by hand." else "No flaws found in the close-ups.",
                M, y, CW, 9.5f, Ink.MUTED,
            ) + 8f
        }
        val crop = 62f
        var shown = 0
        for (row in rows) {
            if (y + crop + 8f > limit) break
            val side = r.side(row.face)
            val (spot, area) = when (row) {
                is Row.User -> UserFlawPicture.around(row.flaw, side?.margin ?: 0)
                is Row.Found -> GradeEstimator.markInPicture(row.finding.corner, row.finding.mark, side?.margin ?: 0)
            }
            val dst = RectF(M, y, M + crop, y + crop)
            if (side != null) {
                p.crop(side, area, dst)
                if (side.picture != null) p.ring(area, spot, dst, 1.5f)
            }
            val tx = M + crop + 12f
            val tw = CW - crop - 12f
            var ty = y + 2f
            when (row) {
                is Row.User -> {
                    val how = if (row.flaw.confirmed) "found in the video, confirmed by hand" else "added by hand"
                    ty += p.text(UserFlaws.describe(row.flaw).substringBefore(":").let { "$it · $how" }, tx, ty, tw, 10.5f, bold = true) + 2f
                    ty += p.text("${row.flaw.severity.label} ${row.flaw.type.label.lowercase()}", tx, ty, tw, 9.5f) + 2f
                    p.text("Holds it to ${UserFlaws.grade(row.flaw.type, row.flaw.severity)}", tx, ty, tw, 9f, Ink.MUTED)
                }
                is Row.Found -> {
                    ty += p.text(row.finding.title, tx, ty, tw, 10.5f, bold = true) + 2f
                    ty += p.text(row.finding.description, tx, ty, tw, 9.5f) + 2f
                    p.text(row.finding.measurements, tx, ty, tw, 9f, Ink.MUTED)
                }
            }
            y += crop + 8f
            shown++
        }
        if (shown < rows.size) {
            p.text("${rows.size - shown} more finding${if (rows.size - shown == 1) "" else "s"} on the phone.", M, y, CW, 9f, Ink.MUTED)
        }

        var my = limit + 8f
        my += sectionTitle(p, "How this was estimated", null, my)
        method.forEach { line ->
            p.text("•", M, my, 10f, 8.5f, Ink.MUTED)
            my += p.text(line, M + 12f, my, CW - 12f, 8.5f, Ink.MUTED) + 3f
        }
        my += 10f
        my += p.text("Disclaimer", M, my, CW, 10f, Ink.WARNING, bold = true) + 3f
        p.text(ReportContent.DISCLAIMER, M, my, CW, 8.5f)
    }

    private sealed interface Row {
        val face: CardFace
        class User(val flaw: UserFlaw) : Row { override val face get() = flaw.face }
        class Found(val finding: app.slabless.grading.ReportFinding) : Row { override val face get() = finding.face }
    }
}

/** What a report says instead of an estimate. */
private fun noEstimate(front: ReportSide?): String =
    if (front?.centering != null && front.edgesUnclear != null) {
        "No estimate: the card's edges were hard to find against the surface, so its centering can't be trusted."
    } else {
        "No estimate: the front's centering couldn't be measured."
    }

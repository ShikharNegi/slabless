package app.slabless.ui.store

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader

/**
 * Made-up card pictures for the store screenshots: a border, a coloured panel, an "art" window with plain shapes
 * and grey bars where text would be. No artwork, no names (the rule in CLAUDE.md). 10 px per mm, like the app's
 * flattened pictures, so [framed] lines up with the centering lines the result page draws.
 */
object AbstractCards {
    const val W = 630
    const val H = 880

    private class Look(val top: Int, val bottom: Int, val border: Int, val shape: Int)

    private val looks = listOf(
        Look(0xFFE8603C.toInt(), 0xFF7A1F2B.toInt(), 0xFFE4E6EA.toInt(), 0),
        Look(0xFF2E9BD6.toInt(), 0xFF173E7A.toInt(), 0xFFE4E6EA.toInt(), 1),
        Look(0xFF5FBF6A.toInt(), 0xFF1E5E46.toInt(), 0xFFE4E6EA.toInt(), 2),
        Look(0xFF9B6BE0.toInt(), 0xFF3B2470.toInt(), 0xFF2A2D33.toInt(), 0),
        Look(0xFFF2B33D.toInt(), 0xFFB4532A.toInt(), 0xFFE4E6EA.toInt(), 1),
        Look(0xFF4FC7C0.toInt(), 0xFF1F4F6E.toInt(), 0xFF2A2D33.toInt(), 2),
        Look(0xFFE2577E.toInt(), 0xFF5A2350.toInt(), 0xFFE4E6EA.toInt(), 1),
        Look(0xFF8C9AAE.toInt(), 0xFF333C4E.toInt(), 0xFFE4E6EA.toInt(), 0),
    )

    /** Insets of the printed panel from the card's edge, in px (10 px/mm). */
    data class Insets(val left: Int = 28, val right: Int = 28, val top: Int = 28, val bottom: Int = 28)

    /** Card number [seed]'s picture, just the card (transparent outside its rounded corners). */
    fun card(seed: Int, insets: Insets = Insets()): Bitmap {
        val bitmap = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888)
        draw(Canvas(bitmap), seed, insets)
        return bitmap
    }

    /** The card lying on a mat with [margin] px around it, as the pre-grade saves its side pictures. */
    fun framed(seed: Int, insets: Insets, margin: Int, mat: Int = 0xFF2F3A48.toInt()): Bitmap {
        val bitmap = Bitmap.createBitmap(W + 2 * margin, H + 2 * margin, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(mat)
        // a little texture so the mat doesn't look flat
        val speck = Paint(Paint.ANTI_ALIAS_FLAG)
        val random = java.util.Random(7)
        repeat(4000) {
            speck.color = if (random.nextBoolean()) 0x10FFFFFF else 0x14000000
            canvas.drawCircle(random.nextFloat() * bitmap.width, random.nextFloat() * bitmap.height, 1.5f, speck)
        }
        canvas.save()
        canvas.translate(margin.toFloat(), margin.toFloat())
        draw(canvas, seed, insets)
        canvas.restore()
        return bitmap
    }

    private fun draw(canvas: Canvas, seed: Int, insets: Insets) {
        val look = looks[seed % looks.size]
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        val outer = RectF(0f, 0f, W.toFloat(), H.toFloat())
        val clip = Path().apply { addRoundRect(outer, 35f, 35f, Path.Direction.CW) }
        canvas.save()
        canvas.clipPath(clip)
        paint.color = look.border
        canvas.drawRect(outer, paint)

        // the printed panel
        val panel = RectF(insets.left.toFloat(), insets.top.toFloat(), (W - insets.right).toFloat(), (H - insets.bottom).toFloat())
        paint.shader = LinearGradient(0f, panel.top, 0f, panel.bottom, look.top, look.bottom, Shader.TileMode.CLAMP)
        canvas.drawRoundRect(panel, 10f, 10f, paint)
        paint.shader = null

        // name bar and a dot where the header would be
        paint.color = 0xCCFFFFFF.toInt()
        canvas.drawRoundRect(RectF(panel.left + 30, panel.top + 26, panel.left + 270, panel.top + 52), 13f, 13f, paint)
        canvas.drawCircle(panel.right - 46, panel.top + 39, 17f, paint)

        // the art window
        val art = RectF(panel.left + 26, panel.top + 76, panel.right - 26, panel.top + 76 + 360)
        canvas.save()
        canvas.clipRect(art)
        paint.shader = LinearGradient(art.left, art.top, art.right, art.bottom, lighter(look.top), look.bottom, Shader.TileMode.CLAMP)
        canvas.drawRect(art, paint)
        paint.shader = null
        val cx = art.centerX()
        val cy = art.centerY()
        when (look.shape) {
            0 -> {
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = 14f
                for (r in listOf(60f, 110f, 160f, 210f)) {
                    paint.color = Color.argb(70 - (r / 4).toInt(), 255, 255, 255)
                    canvas.drawCircle(cx + 40, cy + 20, r, paint)
                }
                paint.style = Paint.Style.FILL
                paint.color = 0x55FFFFFF
                canvas.drawCircle(cx + 40, cy + 20, 34f, paint)
            }
            1 -> {
                paint.color = 0x40FFFFFF
                val hills = Path().apply {
                    moveTo(art.left, art.bottom)
                    lineTo(art.left, art.bottom - 90)
                    lineTo(art.left + 150, art.bottom - 230)
                    lineTo(art.left + 270, art.bottom - 120)
                    lineTo(art.left + 380, art.bottom - 260)
                    lineTo(art.right, art.bottom - 110)
                    lineTo(art.right, art.bottom)
                    close()
                }
                canvas.drawPath(hills, paint)
                paint.color = 0x66FFFFFF
                canvas.drawCircle(art.left + 120, art.top + 90, 40f, paint)
            }
            else -> {
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = 18f
                for (i in -6..10) {
                    paint.color = if (i % 2 == 0) 0x2EFFFFFF else 0x18000000
                    canvas.drawLine(art.left + i * 60f, art.bottom, art.left + i * 60f + 360f, art.top, paint)
                }
                paint.style = Paint.Style.FILL
                paint.color = 0x50FFFFFF
                val diamond = Path().apply {
                    moveTo(cx, cy - 90); lineTo(cx + 70, cy); lineTo(cx, cy + 90); lineTo(cx - 70, cy); close()
                }
                canvas.drawPath(diamond, paint)
            }
        }
        // a holo-like sheen across the window
        paint.shader = LinearGradient(art.left, art.top, art.right, art.bottom, intArrayOf(0x00FFFFFF, 0x33FFFFFF, 0x00FFFFFF), floatArrayOf(0.25f, 0.5f, 0.75f), Shader.TileMode.CLAMP)
        canvas.drawRect(art, paint)
        paint.shader = null
        canvas.restore()
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 5f
        paint.color = 0x99FFFFFF.toInt()
        canvas.drawRect(art, paint)
        paint.style = Paint.Style.FILL

        // where the text would be
        var y = art.bottom + 40
        paint.color = 0x40FFFFFF
        for (width in listOf(0.82f, 0.64f, 0.9f, 0.5f)) {
            canvas.drawRoundRect(RectF(panel.left + 34, y, panel.left + 34 + (panel.width() - 68) * width, y + 18), 9f, 9f, paint)
            y += 46
        }
        paint.color = 0x2EFFFFFF
        canvas.drawRoundRect(RectF(panel.left + 34, panel.bottom - 46, panel.left + 190, panel.bottom - 30), 8f, 8f, paint)
        canvas.drawRoundRect(RectF(panel.right - 150, panel.bottom - 46, panel.right - 34, panel.bottom - 30), 8f, 8f, paint)
        canvas.restore()
    }

    private fun lighter(color: Int): Int {
        fun mix(c: Int) = c + (255 - c) * 35 / 100
        return Color.rgb(mix(Color.red(color)), mix(Color.green(color)), mix(Color.blue(color)))
    }
}

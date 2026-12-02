package app.slabless.grading

import kotlin.math.roundToInt
import org.opencv.core.Mat
import org.opencv.core.MatOfByte
import org.opencv.core.MatOfInt
import org.opencv.core.Rect
import org.opencv.core.Size
import org.opencv.imgcodecs.Imgcodecs
import org.opencv.imgproc.Imgproc

/**
 * Cuts the card out of a flattened picture for the user's own card picture: a pre-grade's saved side picture or
 * a flattened photo, both with [CardGeometry.MARGIN_PX]-style margins of table around the card.
 */
object CardPictureCrop {
    /** Tall side of a stored own picture (10 px/mm, like the flattened card): ~100–150 KB as a JPEG. */
    const val MAX_HEIGHT = CardGeometry.HEIGHT_PX
    const val QUALITY = 88

    /**
     * The card alone from [framed], a picture of the card with [marginPx] (in flattened 10 px/mm units) of its
     * surroundings on every side, at whatever size it was saved. [marginPx] 0 = already just the card.
     */
    fun card(framed: Mat, marginPx: Int): Mat {
        val x = (framed.width() * marginPx / (CardGeometry.WIDTH_PX + 2.0 * marginPx)).roundToInt()
        val y = (framed.height() * marginPx / (CardGeometry.HEIGHT_PX + 2.0 * marginPx)).roundToInt()
        val inner = Mat(framed, Rect(x, y, framed.width() - 2 * x, framed.height() - 2 * y))
        val out = Mat()
        if (inner.height() > MAX_HEIGHT) {
            val f = MAX_HEIGHT.toDouble() / inner.height()
            Imgproc.resize(inner, out, Size(inner.width() * f, MAX_HEIGHT.toDouble()), 0.0, 0.0, Imgproc.INTER_AREA)
        } else {
            inner.copyTo(out)
        }
        inner.release()
        return out
    }

    fun jpeg(card: Mat): ByteArray {
        val buf = MatOfByte()
        val params = MatOfInt(Imgcodecs.IMWRITE_JPEG_QUALITY, QUALITY)
        try {
            check(Imgcodecs.imencode(".jpg", card, buf, params)) { "JPEG encoding failed" }
            return buf.toArray()
        } finally {
            buf.release(); params.release()
        }
    }
}

package app.slabless.grading

import java.io.File
import org.opencv.core.Mat
import org.opencv.core.MatOfByte
import org.opencv.core.MatOfInt
import org.opencv.core.Size
import org.opencv.imgcodecs.Imgcodecs
import org.opencv.imgproc.Imgproc

/**
 * Writes a pre-grade's result images as JPEGs, keeping the folder under [budgetBytes] in total
 * (the roadmap caps results at 1 MB). Images are scaled to [maxSide] and the JPEG quality is
 * stepped down until everything fits.
 */
class ResultImages(private val budgetBytes: Long = 1_000_000, private val maxSide: Int = 700) {

    /** Encodes and writes [images] (file name → image); returns the total size written. */
    fun write(dir: File, images: Map<String, Mat>): Long {
        dir.mkdirs()
        val scaled = images.mapValues { (_, m) -> scaleDown(m) }
        try {
            for (quality in listOf(85, 75, 65, 55, 45, 35)) {
                val encoded = scaled.mapValues { (_, m) -> encode(m, quality) }
                val total = encoded.values.sumOf { it.size.toLong() }
                if (total <= budgetBytes || quality == 35) {
                    encoded.forEach { (name, bytes) -> File(dir, name).writeBytes(bytes) }
                    return total
                }
            }
            error("unreachable")
        } finally {
            scaled.forEach { (name, m) -> if (m !== images[name]) m.release() }
        }
    }

    private fun scaleDown(m: Mat): Mat {
        val longest = maxOf(m.width(), m.height())
        if (longest <= maxSide) return m
        val f = maxSide.toDouble() / longest
        val out = Mat()
        Imgproc.resize(m, out, Size(m.width() * f, m.height() * f), 0.0, 0.0, Imgproc.INTER_AREA)
        return out
    }

    private fun encode(m: Mat, quality: Int): ByteArray {
        val buf = MatOfByte()
        val params = MatOfInt(Imgcodecs.IMWRITE_JPEG_QUALITY, quality)
        try {
            check(Imgcodecs.imencode(".jpg", m, buf, params)) { "JPEG encoding failed" }
            return buf.toArray()
        } finally {
            buf.release(); params.release()
        }
    }

    companion object {
        const val FRONT = "front.jpg"
        const val BACK = "back.jpg"
    }
}

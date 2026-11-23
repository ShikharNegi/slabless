package app.slabless.grading

import java.io.File
import org.opencv.core.Core
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.MatOfByte
import org.opencv.core.MatOfInt
import org.opencv.core.Scalar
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

    /** Replaces one image in [dir], keeping the folder as a whole under the budget. */
    fun replace(dir: File, name: String, image: Mat): Long {
        val others = dir.listFiles().orEmpty().filter { it.name != name }.sumOf { it.length() }
        val scaled = scaleDown(image)
        try {
            for (quality in listOf(85, 75, 65, 55, 45, 35)) {
                val bytes = encode(scaled, quality)
                if (others + bytes.size <= budgetBytes || quality == 35) {
                    File(dir, name).writeBytes(bytes)
                    return others + bytes.size
                }
            }
            error("unreachable")
        } finally {
            if (scaled !== image) scaled.release()
        }
    }

    /**
     * Redraws a saved picture after the user moved the card's edges, so the edges are back at
     * the standard place ([EdgeLines.recrop]); [unitsWidth] × [unitsHeight] is the picture's size
     * in [EdgeLines] units. Areas that were outside the old picture become black.
     */
    fun recrop(dir: File, name: String, recrop: EdgeLines.Recrop, unitsWidth: Double, unitsHeight: Double) {
        val file = File(dir, name)
        val image = Imgcodecs.imread(file.absolutePath)
        check(!image.empty()) { "Couldn't read ${file.name}" }
        val fx = image.width() / unitsWidth
        val fy = image.height() / unitsHeight
        val transform = Mat(2, 3, CvType.CV_64F)
        transform.put(0, 0, recrop.scaleX, 0.0, recrop.offsetX * fx, 0.0, recrop.scaleY, recrop.offsetY * fy)
        val out = Mat()
        try {
            Imgproc.warpAffine(image, out, transform, image.size(), Imgproc.INTER_LINEAR, Core.BORDER_CONSTANT, Scalar(0.0, 0.0, 0.0))
            replace(dir, name, out)
        } finally {
            image.release(); transform.release(); out.release()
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
        /** Card plus [CardGeometry.MARGIN_PX] of its surroundings. */
        const val FRONT = "front-framed.jpg"
        const val BACK = "back-framed.jpg"
        /** First pictures saved, cropped exactly to the detected card (no margin). */
        const val LEGACY_FRONT = "front.jpg"
        const val LEGACY_BACK = "back.jpg"
    }
}

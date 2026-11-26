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
 * (the roadmap caps results at 1 MB). Images are kept at up to [maxSide] px and the JPEG
 * quality is stepped down until everything fits; only if that isn't enough are they shrunk.
 */
class ResultImages(private val budgetBytes: Long = BUDGET_BYTES, private val maxSide: Int = 1100) {

    /** Encodes and writes [images] (file name → image); returns the total size written. */
    fun write(dir: File, images: Map<String, Mat>): Long {
        dir.mkdirs()
        // Lower the JPEG quality first; only if even that doesn't fit, use fewer pixels.
        for (shrink in listOf(1.0, 0.75, 0.5)) {
            val scaled = images.mapValues { (_, m) -> scaleDown(m, shrink) }
            try {
                for (quality in QUALITIES) {
                    val encoded = scaled.mapValues { (_, m) -> encode(m, quality) }
                    val total = encoded.values.sumOf { it.size.toLong() }
                    if (total <= budgetBytes || (quality == QUALITIES.last() && shrink == 0.5)) {
                        encoded.forEach { (name, bytes) -> File(dir, name).writeBytes(bytes) }
                        return total
                    }
                }
            } finally {
                scaled.forEach { (name, m) -> if (m !== images[name]) m.release() }
            }
        }
        error("unreachable")
    }

    /** Replaces one image in [dir], keeping the folder as a whole under the budget. */
    fun replace(dir: File, name: String, image: Mat): Long {
        val others = dir.listFiles().orEmpty().filter { it.name != name }.sumOf { it.length() }
        for (shrink in listOf(1.0, 0.75, 0.5)) {
            val scaled = scaleDown(image, shrink)
            try {
                for (quality in QUALITIES) {
                    val bytes = encode(scaled, quality)
                    if (others + bytes.size <= budgetBytes || (quality == QUALITIES.last() && shrink == 0.5)) {
                        File(dir, name).writeBytes(bytes)
                        return others + bytes.size
                    }
                }
            } finally {
                if (scaled !== image) scaled.release()
            }
        }
        error("unreachable")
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

    private fun scaleDown(m: Mat, shrink: Double = 1.0): Mat {
        val longest = maxOf(m.width(), m.height())
        val target = maxSide.coerceAtMost(longest) * shrink
        if (longest <= target) return m
        val f = target / longest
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
        private val QUALITIES = listOf(88, 80, 70, 60, 50, 40)
        /** Card plus [CardGeometry.MARGIN_PX] of its surroundings; the margin is in the name. */
        /** All of a pre-grade's pictures together stay under this. */
        const val BUDGET_BYTES = 1_000_000L

        const val FRONT = "front-m${CardGeometry.MARGIN_PX}.jpg"
        const val BACK = "back-m${CardGeometry.MARGIN_PX}.jpg"
        /** Pictures saved with a 4 mm margin, before the margin was in the name. */
        const val FRAMED40_FRONT = "front-framed.jpg"
        const val FRAMED40_BACK = "back-framed.jpg"
        /** First pictures saved, cropped exactly to the detected card (no margin). */
        const val LEGACY_FRONT = "front.jpg"
        const val LEGACY_BACK = "back.jpg"
    }
}

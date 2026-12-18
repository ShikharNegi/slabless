package app.slabless.scan

import androidx.annotation.OptIn
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognizer

/**
 * CameraX hands every preview frame to [analyze]; ML Kit reads its text on-device and the
 * result is turned into a [ScanReading]. The frame is only released (`close`) once ML Kit
 * is done, and CameraX drops frames meanwhile, so analysis never queues up.
 */
class CardTextAnalyzer(
    private val recognizer: TextRecognizer,
    /** The Japanese reader (kana and Latin), tried now and then ([ReaderChoice]); null: Latin only. */
    private val japanese: TextRecognizer? = null,
    private val onReading: (ScanReading) -> Unit,
    /** Every line read, for checking candidates against the whole card ([ScanEvidence]). */
    private val onLines: (List<TextLine>) -> Unit = {},
    /** The frame's brightness, when it read any text: compared with the candidates' pictures ([PictureMatch]). */
    private val onPicture: (GrayFrame) -> Unit = {},
) : ImageAnalysis.Analyzer {

    private val choice = ReaderChoice()

    @OptIn(ExperimentalGetImage::class)
    override fun analyze(image: ImageProxy) {
        val media = image.image ?: run { image.close(); return }
        val input = InputImage.fromMediaImage(media, image.imageInfo.rotationDegrees)
        val reader = if (japanese == null) ReaderChoice.Reader.LATIN else choice.next()
        val started = System.nanoTime()
        (if (reader == ReaderChoice.Reader.LATIN) recognizer else japanese!!).process(input)
            .addOnSuccessListener { text ->
                val lines = linesOf(text)
                val isJapanese = LanguageDetector.isJapanese(lines.map { it.text })
                if (DebugScanLog.enabled && reader != ReaderChoice.Reader.LATIN) {
                    DebugScanLog.note("reader $reader ${(System.nanoTime() - started) / 1_000_000} ms, japanese=$isJapanese")
                }
                if (!choice.read(reader, isJapanese)) return@addOnSuccessListener
                val reading = toReading(text)
                onLines(lines)
                if (lines.isNotEmpty()) runCatching { onPicture(grayOf(image)) }
                if (DebugScanLog.enabled && DebugScanLog.frame(lines, reading)) {
                    // debug builds: a picture of what was being read (the frame is still open here)
                    runCatching { DebugScanLog.picture(image.toBitmap(), image.imageInfo.rotationDegrees) }
                }
                onReading(reading)
            }
            .addOnCompleteListener { image.close() }
    }

    companion object {
        /** The Y plane (brightness) copied out row by row (rows may be padded: [rowStride]), with the chroma planes. */
        fun grayOf(image: ImageProxy): GrayFrame {
            val plane = image.planes[0]
            val w = image.width
            val h = image.height
            val buf = plane.buffer.duplicate().apply { rewind() }
            val out = ByteArray(w * h)
            for (y in 0 until h) {
                buf.position(y * plane.rowStride)
                buf.get(out, y * w, w)
            }
            // colour is only for the anniversary stamp: an odd plane layout leaves it out, not the picture check
            val u = runCatching { chroma(image.planes[1], w, h) }.getOrNull()
            val v = u?.let { runCatching { chroma(image.planes[2], w, h) }.getOrNull() }
            return GrayFrame(w, h, out, u.takeIf { v != null }, v, image.imageInfo.rotationDegrees)
        }

        /** A chroma plane (half size each way), packed: rows may be padded and pixels interleaved ([pixelStride] 2). */
        private fun chroma(plane: ImageProxy.PlaneProxy, w: Int, h: Int): ByteArray {
            val cw = (w + 1) / 2
            val ch = (h + 1) / 2
            val buf = plane.buffer.duplicate().apply { rewind() }
            val out = ByteArray(cw * ch)
            val step = plane.pixelStride
            val row = ByteArray(plane.rowStride)
            for (y in 0 until ch) {
                buf.position(y * plane.rowStride)
                val n = minOf(plane.rowStride, buf.remaining())
                buf.get(row, 0, n)
                for (x in 0 until cw) out[y * cw + x] = row.getOrElse(x * step) { 0 }
            }
            return out
        }

        fun toReading(text: Text): ScanReading {
            val lines = linesOf(text)
            return ScanReading(CollectorNumberParser.parse(lines), CardNameGuesser.guess(lines))
        }

        fun linesOf(text: Text): List<TextLine> = text.textBlocks.flatMap { it.lines }.mapNotNull { line ->
            val box = line.boundingBox ?: return@mapNotNull null
            // full-width digits and slashes (the Japanese reader gives "０４６／０６３") as plain ones
            TextLine(java.text.Normalizer.normalize(line.text, java.text.Normalizer.Form.NFKC), box.top, box.height())
        }
    }
}

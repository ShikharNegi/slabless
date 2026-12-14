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
    private val onReading: (ScanReading) -> Unit,
    /** Every line read, for checking candidates against the whole card ([ScanEvidence]). */
    private val onLines: (List<TextLine>) -> Unit = {},
    /** The frame's brightness, when it read any text: compared with the candidates' pictures ([PictureMatch]). */
    private val onPicture: (GrayFrame) -> Unit = {},
) : ImageAnalysis.Analyzer {

    @OptIn(ExperimentalGetImage::class)
    override fun analyze(image: ImageProxy) {
        val media = image.image ?: run { image.close(); return }
        val input = InputImage.fromMediaImage(media, image.imageInfo.rotationDegrees)
        recognizer.process(input)
            .addOnSuccessListener { text ->
                val reading = toReading(text)
                val lines = linesOf(text)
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
        /** The Y plane (brightness) copied out row by row; rows may be padded ([rowStride]). */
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
            return GrayFrame(w, h, out)
        }

        fun toReading(text: Text): ScanReading {
            val lines = linesOf(text)
            return ScanReading(CollectorNumberParser.parse(lines), CardNameGuesser.guess(lines))
        }

        fun linesOf(text: Text): List<TextLine> = text.textBlocks.flatMap { it.lines }.mapNotNull { line ->
            val box = line.boundingBox ?: return@mapNotNull null
            TextLine(line.text, box.top, box.height())
        }
    }
}

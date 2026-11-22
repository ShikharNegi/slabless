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
) : ImageAnalysis.Analyzer {

    @OptIn(ExperimentalGetImage::class)
    override fun analyze(image: ImageProxy) {
        val media = image.image ?: run { image.close(); return }
        val input = InputImage.fromMediaImage(media, image.imageInfo.rotationDegrees)
        recognizer.process(input)
            .addOnSuccessListener { text -> onReading(toReading(text)) }
            .addOnCompleteListener { image.close() }
    }

    companion object {
        fun toReading(text: Text): ScanReading {
            val lines = text.textBlocks.flatMap { it.lines }.mapNotNull { line ->
                val box = line.boundingBox ?: return@mapNotNull null
                TextLine(line.text, box.top, box.height())
            }
            return ScanReading(CollectorNumberParser.parse(lines), CardNameGuesser.guess(lines))
        }
    }
}

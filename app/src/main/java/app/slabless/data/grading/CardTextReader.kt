package app.slabless.data.grading

import android.graphics.Bitmap
import androidx.core.graphics.createBitmap
import app.slabless.grading.CardWarper
import app.slabless.scan.CardTextAnalyzer
import app.slabless.scan.ScanReading
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import org.opencv.android.Utils
import org.opencv.core.Mat
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc

/**
 * Reads the card's number ("7/100") and name from the front's flattened views, to link the pre-grade to
 * a card. An interface so the flow can be tested without ML Kit (it needs a real phone).
 */
fun interface CardTextReader {
    /** [views]: framed flattened views of the front, best (glare-free) first. Null if nothing was read. */
    suspend fun read(views: List<Mat>): ScanReading?
}

/**
 * ML Kit's on-device text recognition, as used by the scanner, run on the glare-free picture of the front
 * (then the next sharpest views, then the picture upside down, until a number is read). Views are flattened
 * at 10 px per mm, so the number's digits are only ~13 px tall: the card is enlarged 2× first, as ML Kit reads
 * small text poorly.
 */
@Singleton
class MlKitCardTextReader @Inject constructor() : CardTextReader {

    private val recognizer by lazy { TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS) }

    override suspend fun read(views: List<Mat>): ScanReading? = withContext(Dispatchers.Default) {
        val readings = mutableListOf<ScanReading>()
        // upright views first, then the best one turned around (the card was recorded upside down)
        val attempts = views.take(MAX_VIEWS).map { it to 0 } + listOfNotNull(views.firstOrNull()?.let { it to 180 })
        for ((view, rotation) in attempts) {
            val bitmap = toBitmap(view)
            val reading = try {
                recognize(bitmap, rotation)
            } catch (e: Exception) {
                null // ML Kit failed (e.g. its model is still downloading): try the next view
            } finally {
                bitmap.recycle()
            }
            reading?.let { readings += it }
            if (reading?.collectorNumber != null) break
        }
        combine(readings)
    }

    private fun toBitmap(view: Mat): Bitmap {
        val card = CardWarper.cardArea(view)
        val big = Mat()
        val rgba = Mat()
        try {
            Imgproc.resize(card, big, Size(card.cols() * SCALE, card.rows() * SCALE), 0.0, 0.0, Imgproc.INTER_CUBIC)
            Imgproc.cvtColor(big, rgba, if (big.channels() == 1) Imgproc.COLOR_GRAY2RGBA else Imgproc.COLOR_BGR2RGBA)
            return createBitmap(rgba.cols(), rgba.rows()).also { Utils.matToBitmap(rgba, it) }
        } finally {
            card.release(); big.release(); rgba.release()
        }
    }

    private suspend fun recognize(bitmap: Bitmap, rotation: Int): ScanReading =
        suspendCancellableCoroutine { cont ->
            recognizer.process(InputImage.fromBitmap(bitmap, rotation))
                .addOnSuccessListener { text -> cont.resume(CardTextAnalyzer.toReading(text)) }
                .addOnFailureListener { e -> cont.resumeWithException(e) }
        }

    companion object {
        const val MAX_VIEWS = 3
        const val SCALE = 2.0

        /**
         * One reading from several attempts: the first that has a number (with a name from any attempt if it
         * has none), else the first name read. Null if nothing was read at all.
         */
        fun combine(readings: List<ScanReading>): ScanReading? {
            val name = readings.firstNotNullOfOrNull { it.name?.takeIf(String::isNotBlank) }
            val withNumber = readings.firstOrNull { it.collectorNumber != null }
            return when {
                withNumber != null -> withNumber.copy(name = withNumber.name ?: name)
                name != null -> ScanReading(null, name)
                else -> null
            }
        }
    }
}

package app.slabless.data.grading

import android.content.Context
import android.graphics.BitmapFactory
import android.media.ExifInterface
import android.net.Uri
import app.slabless.grading.CardFace
import app.slabless.grading.SideAnalysis
import app.slabless.grading.SideAnalyzer
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.opencv.android.OpenCVLoader
import org.opencv.android.Utils
import org.opencv.core.Core
import org.opencv.core.Mat
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc

/** Opens a gallery photo the right way up, as a BGR picture. Null if it can't be read. Faked in tests. */
fun interface PhotoLoader {
    suspend fun load(uri: Uri): Mat?
}

/**
 * Android's decoder, at most [MAX_SIDE] px on the long side (like the video frames the analysis is tuned on; a
 * 12-50 MP photo would only cost memory). Phone photos are often stored sideways with an EXIF note saying how to
 * turn them: that turn is applied here, or the card would be measured on its side.
 */
class AndroidPhotoLoader @Inject constructor(@ApplicationContext private val context: Context) : PhotoLoader {
    override suspend fun load(uri: Uri): Mat? = withContext(Dispatchers.IO) {
        check(OpenCVLoader.initLocal()) { "Couldn't load OpenCV" }
        val resolver = context.contentResolver
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) } ?: return@withContext null
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@withContext null
        // decode at a power-of-two reduction close to the target, so a huge photo never sits in memory at full size
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= MAX_SIDE) sample *= 2
        val bitmap = resolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
        } ?: return@withContext null
        val turn = resolver.openInputStream(uri)?.use { exifTurn(ExifInterface(it)) } ?: 0
        val rgba = Mat()
        Utils.bitmapToMat(bitmap, rgba)
        bitmap.recycle()
        val bgr = Mat()
        Imgproc.cvtColor(rgba, bgr, Imgproc.COLOR_RGBA2BGR)
        rgba.release()
        when (turn) {
            90 -> Core.rotate(bgr, bgr, Core.ROTATE_90_CLOCKWISE)
            180 -> Core.rotate(bgr, bgr, Core.ROTATE_180)
            270 -> Core.rotate(bgr, bgr, Core.ROTATE_90_COUNTERCLOCKWISE)
        }
        val k = MAX_SIDE.toDouble() / maxOf(bgr.width(), bgr.height())
        if (k < 1) Imgproc.resize(bgr, bgr, Size(), k, k, Imgproc.INTER_AREA)
        bgr
    }

    private fun exifTurn(exif: ExifInterface): Int = when (exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
        ExifInterface.ORIENTATION_ROTATE_90 -> 90
        ExifInterface.ORIENTATION_ROTATE_180 -> 180
        ExifInterface.ORIENTATION_ROTATE_270 -> 270
        else -> 0
    }

    companion object {
        const val MAX_SIDE = 1920
    }
}

sealed interface PhotoCheckResult {
    data class Saved(val id: Long) : PhotoCheckResult
    /** No card was found in that side's photo (nothing saved). */
    data class CardNotFound(val face: CardFace) : PhotoCheckResult
    data class Unreadable(val face: CardFace) : PhotoCheckResult
}

/**
 * "Check a photo": each side's photo goes through the same analysis as one video frame (card found, flattened,
 * centering measured), is saved as a photo check (centering only) and the front's name and number are read to
 * link the card, as after a video check.
 */
class PhotoChecker @Inject constructor(
    private val loader: PhotoLoader,
    private val repository: PreGradeRepository,
    private val textReader: CardTextReader,
    private val linker: PreGradeCardLinker,
) {
    suspend fun check(front: Uri, back: Uri?): PhotoCheckResult {
        val frontSide = analyse(front) ?: return PhotoCheckResult.Unreadable(CardFace.FRONT)
        if (!frontSide.cardFound) return frontSide.release().let { PhotoCheckResult.CardNotFound(CardFace.FRONT) }
        val backSide = back?.let { uri ->
            val side = analyse(uri) ?: return frontSide.release().let { PhotoCheckResult.Unreadable(CardFace.BACK) }
            if (!side.cardFound) {
                side.release(); frontSide.release()
                return PhotoCheckResult.CardNotFound(CardFace.BACK)
            }
            side
        }
        try {
            val id = repository.save(frontSide.toResult(), backSide?.toResult(), fromPhoto = true)
            linker.attachReading(id, textReader.read(frontSide.bestWarps.take(1)))
            return PhotoCheckResult.Saved(id)
        } finally {
            frontSide.release()
            backSide?.release()
        }
    }

    private suspend fun analyse(uri: Uri): SideAnalysis? {
        val photo = loader.load(uri) ?: return null
        return withContext(Dispatchers.Default) {
            try {
                SideAnalyzer().apply { offer(photo) }.finish()
            } finally {
                photo.release()
            }
        }
    }

    private fun SideAnalysis.toResult() = SideResult(centering, bestWarps.firstOrNull(), outline, surface)
}

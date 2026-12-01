package app.slabless.data.grading

import android.content.ContentResolver
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.os.Build
import android.util.Log
import androidx.annotation.RequiresApi
import app.slabless.grading.CardFace
import app.slabless.grading.SideAnalysis
import app.slabless.grading.SideAnalyzer
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.opencv.android.OpenCVLoader
import org.opencv.android.Utils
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
        val bitmap = PhotoBitmaps.decode(context.contentResolver, uri, MAX_SIDE) ?: return@withContext null
        val rgba = Mat()
        Utils.bitmapToMat(bitmap, rgba)
        bitmap.recycle()
        val bgr = Mat()
        Imgproc.cvtColor(rgba, bgr, Imgproc.COLOR_RGBA2BGR)
        rgba.release()
        val k = MAX_SIDE.toDouble() / maxOf(bgr.width(), bgr.height())
        if (k < 1) Imgproc.resize(bgr, bgr, Size(), k, k, Imgproc.INTER_AREA)
        bgr
    }

    companion object {
        const val MAX_SIDE = 1920
    }
}

/**
 * Decodes a picked photo the right way up as an 8-bit ARGB bitmap, reduced by a power of two to about [maxSide] px on
 * its long side (a 12–200 MP photo is never held at full size). Null if it can't be read.
 *
 * Android 9+ uses `ImageDecoder`, which reads JPEG, HEIF/HEIC (Samsung's "High efficiency pictures") and AVIF from a
 * content URI and applies the EXIF turn itself. `BitmapFactory` (still the fallback, and all Android 8 has) returned
 * nothing for some of the owner's S26 photos ("Couldn't open the front photo", Dec 2026). HDR photos can decode to
 * 10- or 16-bit pixels, which OpenCV's bitmap converter refuses, so those are copied to 8-bit.
 */
object PhotoBitmaps {
    fun decode(resolver: ContentResolver, uri: Uri, maxSide: Int): Bitmap? {
        val decoded = (if (Build.VERSION.SDK_INT >= 28) withImageDecoder(resolver, uri, maxSide) else null)
            ?: withBitmapFactory(resolver, uri, maxSide)
            ?: return null
        if (decoded.config == Bitmap.Config.ARGB_8888) return decoded
        return decoded.copy(Bitmap.Config.ARGB_8888, false).also { decoded.recycle() }
    }

    /** The power-of-two reduction that keeps the long side at least [maxSide]. */
    fun sampleSize(width: Int, height: Int, maxSide: Int): Int {
        var sample = 1
        while (maxOf(width, height) / (sample * 2) >= maxSide) sample *= 2
        return sample
    }

    @RequiresApi(28)
    private fun withImageDecoder(resolver: ContentResolver, uri: Uri, maxSide: Int): Bitmap? = try {
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(resolver, uri)) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE // readable pixels (a hardware bitmap isn't)
            decoder.setTargetSampleSize(sampleSize(info.size.width, info.size.height, maxSide))
        }
    } catch (e: Exception) {
        Log.w(TAG, "ImageDecoder couldn't read $uri (${resolver.getType(uri)})", e)
        null
    }

    private fun withBitmapFactory(resolver: ContentResolver, uri: Uri, maxSide: Int): Bitmap? = try {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
            Log.w(TAG, "BitmapFactory couldn't read $uri (${resolver.getType(uri)})")
            null
        } else {
            val options = BitmapFactory.Options().apply {
                inSampleSize = sampleSize(bounds.outWidth, bounds.outHeight, maxSide)
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }?.let { bitmap ->
                val turn = resolver.openInputStream(uri)?.use { exifTurn(ExifInterface(it)) } ?: 0
                if (turn == 0) bitmap else {
                    val turned = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, Matrix().apply { postRotate(turn.toFloat()) }, true)
                    if (turned !== bitmap) bitmap.recycle()
                    turned
                }
            }
        }
    } catch (e: Exception) {
        Log.w(TAG, "BitmapFactory couldn't read $uri", e)
        null
    }

    private fun exifTurn(exif: ExifInterface): Int = when (exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
        ExifInterface.ORIENTATION_ROTATE_90 -> 90
        ExifInterface.ORIENTATION_ROTATE_180 -> 180
        ExifInterface.ORIENTATION_ROTATE_270 -> 270
        else -> 0
    }

    private const val TAG = "PhotoBitmaps"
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
    /** [cardId]: started from that card (its card page), so it's linked to it and nothing is read. */
    suspend fun check(front: Uri, back: Uri?, cardId: String? = null): PhotoCheckResult {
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
            // a card that isn't stored on the phone any more: read the photo instead, as without one
            if (cardId == null || !linker.link(id, cardId)) linker.attachReading(id, textReader.read(frontSide.bestWarps.take(1)))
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

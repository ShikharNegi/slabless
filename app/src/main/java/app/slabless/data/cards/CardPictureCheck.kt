package app.slabless.data.cards

import android.content.Context
import android.graphics.Bitmap
import app.slabless.scan.DebugScanLog
import app.slabless.scan.GrayFrame
import app.slabless.scan.PictureMatch
import app.slabless.scan.PictureVerdict
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.opencv.android.OpenCVLoader
import org.opencv.android.Utils
import org.opencv.core.Mat
import org.opencv.imgproc.Imgproc

/** Compares the camera frame a lookup was made from with its candidates' pictures ([PictureMatch]). */
interface PictureCheck {
    /** Null when there's nothing to compare (no frame, too many candidates, pictures didn't load in time). */
    suspend fun check(frame: GrayFrame, matches: List<CardMatch>, closest: Int?): PictureVerdict?

    companion object {
        val NONE = object : PictureCheck {
            override suspend fun check(frame: GrayFrame, matches: List<CardMatch>, closest: Int?): PictureVerdict? = null
        }
    }
}

@Singleton
class CoilPictureCheck @Inject constructor(@ApplicationContext private val context: Context) : PictureCheck {
    private val openCv by lazy { OpenCVLoader.initLocal() }

    override suspend fun check(frame: GrayFrame, matches: List<CardMatch>, closest: Int?): PictureVerdict? {
        if (matches.isEmpty() || matches.size > MAX_CANDIDATES || !openCv) return null
        val started = System.currentTimeMillis()
        // one budget for loading and matching: over it, the lookup goes on as it did without pictures
        val scores = withTimeoutOrNull(BUDGET_MS) { scores(frame, matches) }
        if (scores == null) {
            DebugScanLog.note("picture: over ${BUDGET_MS} ms, skipped")
            return null
        }
        return PictureMatch.decide(matches.map { it.card.id }, scores, closest).also { v ->
            DebugScanLog.note(
                "picture ${System.currentTimeMillis() - started} ms: " +
                    scores.entries.joinToString { (id, s) -> "$id ${s ?: "no picture"}" } +
                    " -> ${v.picked?.let { "picked $it" } ?: if (v.doubtful) "doubtful" else "sorted"}",
            )
        }
    }

    private suspend fun scores(frame: GrayFrame, matches: List<CardMatch>): Map<String, Int?> = coroutineScope {
        // the frame's features while the pictures load
        val frameFeatures = async(Dispatchers.Default) {
            val f = frame.toMat()
            try { PictureMatch.features(f) } finally { f.release() }
        }
        // TCGdex's own picture only: a reprint's stand-in is its original's art and would let the original win
        val pictures = load(matches.mapNotNull { it.card.imageSmallUrl })
        val ff = frameFeatures.await()
        try {
            withContext(Dispatchers.Default) {
                matches.associate { m ->
                    ensureActive()
                    m.card.id to m.card.imageSmallUrl?.let(pictures::get)?.let { score(ff, it) }
                }
            }
        } finally {
            ff.release()
        }
    }

    private fun score(frame: PictureMatch.Features, picture: Bitmap): Int {
        val rgba = Mat()
        Utils.bitmapToMat(picture, rgba)
        val gray = Mat()
        Imgproc.cvtColor(rgba, gray, Imgproc.COLOR_RGBA2GRAY)
        rgba.release()
        val pf = PictureMatch.features(gray)
        gray.release()
        return PictureMatch.inliers(frame, pf).also { pf.release() }
    }

    /** Software bitmaps through Coil (cached on disk, so the Pick grid shows them straight away); a failed one is left out. */
    private suspend fun load(addresses: List<String>): Map<String, Bitmap> = coroutineScope {
        val loader = SingletonImageLoader.get(context)
        addresses.distinct().map { address ->
            async {
                val request = ImageRequest.Builder(context).data(address).allowHardware(false).build()
                (loader.execute(request) as? SuccessResult)?.image?.toBitmap()?.let { address to it }
            }
        }.awaitAll().filterNotNull().toMap()
    }

    private companion object {
        /** A name-only lookup offers up to 100 printings: too many to fetch while the camera waits. */
        const val MAX_CANDIDATES = 40
        const val BUDGET_MS = 2_500L
    }
}

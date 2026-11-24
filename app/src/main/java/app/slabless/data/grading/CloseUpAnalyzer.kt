package app.slabless.data.grading

import app.slabless.grading.CardCorner
import app.slabless.grading.Centering
import app.slabless.grading.CloseUpRegistration
import app.slabless.grading.FlawMap
import app.slabless.grading.FlawMapper
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.opencv.android.OpenCVLoader
import org.opencv.core.Mat

/**
 * Analyses the close-up video of one quarter of a side (detailed check). An interface so the
 * flow can be tested without files or OpenCV.
 */
fun interface CloseUpVideos {
    /**
     * Finds flaws around [quarter]'s corner, using the border widths measured on the side's
     * full-card video for scale. The video is always deleted afterwards. Null when the corner
     * couldn't be lined up in enough frames.
     */
    suspend fun analyze(video: File, quarter: CardCorner, centering: Centering): FlawMap?
}

/**
 * Decodes the close-up at full resolution (4K: the point of a close-up is detail), lines up each
 * frame with the card ([CloseUpRegistration]) and maps flaws over all lined-up frames
 * ([FlawMapper]). Debug builds keep the video and a note of what was found ([DebugVideos]).
 */
@Singleton
class CloseUpAnalyzer @Inject constructor(private val debugVideos: DebugVideos) : CloseUpVideos {
    override suspend fun analyze(video: File, quarter: CardCorner, centering: Centering): FlawMap? = withContext(Dispatchers.Default) {
        val started = System.currentTimeMillis()
        var note = ""
        val flat = ArrayList<Mat>()
        try {
            check(OpenCVLoader.initLocal()) { "Couldn't load OpenCV" }
            val across = if (quarter == CardCorner.TOP_LEFT || quarter == CardCorner.BOTTOM_LEFT) centering.leftMm else centering.rightMm
            val down = if (quarter == CardCorner.TOP_LEFT || quarter == CardCorner.TOP_RIGHT) centering.topMm else centering.bottomMm
            var decoded = 0
            VideoDecoder(video, fps = FPS, maxSide = 3840, maxFrames = MAX_FRAMES).forEach { frame ->
                try {
                    ensureActive()
                    decoded++
                    CloseUpRegistration.flatten(frame, quarter, across, down)?.let { flat += it }
                } finally {
                    frame.release()
                }
            }
            val lined = System.currentTimeMillis()
            val map = if (flat.size >= MIN_FRAMES) FlawMapper.map(flat) else null
            note = "close-up ${quarter.label}: $decoded frames, lined up ${flat.size}\n" +
                "borders used: across %.1f mm, down %.1f mm\n".format(across, down) +
                "time: line-up ${lined - started} ms, flaw map ${System.currentTimeMillis() - lined} ms\n" +
                (map?.let { m ->
                    "unchecked (glare): %.0f%%\n".format(m.uncheckedFraction * 100) +
                        "marks (mm from the corner; x across, y down):\n" +
                        m.marks.joinToString("") { "  %s at %.1f, %.1f: %.1f × %.1f mm, %.2f mm²\n".format(it.kind, it.xMm, it.yMm, it.widthMm, it.heightMm, it.areaMm2) }
                } ?: "not analysed: too few frames lined up\n")
            map
        } catch (e: CancellationException) {
            note = "cancelled\n"
            throw e
        } catch (e: Exception) {
            note = "failed after ${System.currentTimeMillis() - started} ms: $e\n"
            null
        } finally {
            flat.forEach { it.release() }
            debugVideos.keep(video, note)
            video.delete()
        }
    }

    private companion object {
        /** ~16 frames over a 5 s close-up: enough to stack, little enough memory at 4K. */
        const val FPS = 3.2
        const val MAX_FRAMES = 16
        const val MIN_FRAMES = 5
    }
}

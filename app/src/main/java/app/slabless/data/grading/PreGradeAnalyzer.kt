package app.slabless.data.grading

import app.slabless.grading.GlareRemover
import app.slabless.grading.SideAnalysis
import app.slabless.grading.SideAnalyzer
import app.slabless.grading.SurfaceCheck
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.trySendBlocking
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.opencv.android.OpenCVLoader
import org.opencv.core.Mat
import org.opencv.imgcodecs.Imgcodecs

/** Analyses one side's tilt video. An interface so ViewModels can be tested without OpenCV. */
fun interface SideVideoAnalyzer {
    suspend fun analyze(video: File, onProgress: (Float) -> Unit): SideAnalysis
}

@Singleton
class PreGradeAnalyzer @Inject constructor(private val debugVideos: DebugVideos) : SideVideoAnalyzer {

    /**
     * Decodes the video once ([VideoDecoder]) while [WORKERS] threads analyse the frames, so
     * several CPU cores share the work. If the phone's decoder can't handle the video, frames
     * are fetched one by one instead ([VideoFrames], slower). The video is always deleted
     * afterwards (finally), whether analysis succeeds, fails or is cancelled; debug builds
     * first keep a copy for testing, with a note of how long each step took ([DebugVideos]).
     */
    override suspend fun analyze(video: File, onProgress: (Float) -> Unit): SideAnalysis = withContext(Dispatchers.Default) {
        val started = System.currentTimeMillis()
        var note = ""
        var pictures: List<Pair<String, (File) -> Unit>> = emptyList()
        try {
            check(OpenCVLoader.initLocal()) { "Couldn't load OpenCV" }
            val analyzer = SideAnalyzer()
            val frames = Channel<Mat>(capacity = WORKERS)
            var decoder = "MediaCodec"
            coroutineScope {
                launch(Dispatchers.IO) {
                    try {
                        var sent = 0
                        val send: (Mat) -> Unit = { frame ->
                            if (frames.trySendBlocking(frame).isFailure) frame.release() else sent++
                        }
                        try {
                            VideoDecoder(video).forEach(onProgress, send)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            if (sent > 0) {
                                // Failed near the end: analyse what was decoded.
                                decoder = "MediaCodec, stopped after $sent frames (${e.javaClass.simpleName}: ${e.message})"
                            } else {
                                // Hardware decoding doesn't work on this phone/video: the slow, safe way.
                                decoder = "MediaMetadataRetriever (${e.javaClass.simpleName}: ${e.message})"
                                VideoFrames(video).forEach(onProgress) { frame -> send(frame.clone()) }
                            }
                        }
                    } finally {
                        frames.close()
                    }
                }
                repeat(WORKERS) {
                    launch {
                        for (frame in frames) {
                            try {
                                ensureActive() // stop promptly if the user leaves the screen
                                analyzer.offer(frame)
                            } finally {
                                frame.release()
                            }
                        }
                    }
                }
            }
            val result = analyzer.finish()
            note = "decoder: $decoder\nframes: ${result.framesSeen}, with card: ${result.framesWithCard}\n" +
                "total: ${System.currentTimeMillis() - started} ms on $WORKERS threads\n" +
                "centering: ${result.centering}\n" +
                "glare removed: ${GlareRemover.lastReplaced} px from ${GlareRemover.lastFrames} frames " +
                "(fine alignment ok in ${GlareRemover.lastCorrelations.count { it >= 0.8 }} of ${GlareRemover.lastCorrelations.size})\n" +
                "finish: line-up ${analyzer.alignMillis} ms, glare fill ${analyzer.fillMillis} ms, surface ${analyzer.surfaceMillis} ms (${SurfaceCheck.lastTimes.trim()})\n" +
                "surface: ${result.surface?.let { s ->
                    "${s.framesChecked} frames, ${"%.0f".format(100.0 * s.unchecked.count { !it } / s.unchecked.size)}% checked, " +
                        "strongest %.1f, ${s.marks.size} possible marks".format(SurfaceCheck.lastPeak) +
                        s.marks.joinToString("") { m -> "\n  at %.1f, %.1f mm, %.1f mm long, %.0f°, score %.1f, in %d frames".format(m.xMm, m.yMm, m.lengthMm, m.angleDeg, m.score, m.frames) }
                } ?: "not run"}\n" +
                "outline corrected (edge ≥1 mm off) in ${analyzer.refined} frames\n" +
                "outline check: ${result.outline?.let { o ->
                    "${o.agreeing} of ${o.compared} views agree${if (o.unreliable) " (UNRELIABLE: centering not counted)" else ""}, " +
                        "offsets mm: " + o.offsetsMm.joinToString(" ") { d -> d?.let { "%.1f".format(it) } ?: "-" }
                } ?: "not run"}\n" +
                "per frame (L R T B mm, views left out by the outline check not listed):\n" +
                result.centeringSamples.joinToString("") { "  %.1f %.1f %.1f %.1f (%.2f)\n".format(it.leftMm, it.rightMm, it.topMm, it.bottomMm, it.confidence) }
            // debug builds only (DebugVideos does nothing in release): the views centering was read from
            pictures = result.bestWarps.take(3).mapIndexed { i, w -> "w$i.jpg" to { f: File -> Imgcodecs.imwrite(f.absolutePath, w); Unit } }
            result
        } catch (e: Throwable) {
            note = "failed after ${System.currentTimeMillis() - started} ms: $e\n"
            throw e
        } finally {
            val motion = RecordingFiles.motionFile(video)
            if (motion.exists()) runCatching {
                val kinds = motion.useLines { l -> l.groupingBy { it.take(2) }.eachCount() }
                note += "motion log: ${kinds["r,"] ?: 0} rotation and ${kinds["g,"] ?: 0} gyroscope readings (${motion.name})\n"
            }
            debugVideos.keep(video, note, pictures)
            video.delete()
            motion.delete()
        }
    }

    private companion object {
        /** Analysis threads; the decoder runs on its own thread (mostly in hardware). */
        const val WORKERS = 3
    }
}

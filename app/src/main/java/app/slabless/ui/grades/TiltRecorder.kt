package app.slabless.ui.grades

import android.content.Context
import android.util.Size
import androidx.camera.compose.CameraXViewfinder
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.DynamicRange
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.core.SurfaceRequest
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.video.FallbackStrategy
import androidx.camera.video.FileOutputOptions
import androidx.camera.video.Quality
import androidx.camera.video.QualitySelector
import androidx.camera.video.Recorder
import androidx.camera.video.VideoCapture
import androidx.camera.video.VideoRecordEvent
import app.slabless.data.grading.MotionLog
import app.slabless.data.grading.RecordingFiles
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import app.slabless.data.grading.DebugVideos
import java.io.File
import java.util.concurrent.Executors
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine

/**
 * Records the tilt video with CameraX. Video only (no audio track), so no microphone
 * permission is needed. Bound to the screen's lifecycle by [TiltCameraPreview].
 */
class TiltRecorder {
    internal var videoCapture: VideoCapture<Recorder>? = null
    internal var camera: Camera? = null

    /** Live check of what has been captured; only used if [liveCoverage]. */
    val analyzer = LiveCoverageAnalyzer()

    /**
     * Whether the phone could run the analysis stream next to preview and recording. If not,
     * recordings fall back to a fixed length. Compose state, so the screen's instructions update
     * once the camera has started (assumed true until then: most phones can).
     */
    var liveCoverage: Boolean by mutableStateOf(true)
        internal set

    val ready: Boolean get() = videoCapture != null

    /**
     * Zooms in by [ratio] (clamped to what the camera supports). Phones with a telephoto lens
     * switch to it on their own; others crop their high-resolution sensor.
     */
    fun setZoom(ratio: Float) {
        val camera = camera ?: return
        val state = camera.cameraInfo.zoomState.value
        val clamped = if (state == null) ratio else ratio.coerceIn(state.minZoomRatio, state.maxZoomRatio)
        camera.cameraControl.setZoomRatio(clamped)
    }

    fun setTorch(on: Boolean) {
        camera?.takeIf { it.cameraInfo.hasFlashUnit() }?.cameraControl?.enableTorch(on)
    }

    /**
     * Records into [file] until [shouldStop] says so or [durationMs] has passed, calling [onTick]
     * with the milliseconds left. Returns true when the file was written successfully.
     */
    suspend fun record(
        context: Context,
        file: File,
        durationMs: Long,
        shouldStop: () -> Boolean = { false },
        /** Also log the phone's rotation to `<file>_motion.csv` ([MotionLog]); debug builds, full-card videos. */
        logMotion: Boolean = false,
        onTick: (Long) -> Unit,
    ): Boolean {
        val capture = videoCapture ?: return false
        val finished = CompletableDeferred<Boolean>()
        val motion = if (logMotion) MotionLog(context).also { it.start() } else null
        val recording = capture.output
            .prepareRecording(context, FileOutputOptions.Builder(file).build())
            .start(ContextCompat.getMainExecutor(context)) { event ->
                if (event is VideoRecordEvent.Start) motion?.markVideoStart()
                if (event is VideoRecordEvent.Finalize) finished.complete(!event.hasError())
            }
        try {
            val start = System.currentTimeMillis()
            while (true) {
                val left = durationMs - (System.currentTimeMillis() - start)
                if (left <= 0 || shouldStop()) break
                onTick(left)
                delay(100)
            }
        } finally {
            recording.stop()
        }
        val ok = finished.await()
        motion?.stopTo(if (ok) RecordingFiles.motionFile(file) else null)
        return ok
    }
}

/**
 * Camera preview + video recording, plus the live-check stream when [liveCheck] is on. Close-ups
 * don't use the live check. With it, a phone may only manage the video at a lower resolution: if
 * that is below 1080p on a phone that can record 1080p or 4K, the live check is dropped and the
 * recording runs for a fixed time instead. Changing [liveCheck] re-binds the camera (a short blink).
 */
/** Zoom for quarter close-ups. */
const val CLOSEUP_ZOOM = 2f

/** Bitrate asked for when recording for analysis (the phone's usual 4K is ~60 Mbit/s); the encoder may cap it. */
const val ANALYSIS_BITRATE = 150_000_000

@Composable
fun TiltCameraPreview(
    recorder: TiltRecorder,
    torchOn: Boolean,
    modifier: Modifier = Modifier,
    liveCheck: Boolean = true,
    /**
     * Record for analysis (debug-build experiment): video stabilisation off, since it warps each frame a little
     * to cancel hand shake (the card's shape is worked out from how the print moves), and [ANALYSIS_BITRATE],
     * as compression smooths the fine surface detail scratches and dents show in. The video only lives a few
     * seconds, so its size doesn't matter.
     */
    forAnalysis: Boolean = false,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var surfaceRequest by remember { mutableStateOf<SurfaceRequest?>(null) }

    LaunchedEffect(lifecycleOwner, liveCheck, forAnalysis) {
        val provider = suspendCancellableCoroutine { cont ->
            val future = ProcessCameraProvider.getInstance(context)
            future.addListener({ runCatching { future.get() }.fold(cont::resume, cont::resumeWithException) }, ContextCompat.getMainExecutor(context))
        }
        val preview = Preview.Builder().build().apply { setSurfaceProvider { surfaceRequest = it } }
        // 4K where the phone can record it, else 1080p: more pixels per mm of card means
        // sharper result pictures and, later, finer surface and corner checks. The video
        // only lives for a few seconds in the cache, so its size doesn't matter.
        val videoRecorder = Recorder.Builder()
            .setQualitySelector(
                QualitySelector.fromOrderedList(listOf(Quality.UHD, Quality.FHD, Quality.HD), FallbackStrategy.lowerQualityOrHigherThan(Quality.HD)),
            )
            .apply { if (forAnalysis) setTargetVideoEncodingBitRate(ANALYSIS_BITRATE) }
            .build()
        val capture = VideoCapture.Builder(videoRecorder)
            .apply { if (forAnalysis) setVideoStabilizationEnabled(false) }
            .build()
        // A small extra stream for the live check. Android cameras run only certain combinations
        // of streams at once: with a 1280x720 analysis stream, CameraX quietly lowered the video
        // to 720p even on high-end phones. 640x480 is plenty for finding the card's outline.
        val analysis = ImageAnalysis.Builder()
            .setResolutionSelector(
                ResolutionSelector.Builder()
                    .setResolutionStrategy(ResolutionStrategy(Size(640, 480), ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER))
                    .build(),
            )
            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
            .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
            .build()
        val executor = Executors.newSingleThreadExecutor()
        analysis.setAnalyzer(executor, recorder.analyzer)
        try {
            provider.unbindAll()
            fun withoutLiveCheck(): Camera {
                provider.unbindAll()
                recorder.liveCoverage = false
                return provider.bindToLifecycle(lifecycleOwner, CameraSelector.DEFAULT_BACK_CAMERA, preview, capture)
            }
            var setup: String
            recorder.camera = try {
                if (liveCheck) {
                    val camera = provider.bindToLifecycle(lifecycleOwner, CameraSelector.DEFAULT_BACK_CAMERA, preview, capture, analysis)
                    recorder.liveCoverage = true
                    val video = capture.resolutionInfo?.resolution
                    val canRecord = Recorder.getVideoCapabilities(camera.cameraInfo).getSupportedQualities(DynamicRange.SDR)
                    val best = when {
                        Quality.UHD in canRecord -> 2160
                        Quality.FHD in canRecord -> 1080
                        else -> 0
                    }
                    setup = "live check on, video ${video?.let { "${it.width}x${it.height}" } ?: "?"}, analysis ${analysis.resolutionInfo?.resolution ?: "?"}, phone records up to ${best}p"
                    // Sharpness matters more than the automatic stop: if the phone could record
                    // 1080p or better but the live check pushes the video below that, drop it
                    // (recordings then run for a fixed time, with Stop).
                    if (video != null && minOf(video.width, video.height) < 1080 && best >= 1080) {
                        setup += "; below 1080p, so live check turned off"
                        withoutLiveCheck()
                    } else {
                        camera
                    }
                } else {
                    setup = "close-up (no live check)"
                    provider.bindToLifecycle(lifecycleOwner, CameraSelector.DEFAULT_BACK_CAMERA, preview, capture)
                }
            } catch (e: IllegalArgumentException) {
                setup = "live check not supported on this phone"
                withoutLiveCheck()
            }
            if (!recorder.liveCoverage || !liveCheck) {
                capture.resolutionInfo?.resolution?.let { setup += ", video ${it.width}x${it.height}" }
            }
            setup += if (forAnalysis) {
                val canStabilise = recorder.camera?.let { Recorder.getVideoCapabilities(it.cameraInfo).isStabilizationSupported } ?: false
                "; for analysis: stabilisation off (phone ${if (canStabilise) "can" else "can't"} stabilise), bitrate asked ${ANALYSIS_BITRATE / 1_000_000} Mbit/s"
            } else {
                "; phone's usual video (stabilisation and bitrate as the phone chooses)"
            }
            DebugVideos.cameraSetup = setup
            recorder.videoCapture = capture
            recorder.setTorch(torchOn)
            awaitCancellation()
        } finally {
            recorder.videoCapture = null
            recorder.camera = null
            provider.unbindAll()
            analysis.clearAnalyzer()
            executor.shutdown()
        }
    }
    LaunchedEffect(torchOn, recorder.camera) { recorder.setTorch(torchOn) }
    // Close-ups zoom in instead of asking the user to move closer: phone cameras can't focus
    // closer than about 10 cm, so at the usual distance a 2x zoom fills the frame with one
    // quarter of the card and stays sharp.
    LaunchedEffect(liveCheck, recorder.camera) { recorder.setZoom(if (liveCheck) 1f else CLOSEUP_ZOOM) }

    surfaceRequest?.let { CameraXViewfinder(surfaceRequest = it, modifier = modifier) }
}


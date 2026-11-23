package app.slabless.ui.grades

import android.content.Context
import androidx.camera.compose.CameraXViewfinder
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.Preview
import androidx.camera.core.SurfaceRequest
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.video.FallbackStrategy
import androidx.camera.video.FileOutputOptions
import androidx.camera.video.Quality
import androidx.camera.video.QualitySelector
import androidx.camera.video.Recorder
import androidx.camera.video.VideoCapture
import androidx.camera.video.VideoRecordEvent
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
import java.io.File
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

    val ready: Boolean get() = videoCapture != null

    fun setTorch(on: Boolean) {
        camera?.takeIf { it.cameraInfo.hasFlashUnit() }?.cameraControl?.enableTorch(on)
    }

    /**
     * Records [durationMs] into [file], calling [onTick] with the milliseconds left.
     * Returns true when the file was written successfully.
     */
    suspend fun record(context: Context, file: File, durationMs: Long, onTick: (Long) -> Unit): Boolean {
        val capture = videoCapture ?: return false
        val finished = CompletableDeferred<Boolean>()
        val recording = capture.output
            .prepareRecording(context, FileOutputOptions.Builder(file).build())
            .start(ContextCompat.getMainExecutor(context)) { event ->
                if (event is VideoRecordEvent.Finalize) finished.complete(!event.hasError())
            }
        try {
            val start = System.currentTimeMillis()
            while (true) {
                val left = durationMs - (System.currentTimeMillis() - start)
                if (left <= 0) break
                onTick(left)
                delay(100)
            }
        } finally {
            recording.stop()
        }
        return finished.await()
    }
}

@Composable
fun TiltCameraPreview(recorder: TiltRecorder, torchOn: Boolean, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var surfaceRequest by remember { mutableStateOf<SurfaceRequest?>(null) }

    LaunchedEffect(lifecycleOwner) {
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
            .build()
        val capture = VideoCapture.withOutput(videoRecorder)
        try {
            provider.unbindAll()
            recorder.camera = provider.bindToLifecycle(lifecycleOwner, CameraSelector.DEFAULT_BACK_CAMERA, preview, capture)
            recorder.videoCapture = capture
            recorder.setTorch(torchOn)
            awaitCancellation()
        } finally {
            recorder.videoCapture = null
            recorder.camera = null
            provider.unbindAll()
        }
    }
    LaunchedEffect(torchOn, recorder.camera) { recorder.setTorch(torchOn) }

    surfaceRequest?.let { CameraXViewfinder(surfaceRequest = it, modifier = modifier) }
}


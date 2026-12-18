package app.slabless.ui.scan

import android.util.Size
import androidx.camera.compose.CameraXViewfinder
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.core.SurfaceRequest
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import app.slabless.scan.CardTextAnalyzer
import app.slabless.scan.GrayFrame
import app.slabless.scan.ScanReading
import app.slabless.scan.TextLine
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.japanese.JapaneseTextRecognizerOptions
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import java.util.concurrent.Executors
import com.google.common.util.concurrent.ListenableFuture
import java.util.concurrent.Executor
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.suspendCancellableCoroutine
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue

/**
 * Live back-camera preview that feeds every analysed frame to [onReading].
 *
 * CameraX binds to the screen's lifecycle: the camera turns off automatically when the
 * app goes to the background and back on when it returns. Everything is released when
 * this composable leaves the screen.
 */
@Composable
fun CardCamera(
    onReading: (ScanReading) -> Unit,
    torchOn: Boolean,
    modifier: Modifier = Modifier,
    /** Every line read in a frame (called before [onReading]). */
    onLines: (List<TextLine>) -> Unit = {},
    /** The latest frame that read any text, in grey (called before [onReading]). */
    onPicture: (GrayFrame) -> Unit = {},
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val currentOnReading by rememberUpdatedState(onReading)
    val currentOnLines by rememberUpdatedState(onLines)
    val currentOnPicture by rememberUpdatedState(onPicture)
    var surfaceRequest by remember { mutableStateOf<SurfaceRequest?>(null) }
    var camera by remember { mutableStateOf<Camera?>(null) }

    LaunchedEffect(lifecycleOwner) {
        val provider = ProcessCameraProvider.getInstance(context).await(ContextCompat.getMainExecutor(context))
        val preview = Preview.Builder().build().apply { setSurfaceProvider { surfaceRequest = it } }
        val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        // Japanese cards: kana can't be read by the Latin reader (CardTextAnalyzer decides which frame goes where)
        val japanese = TextRecognition.getClient(JapaneseTextRecognizerOptions.Builder().build())
        val executor = Executors.newSingleThreadExecutor()
        val analysis = ImageAnalysis.Builder()
            // Small print needs a decent resolution; 720p keeps OCR fast enough.
            .setResolutionSelector(
                ResolutionSelector.Builder()
                    .setResolutionStrategy(
                        ResolutionStrategy(Size(1280, 720), ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER),
                    )
                    .build(),
            )
            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
            .build()
            .apply { setAnalyzer(executor, CardTextAnalyzer(recognizer, japanese, onReading = { currentOnReading(it) }, onLines = { currentOnLines(it) }, onPicture = { currentOnPicture(it) })) }
        try {
            provider.unbindAll()
            camera = provider.bindToLifecycle(lifecycleOwner, CameraSelector.DEFAULT_BACK_CAMERA, preview, analysis)
            awaitCancellation()
        } finally {
            provider.unbindAll()
            recognizer.close()
            japanese.close()
            executor.shutdown()
            camera = null
        }
    }

    LaunchedEffect(camera, torchOn) {
        camera?.takeIf { it.cameraInfo.hasFlashUnit() }?.cameraControl?.enableTorch(torchOn)
    }

    surfaceRequest?.let { CameraXViewfinder(surfaceRequest = it, modifier = modifier) }
}

/** Suspends until a Guava future (CameraX's async API) completes. */
private suspend fun <T> ListenableFuture<T>.await(executor: Executor): T = suspendCancellableCoroutine { cont ->
    addListener({
        runCatching { get() }.fold(cont::resume, cont::resumeWithException)
    }, executor)
    cont.invokeOnCancellation { cancel(false) }
}

package app.slabless.ui.grades

import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import app.slabless.grading.CardDetector
import app.slabless.grading.Coverage
import app.slabless.grading.CoverageTracker
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.opencv.android.OpenCVLoader
import org.opencv.core.Core
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc

/**
 * Looks at the camera's small analysis stream while the tilt video records, and tracks what
 * has been captured ([CoverageTracker]) so recording can stop as soon as it has everything.
 * CameraX calls [analyze] on a background thread with the latest frame only (older frames are
 * dropped while one is being analysed), so a slow phone simply checks fewer frames.
 */
class LiveCoverageAnalyzer(private val maxSide: Int = 960) : ImageAnalysis.Analyzer {

    private val _coverage = MutableStateFlow(Coverage.EMPTY)
    val coverage: StateFlow<Coverage> = _coverage.asStateFlow()

    @Volatile private var tracker: CoverageTracker? = null
    private val openCvReady by lazy { OpenCVLoader.initLocal() }

    /** Starts a fresh count for a new recording. */
    fun start() {
        _coverage.value = Coverage.EMPTY
        tracker = CoverageTracker()
    }

    fun stop() {
        tracker = null
    }

    override fun analyze(image: ImageProxy) {
        image.use {
            val t = tracker ?: return
            if (!openCvReady) return
            val bgr = toBgr(image)
            try {
                val coverage = t.add(CardDetector.detectScored(bgr))
                if (tracker === t) _coverage.value = coverage
            } finally {
                bgr.release()
            }
        }
    }

    /** RGBA frame → upright BGR Mat, at most [maxSide] px. */
    private fun toBgr(image: ImageProxy): Mat {
        val plane = image.planes[0]
        val buffer = plane.buffer
        val w = image.width
        val h = image.height
        val rgba = Mat(h, w, CvType.CV_8UC4)
        val bgr = Mat()
        try {
            if (plane.rowStride == w * 4) {
                val bytes = ByteArray(w * h * 4)
                buffer.rewind()
                buffer.get(bytes)
                rgba.put(0, 0, bytes)
            } else {
                val row = ByteArray(w * 4)
                for (y in 0 until h) {
                    buffer.position(y * plane.rowStride)
                    buffer.get(row)
                    rgba.put(y, 0, row)
                }
            }
            Imgproc.cvtColor(rgba, bgr, Imgproc.COLOR_RGBA2BGR)
            when (image.imageInfo.rotationDegrees) {
                90 -> Core.rotate(bgr, bgr, Core.ROTATE_90_CLOCKWISE)
                180 -> Core.rotate(bgr, bgr, Core.ROTATE_180)
                270 -> Core.rotate(bgr, bgr, Core.ROTATE_90_COUNTERCLOCKWISE)
            }
            val longest = maxOf(bgr.width(), bgr.height())
            if (longest > maxSide) {
                val f = maxSide.toDouble() / longest
                Imgproc.resize(bgr, bgr, Size(bgr.width() * f, bgr.height() * f), 0.0, 0.0, Imgproc.INTER_AREA)
            }
            return bgr
        } finally {
            rgba.release()
        }
    }
}

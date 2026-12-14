package app.slabless.scan

import app.slabless.grading.OpenCvTestSupport
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.opencv.core.Core
import org.opencv.core.Mat
import org.opencv.core.Size
import org.opencv.imgcodecs.Imgcodecs
import org.opencv.imgproc.Imgproc

/**
 * Runs the stamp check on real scan frames against their original's picture, to check this port gives the PC test's
 * numbers (docs/ideas/ml-card-finder.md section 15), once as saved and once through the camera's half-size colour
 * planes ([GrayFrame.toBgr]). Runs only when asked:
 *   SLABLESS_STAMP_PAIRS = "frame.jpg|original.png;..."  (frames and pictures stay off the repo: card artwork)
 */
class StampCheckBenchmark {
    @Test
    fun run() {
        val spec = System.getenv("SLABLESS_STAMP_PAIRS")
        assumeTrue(spec != null)
        OpenCvTestSupport.load()
        for (pair in spec!!.split(";").filter { it.isNotBlank() }) {
            val (framePath, picturePath) = pair.split("|")
            val frame = Imgcodecs.imread(framePath)
            val picture = Imgcodecs.imread(picturePath)
            val gray = Mat().also { Imgproc.cvtColor(frame, it, Imgproc.COLOR_BGR2GRAY) }
            val t0 = System.nanoTime()
            val features = PictureMatch.features(gray)
            val t1 = System.nanoTime()
            val saved = StampCheck.check(frame, features, picture)
            val t2 = System.nanoTime()
            val camera = asCamera(frame).toBgr()!!.let { StampCheck.check(it, features, picture).also { _ -> it.release() } }
            println(
                "STAMP ${framePath.substringAfterLast('/')} ${picturePath.substringAfterLast('/')} saved: $saved ${saved?.stamp} " +
                    "| camera: $camera ${camera?.stamp} (frame ${(t1 - t0) / 1_000_000} ms, check ${(t2 - t1) / 1_000_000} ms)",
            )
        }
    }

    /** The frame as the camera hands it over: Y at full size, Cb/Cr at half size each way. */
    private fun asCamera(bgr: Mat): GrayFrame {
        val ycrcb = Mat().also { Imgproc.cvtColor(bgr, it, Imgproc.COLOR_BGR2YCrCb) }
        val planes = ArrayList<Mat>().also { Core.split(ycrcb, it) }
        fun bytes(m: Mat) = ByteArray(m.rows() * m.cols()).also { m.get(0, 0, it) }
        val half = Size(((bgr.cols() + 1) / 2).toDouble(), ((bgr.rows() + 1) / 2).toDouble())
        fun halfOf(m: Mat) = Mat().also { Imgproc.resize(m, it, half, 0.0, 0.0, Imgproc.INTER_AREA) }
        return GrayFrame(bgr.cols(), bgr.rows(), bytes(planes[0]), u = bytes(halfOf(planes[2])), v = bytes(halfOf(planes[1])))
    }
}

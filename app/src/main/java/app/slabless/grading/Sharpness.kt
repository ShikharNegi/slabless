package app.slabless.grading

import org.opencv.core.Core
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.MatOfDouble
import org.opencv.imgproc.Imgproc

/**
 * Focus measure: variance of the Laplacian. Sharp images have strong, varied edges (high
 * variance); blurred or motion-smeared frames score low.
 */
object Sharpness {
    fun score(gray: Mat): Double {
        val lap = Mat()
        val mean = MatOfDouble()
        val std = MatOfDouble()
        try {
            Imgproc.Laplacian(gray, lap, CvType.CV_64F)
            Core.meanStdDev(lap, mean, std)
            val sd = std.toArray().first()
            return sd * sd
        } finally {
            lap.release(); mean.release(); std.release()
        }
    }
}

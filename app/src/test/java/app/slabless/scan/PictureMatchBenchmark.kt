package app.slabless.scan

import app.slabless.grading.OpenCvTestSupport
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.opencv.imgcodecs.Imgcodecs

/**
 * Scores real scan frames against card pictures, to check this port gives the numbers the PC test did
 * (docs/ideas/ml-card-finder.md section 14). Runs only when asked:
 *   SLABLESS_PICTURE_PAIRS = "frame.jpg|picture.png;..."  (pictures and frames stay off the repo: card artwork)
 */
class PictureMatchBenchmark {
    @Test
    fun run() {
        val spec = System.getenv("SLABLESS_PICTURE_PAIRS")
        assumeTrue(spec != null)
        OpenCvTestSupport.load()
        for (pair in spec!!.split(";").filter { it.isNotBlank() }) {
            val (frame, picture) = pair.split("|")
            val t0 = System.nanoTime()
            val f = PictureMatch.features(Imgcodecs.imread(frame, Imgcodecs.IMREAD_GRAYSCALE))
            val t1 = System.nanoTime()
            val p = PictureMatch.features(Imgcodecs.imread(picture, Imgcodecs.IMREAD_GRAYSCALE))
            val n = PictureMatch.inliers(f, p)
            val t2 = System.nanoTime()
            println("PICTURE ${frame.substringAfterLast('/')} ${picture.substringAfterLast('/')} $n (frame ${(t1 - t0) / 1_000_000} ms, picture ${(t2 - t1) / 1_000_000} ms)")
        }
    }
}

package app.slabless.grading

import org.opencv.core.Mat
import org.opencv.core.MatOfPoint2f
import org.opencv.core.Point
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc

/** Perspective-corrects the card to a flat, upright 630×880 image (10 px per mm). */
object CardWarper {
    fun warp(bgr: Mat, quad: CardQuad): Mat {
        val w = CardGeometry.WIDTH_PX.toDouble()
        val h = CardGeometry.HEIGHT_PX.toDouble()
        val src = MatOfPoint2f(quad.tl, quad.tr, quad.br, quad.bl)
        val dst = MatOfPoint2f(Point(0.0, 0.0), Point(w, 0.0), Point(w, h), Point(0.0, h))
        val transform = Imgproc.getPerspectiveTransform(src, dst)
        val out = Mat()
        try {
            Imgproc.warpPerspective(bgr, out, transform, Size(w, h), Imgproc.INTER_LINEAR)
            return out
        } finally {
            src.release(); dst.release(); transform.release()
        }
    }
}

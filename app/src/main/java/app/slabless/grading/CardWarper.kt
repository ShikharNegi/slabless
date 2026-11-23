package app.slabless.grading

import org.opencv.core.Mat
import org.opencv.core.MatOfPoint2f
import org.opencv.core.Point
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc

/**
 * Perspective-corrects the card to a flat, upright 630×880 image (10 px per mm), with
 * [margin] px of its surroundings on every side (see [CardGeometry.MARGIN_PX]).
 */
object CardWarper {
    fun warp(bgr: Mat, quad: CardQuad, margin: Int = 0): Mat {
        val w = CardGeometry.WIDTH_PX.toDouble()
        val h = CardGeometry.HEIGHT_PX.toDouble()
        val m = margin.toDouble()
        val src = MatOfPoint2f(quad.tl, quad.tr, quad.br, quad.bl)
        val dst = MatOfPoint2f(Point(m, m), Point(m + w, m), Point(m + w, m + h), Point(m, m + h))
        val transform = Imgproc.getPerspectiveTransform(src, dst)
        val out = Mat()
        try {
            Imgproc.warpPerspective(bgr, out, transform, Size(w + 2 * m, h + 2 * m), Imgproc.INTER_LINEAR)
            return out
        } finally {
            src.release(); dst.release(); transform.release()
        }
    }

    /** The card itself inside a framed warp (a view sharing its pixels; release the parent). */
    fun cardArea(framed: Mat, margin: Int = CardGeometry.MARGIN_PX): Mat =
        framed.submat(margin, margin + CardGeometry.HEIGHT_PX, margin, margin + CardGeometry.WIDTH_PX)
}

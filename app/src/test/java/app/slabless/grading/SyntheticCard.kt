package app.slabless.grading

import org.opencv.core.Core
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.MatOfPoint
import org.opencv.core.MatOfPoint2f
import org.opencv.core.Point
import org.opencv.core.Scalar
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc

/** Loads the desktop OpenCV natives once per JVM. */
object OpenCvTestSupport {
    private val loaded by lazy { nu.pattern.OpenCV.loadLocally(); true }
    fun load() = check(loaded)
}

/**
 * Draws test cards: a flat card with known border widths (mm), then the same card placed on a
 * dark, slightly noisy table at an angle with perspective, like a phone photo.
 */
object SyntheticCard {

    data class Borders(val left: Double, val right: Double, val top: Double, val bottom: Double)

    /** Flat card at 10 px/mm: yellow border, a thin light frame line, then textured artwork. */
    fun flat(borders: Borders, border: Scalar = Scalar(40.0, 200.0, 240.0)): Mat {
        val w = CardGeometry.WIDTH_PX
        val h = CardGeometry.HEIGHT_PX
        val card = Mat(h, w, CvType.CV_8UC3, border)
        val x0 = (borders.left * 10).toInt()
        val y0 = (borders.top * 10).toInt()
        val x1 = w - (borders.right * 10).toInt()
        val y1 = h - (borders.bottom * 10).toInt()
        // Artwork: dark-ish texture so it clearly differs from the yellow border.
        val art = Mat(y1 - y0, x1 - x0, CvType.CV_8UC3)
        Core.randu(art, 0.0, 70.0)
        Core.add(art, Scalar(20.0, 40.0, 60.0), art)
        Imgproc.GaussianBlur(art, art, Size(5.0, 5.0), 0.0)
        art.copyTo(card.submat(y0, y1, x0, x1))
        art.release()
        // Inner frame line, drawn inside the artwork area (a thickness-3 line spans ±2 px).
        Imgproc.rectangle(card, Point(x0 + 2.0, y0 + 2.0), Point(x1 - 3.0, y1 - 3.0), Scalar(200.0, 200.0, 200.0), 3)
        return card
    }

    /**
     * A modern foil card: a textured silver border, a cream face with a name bar of "text",
     * an art window starting ~11 mm from the top, and a text box. The art window is a much
     * stronger rectangle than the card's own edge.
     */
    fun foil(borders: Borders): Mat {
        val w = CardGeometry.WIDTH_PX
        val h = CardGeometry.HEIGHT_PX
        val card = Mat(h, w, CvType.CV_8UC3)
        Core.randu(card, 0.0, 90.0)
        Imgproc.GaussianBlur(card, card, Size(3.0, 3.0), 0.0)
        Core.add(card, Scalar(120.0, 125.0, 130.0), card) // sparkly silver foil
        val x0 = (borders.left * 10).toInt()
        val y0 = (borders.top * 10).toInt()
        val x1 = w - (borders.right * 10).toInt()
        val y1 = h - (borders.bottom * 10).toInt()
        card.submat(y0, y1, x0, x1).setTo(Scalar(205.0, 220.0, 232.0)) // cream face
        val rng = java.util.Random(3)
        fun words(top: Int, bottom: Int, size: Int) {
            var y = top
            while (y + size <= bottom) {
                var x = x0 + 25
                while (x < x1 - 60) {
                    val len = 20 + rng.nextInt(60)
                    Imgproc.rectangle(card, Point(x.toDouble(), y.toDouble()), Point(minOf(x + len, x1 - 25).toDouble(), (y + size).toDouble()), Scalar(50.0, 50.0, 60.0), -1)
                    x += len + 12
                }
                y += size + 10
            }
        }
        words(y0 + 20, y0 + 60, 32) // name and HP
        val artTop = y0 + 80
        val artBottom = artTop + 380
        val art = Mat(artBottom - artTop, x1 - x0 - 50, CvType.CV_8UC3)
        Core.randu(art, 0.0, 120.0)
        Core.add(art, Scalar(30.0, 90.0, 40.0), art)
        Imgproc.GaussianBlur(art, art, Size(7.0, 7.0), 0.0)
        art.copyTo(card.submat(artTop, artBottom, x0 + 25, x1 - 25))
        art.release()
        Imgproc.rectangle(card, Point(x0 + 25.0, artTop.toDouble()), Point(x1 - 25.0, artBottom.toDouble()), Scalar(60.0, 60.0, 70.0), 4)
        words(artBottom + 40, y1 - 60, 14) // attack text
        return card
    }

    /**
     * A card back: a dark blue border (about as dark as a dark playmat in black-and-white,
     * different only in colour) around a much lighter blue swirl.
     */
    fun back(borders: Borders): Mat {
        val w = CardGeometry.WIDTH_PX
        val h = CardGeometry.HEIGHT_PX
        val card = Mat(h, w, CvType.CV_8UC3, Scalar(150.0, 45.0, 20.0))
        val noise = Mat(h, w, CvType.CV_8UC3)
        Core.randu(noise, 0.0, 12.0)
        Core.add(card, noise, card)
        noise.release()
        val x0 = (borders.left * 10).toInt()
        val y0 = (borders.top * 10).toInt()
        val x1 = w - (borders.right * 10).toInt()
        val y1 = h - (borders.bottom * 10).toInt()
        val inner = Mat(y1 - y0, x1 - x0, CvType.CV_8UC3)
        Core.randu(inner, 0.0, 70.0)
        Core.add(inner, Scalar(190.0, 130.0, 80.0), inner)
        Imgproc.GaussianBlur(inner, inner, Size(9.0, 9.0), 0.0)
        inner.copyTo(card.submat(y0, y1, x0, x1))
        inner.release()
        return card
    }

    /** Places [flat] onto a 1600×1200 dark background at the given corner positions. */
    fun photo(flat: Mat, corners: List<Point> = defaultCorners, blur: Double = 0.0, patterned: Boolean = false, hexMat: Boolean = false): Mat {
        val bg = Mat(1200, 1600, CvType.CV_8UC3)
        Core.randu(bg, 0.0, 20.0)
        Core.add(bg, Scalar(25.0, 25.0, 30.0), bg)
        if (patterned) drawPlaymat(bg)
        if (hexMat) drawHexMat(bg)
        val src = MatOfPoint2f(
            Point(0.0, 0.0), Point(flat.width().toDouble(), 0.0),
            Point(flat.width().toDouble(), flat.height().toDouble()), Point(0.0, flat.height().toDouble()),
        )
        val dst = MatOfPoint2f(*corners.toTypedArray())
        val t = Imgproc.getPerspectiveTransform(src, dst)
        val warped = Mat()
        Imgproc.warpPerspective(flat, warped, t, bg.size())
        val mask = Mat.zeros(bg.size(), CvType.CV_8UC1)
        Imgproc.fillConvexPoly(mask, MatOfPoint(*corners.map { Point(it.x, it.y) }.toTypedArray()), Scalar(255.0))
        warped.copyTo(bg, mask)
        if (blur > 0) Imgproc.GaussianBlur(bg, bg, Size(0.0, 0.0), blur)
        listOf(src, dst, t, warped, mask).forEach { it.release() }
        return bg
    }

    /**
     * A busy playmat: staggered rows of teal and purple rounded dashes, the kind of pattern
     * that produces many edges right up to the card.
     */
    private fun drawPlaymat(bg: Mat) {
        val colors = listOf(Scalar(170.0, 160.0, 60.0), Scalar(150.0, 70.0, 120.0), Scalar(120.0, 140.0, 70.0))
        var row = 0
        var y = 10
        while (y < bg.height()) {
            var x = if (row % 2 == 0) 8 else 28
            while (x < bg.width()) {
                Imgproc.ellipse(bg, Point(x.toDouble(), y.toDouble()), Size(14.0, 7.0), -25.0, 0.0, 360.0, colors[(row + x / 40) % colors.size], -1)
                x += 40
            }
            y += 22
            row++
        }
    }

    /**
     * Soft glare spots (like the torch on a foil border) centred on [spots]: the picture fades
     * to white there, so any edge under a spot disappears without creating new straight edges.
     */
    fun glare(photo: Mat, spots: List<Point>, radius: Size) {
        val mask = Mat.zeros(photo.size(), CvType.CV_32FC1)
        spots.forEach { Imgproc.ellipse(mask, it, radius, 0.0, 0.0, 360.0, Scalar(1.0), -1) }
        Imgproc.GaussianBlur(mask, mask, Size(0.0, 0.0), 12.0)
        val img = Mat()
        photo.convertTo(img, CvType.CV_32FC3)
        val mask3 = Mat()
        org.opencv.core.Core.merge(listOf(mask, mask, mask), mask3)
        val white = Mat(photo.size(), CvType.CV_32FC3, Scalar(255.0, 255.0, 255.0))
        // img = img * (1 - m) + 255 * m
        val inv = Mat()
        org.opencv.core.Core.subtract(Mat(photo.size(), CvType.CV_32FC3, Scalar(1.0, 1.0, 1.0)), mask3, inv)
        org.opencv.core.Core.multiply(img, inv, img)
        org.opencv.core.Core.multiply(white, mask3, white)
        org.opencv.core.Core.add(img, white, img)
        img.convertTo(photo, CvType.CV_8UC3)
        listOf(mask, img, mask3, white, inv).forEach { it.release() }
    }

    /**
     * Corners of a real 63 × 88 mm card seen by a pinhole camera (focal length [focal] px,
     * centred in a 1600×1200 picture): tilted by [tiltX]/[tiltY] degrees, turned by [turn] degrees,
     * at [distance] mm. Unlike arbitrary corners, these are physically possible views.
     */
    fun projected(tiltX: Double, tiltY: Double, turn: Double, distance: Double = 190.0, focal: Double = 1360.0): List<Point> {
        val hw = CardGeometry.WIDTH_MM / 2
        val hh = CardGeometry.HEIGHT_MM / 2
        val (ax, ay, az) = Triple(Math.toRadians(tiltX), Math.toRadians(tiltY), Math.toRadians(turn))
        return listOf(-hw to -hh, hw to -hh, hw to hh, -hw to hh).map { (x0, y0) ->
            // turn (z), then tilt about x, then about y
            var x = x0 * kotlin.math.cos(az) - y0 * kotlin.math.sin(az)
            var y = x0 * kotlin.math.sin(az) + y0 * kotlin.math.cos(az)
            var z = 0.0
            val y1 = y * kotlin.math.cos(ax) - z * kotlin.math.sin(ax); val z1 = y * kotlin.math.sin(ax) + z * kotlin.math.cos(ax)
            y = y1; z = z1
            val x2 = x * kotlin.math.cos(ay) + z * kotlin.math.sin(ay); val z2 = -x * kotlin.math.sin(ay) + z * kotlin.math.cos(ay)
            x = x2; z = z2 + distance
            Point(800 + focal * x / z, 600 + focal * y / z)
        }
    }

    /** A dark mat with dim purple and teal hexagons, like a common playmat. */
    private fun drawHexMat(bg: Mat) {
        val colors = listOf(Scalar(110.0, 50.0, 90.0), Scalar(90.0, 100.0, 40.0), Scalar(60.0, 50.0, 60.0))
        var row = 0
        var y = 0.0
        while (y < bg.height() + 20) {
            var x = if (row % 2 == 0) 0.0 else 17.0
            while (x < bg.width() + 20) {
                val pts = (0 until 6).map { k -> Point(x + 13 * Math.cos(Math.PI / 3 * k + Math.PI / 6), y + 13 * Math.sin(Math.PI / 3 * k + Math.PI / 6)) }
                Imgproc.fillConvexPoly(bg, MatOfPoint(*pts.toTypedArray()), colors[(row * 7 + (x / 34).toInt()) % colors.size])
                x += 34.0
            }
            y += 29.0
            row++
        }
    }

    /** A card ~45% of the frame, slightly rotated and in perspective. */
    val defaultCorners = listOf(Point(560.0, 180.0), Point(1080.0, 215.0), Point(1050.0, 930.0), Point(520.0, 895.0))
}

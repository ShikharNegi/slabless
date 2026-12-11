package app.slabless.grading

import kotlin.math.abs
import kotlin.math.sqrt
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.MatOfKeyPoint
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc

/**
 * Centering of a full-art front, whose foil border glares and whose art hides where the border ends. The linked
 * card's official picture has the print with its border evenly lit: lined up with the recording's views by the print
 * (SIFT), it says where the border ends on the real card; where the card itself ends is read in each view (glare
 * moves, the edge doesn't) and the middle reading is kept. On the same card over a dark and a light mat this agrees
 * within a few points where reading the border alone moved by up to 18 (owner's recordings, Dec 2026).
 */
object PrintCentering {
    /** Views kept of a recording for this. */
    const val VIEWS = 24

    /** The borders, and the card's edges in the saved picture (its px at [CardGeometry.PX_PER_MM]). */
    class Result(val centering: Centering, val lines: EdgeLines, val views: Int)

    private const val WIDTH = 600
    /** Views are laid over the official picture at this many px per px of it. */
    private const val SCALE = 2
    /** Table kept around the card (official-picture px, ~9.5 per mm). */
    private const val AROUND = 45
    private const val MIN_INLIERS = 60
    /** Views in which a side must be readable. */
    private const val MIN_READINGS = 4
    /** The frame in an official picture: this wide (px), and much the same on all sides. */
    private const val FRAME_MIN = 17
    private const val FRAME_MAX = 32
    private const val FRAME_SPREAD = 9.0
    private const val FRAME_STEP = 18.0
    private const val FRAME_JUMP = 0.2
    private const val FRAME_CLEAN = 0.3
    /** The card's edge is looked for this far out from / in from the official picture's edge (px). */
    private const val OUT = 14
    private const val IN = 10
    private const val SEGMENTS = 12
    private const val MIN_CONTRAST = 10.0
    /** The edges found must have a card's proportions (an edge missed by 2 mm doesn't). */
    private const val MAX_ASPECT_ERROR = 0.03

    /** [official]: the card's picture; [views] and [picture] are framed views. Null when it can't be measured surely. */
    fun measure(official: Mat, picture: Mat, views: List<() -> Mat>): Result? {
        val print = Mat()
        Imgproc.resize(official, print, Size(WIDTH.toDouble(), Math.rint(official.height() * WIDTH.toDouble() / official.width())), 0.0, 0.0, Imgproc.INTER_AREA)
        val frame = frame(print) ?: return null.also { print.release() }
        val with = PrintAlign.Matcher()
        val features = describe(print, with)
        val height = print.height()
        print.release()
        try {
            val inPicture = fit(features, picture, with) ?: return null
            val readings = List(4) { ArrayList<Double>() }
            var used = 0
            for (view in views) {
                val m = view()
                try {
                    val h = fit(features, m, with) ?: continue
                    edges(m, h, height).forEachIndexed { i, e -> if (e != null) readings[i] += e }
                    used++
                } finally {
                    m.release()
                }
            }
            if (readings.any { it.size < MIN_READINGS }) return null
            val edge = readings.map { it.sorted()[it.size / 2] }
            val w = WIDTH - edge[0] - edge[1]
            val h = height - edge[2] - edge[3]
            if (abs(w / h * CardGeometry.HEIGHT_MM / CardGeometry.WIDTH_MM - 1) > MAX_ASPECT_ERROR) return null
            fun mm(i: Int) = (frame[i] - edge[i]) * if (i < 2) CardGeometry.WIDTH_MM / w else CardGeometry.HEIGHT_MM / h
            val c = Centering(mm(0), mm(1), mm(2), mm(3), confidence = 1.0)
            if (listOf(c.leftMm, c.rightMm, c.topMm, c.bottomMm).any { it !in 0.3..6.0 }) return null
            // where those edges are in the saved picture: each side's middle
            fun at(x: Double, y: Double) = PrintAlign.project(inPicture, x, y)
            val outer = listOf(
                at(edge[0], height / 2.0).x, at(WIDTH - edge[1], height / 2.0).x,
                at(WIDTH / 2.0, edge[2]).y, at(WIDTH / 2.0, height - edge[3]).y,
            )
            // a card lying upside down: the picture's left is its right
            val turned = outer[0] > outer[1]
            if (turned != outer[2] > outer[3]) return null
            val inView = if (turned) Centering(c.rightMm, c.leftMm, c.bottomMm, c.topMm, confidence = 1.0) else c
            val seen = if (turned) listOf(outer[1], outer[0], outer[3], outer[2]) else outer
            val px = (seen[1] - seen[0]) / CardGeometry.WIDTH_MM
            val py = (seen[3] - seen[2]) / CardGeometry.HEIGHT_MM
            val lines = EdgeLines(
                CardGeometry.MARGIN_PX, seen[0], seen[1], seen[2], seen[3],
                seen[0] + inView.leftMm * px, seen[1] - inView.rightMm * px, seen[2] + inView.topMm * py, seen[3] - inView.bottomMm * py,
            )
            return Result(inView, lines, used)
        } finally {
            features.release()
        }
    }

    /**
     * Where the printed frame ends on each side of an official picture (left, right, top, bottom; px from its edge):
     * the outermost place where part of the side clearly stops being the frame's colour. Null if it has no even frame.
     */
    internal fun frame(print: Mat): DoubleArray? {
        val out = sides(lab(print)) { at, across, along ->
            // the frame's colour beside each place along the side (rainbow frames change along it)
            val colour = along.map { t -> DoubleArray(3) { c -> median(DoubleArray(6) { at(3 + it, t, c).toDouble() }) } }
            // how much of each line along the side isn't the frame's colour
            fun off(d: Int) = along.indices.count { i -> dist(DoubleArray(3) { c -> at(d, along[i], c).toDouble() }, colour[i]) > FRAME_STEP }.toDouble() / along.size
            val share = DoubleArray(minOf(FRAME_MAX + 3, across)) { off(it) }
            // silver panels and dark art can be the frame's colour: a clear jump is enough, if what's before it was frame
            val d = (FRAME_MIN until FRAME_MAX).firstOrNull { k -> (k - 3 until k).minOf { share[it] } <= FRAME_CLEAN && share[k] - share[k - 3] >= FRAME_JUMP } ?: return null
            val before = share[d - 3]
            val half = before + ((d..d + 2).maxOf { share[it] } - before) / 2
            // to a fraction of a px: where half of the jump is done
            val k = (d - 2..d + 2).first { share[it] >= half }
            k - 1 + ((half - share[k - 1]) / (share[k] - share[k - 1])).coerceIn(0.0, 1.0) + 0.5
        }
        return out.takeIf { it.max() - it.min() <= FRAME_SPREAD }?.toDoubleArray()
    }

    /** How far in from the official picture's edge each side of the real card is in [view] (px of it; null: unclear). */
    private fun edges(view: Mat, h: DoubleArray, height: Int): List<Double?> {
        val m = Mat(3, 3, CvType.CV_64F)
        // official-picture px ×SCALE + margin → view px
        m.put(
            0, 0,
            h[0] / SCALE, h[1] / SCALE, h[2] - AROUND * (h[0] + h[1]),
            h[3] / SCALE, h[4] / SCALE, h[5] - AROUND * (h[3] + h[4]),
            h[6] / SCALE, h[7] / SCALE, h[8] - AROUND * (h[6] + h[7]),
        )
        val flat = Mat()
        Imgproc.warpPerspective(
            view, flat, m, Size((WIDTH + 2.0 * AROUND) * SCALE, (height + 2.0 * AROUND) * SCALE), Imgproc.INTER_LINEAR + Imgproc.WARP_INVERSE_MAP,
        )
        m.release()
        val l = lab(flat)
        flat.release()
        return sides(l) { at, _, along ->
            val found = ArrayList<Double>()
            val seg = along.size / SEGMENTS
            for (s in 0 until SEGMENTS) {
                val rows = along.subList(s * seg, (s + 1) * seg)
                val profile = Array((AROUND + 20) * SCALE) { d -> DoubleArray(3) { c -> median(DoubleArray(rows.size) { k -> at(d, rows[k], c).toDouble() }) } }
                fun typical(from: Int, to: Int) = DoubleArray(3) { c -> median(DoubleArray((to - from) * SCALE) { k -> profile[(AROUND + from) * SCALE + k][c] }) }
                val table = typical(-40, -OUT)
                val border = typical(8, 17)
                val contrast = dist(border, table)
                if (contrast < MIN_CONTRAST) continue
                // 0 = table, 1 = border, along the line between their colours; the edge is the best-fitting step
                val z = DoubleArray((OUT + IN) * SCALE) { k ->
                    val p = profile[(AROUND - OUT) * SCALE + k]
                    (0..2).sumOf { c -> (p[c] - table[c]) * (border[c] - table[c]) } / (contrast * contrast)
                }
                var error = z.sumOf { (it - 1) * (it - 1) }
                var best = error
                var step = 0
                for (k in z.indices) {
                    error += z[k] * z[k] - (z[k] - 1) * (z[k] - 1)
                    if (error < best) { best = error; step = k + 1 }
                }
                if (step in 3..z.size - 4) found += step.toDouble() / SCALE - OUT
            }
            if (found.size >= SEGMENTS / 2) median(found.toDoubleArray()) else null
        }
    }

    /** Homography from the official picture's px to [view]'s. */
    private fun fit(print: PrintAlign.Features, view: Mat, with: PrintAlign.Matcher): DoubleArray? {
        val f = describe(view, with)
        try {
            return PrintAlign.homography(print, f, with)?.takeIf { it.second >= MIN_INLIERS }?.first
        } finally {
            f.release()
        }
    }

    private fun describe(m: Mat, with: PrintAlign.Matcher): PrintAlign.Features {
        val gray = Mat()
        val keypoints = MatOfKeyPoint()
        val descriptors = Mat()
        try {
            Imgproc.cvtColor(m, gray, Imgproc.COLOR_BGR2GRAY)
            with.sift.detectAndCompute(gray, Mat(), keypoints, descriptors)
            return PrintAlign.Features(keypoints.toList().map { it.pt }, descriptors)
        } finally {
            gray.release(); keypoints.release()
        }
    }

    private class Lab(val width: Int, val height: Int, val px: FloatArray)

    private fun lab(bgr: Mat): Lab {
        val f = Mat()
        bgr.convertTo(f, CvType.CV_32FC3, 1 / 255.0)
        Imgproc.cvtColor(f, f, Imgproc.COLOR_BGR2Lab)
        val px = FloatArray(f.width() * f.height() * 3).also { f.get(0, 0, it) }
        return Lab(f.width(), f.height(), px).also { f.release() }
    }

    private fun middle(n: Int) = ((n * 0.2).toInt() until (n * 0.8).toInt()).toList()

    /**
     * [read] for the left, right, top and bottom side: at(d, t, c) is colour channel c at d px in from that side of
     * the image and t along it; also how deep the image goes and the positions along (the middle 60%: corners are rounded).
     */
    private inline fun <T> sides(l: Lab, read: (at: (Int, Int, Int) -> Float, across: Int, along: List<Int>) -> T): List<T> {
        val w = l.width
        val h = l.height
        return listOf(
            read({ d, t, c -> l.px[(t * w + d) * 3 + c] }, w, middle(h)),
            read({ d, t, c -> l.px[(t * w + w - 1 - d) * 3 + c] }, w, middle(h)),
            read({ d, t, c -> l.px[(d * w + t) * 3 + c] }, h, middle(w)),
            read({ d, t, c -> l.px[((h - 1 - d) * w + t) * 3 + c] }, h, middle(w)),
        )
    }

    private fun median(v: DoubleArray): Double = v.also { it.sort() }[v.size / 2]

    private fun dist(a: DoubleArray, b: DoubleArray) = sqrt((0..2).sumOf { (a[it] - b[it]) * (a[it] - b[it]) })
}

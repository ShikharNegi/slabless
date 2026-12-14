package app.slabless.grading

import java.io.File
import java.util.Locale
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.opencv.core.Mat
import org.opencv.core.MatOfInt
import org.opencv.core.Rect
import org.opencv.core.Size
import org.opencv.imgcodecs.Imgcodecs
import org.opencv.imgproc.Imgproc
import kotlin.io.path.createTempDirectory

/**
 * The card-finder benchmark (docs/ideas/ml-card-finder.md): runs the full-card recordings through the finder and
 * the side analysis, and writes what each found, so any change to the finder (rules or a model) can be compared
 * on the same frames. Runs only when asked:
 *
 *   SLABLESS_BENCH_VIDEOS = "folder;folder"  full-card recordings (scan_*_front/back.mp4; close-ups are skipped)
 *   SLABLESS_BENCH_OUT    = output folder    (default build/finder-bench)
 *   SLABLESS_BENCH_NAME   = run name         (default "today")
 *
 * Output: `<name>/videos.tsv` (one row per recording), `<name>/frames.tsv` (one row per frame) and, once,
 * `frames/<video>/fNN.jpg` (each frame at ≤320 px, the input a model would see) and `crops/<video>/fNN.jpg` (around
 * the card found, ≤384 px). With `SLABLESS_BENCH_SURFACE=1` also `surface/<video>/`: the side's picture
 * (`<side>-m80.jpg`), each surface mark's crops (`surface-<side>-<mark>-<n>.jpg`) and `marks.json`, laid out like the
 * phone's pre-grade folders.
 */
class FinderBenchmark {
    @Test
    fun run() {
        val spec = System.getenv("SLABLESS_BENCH_VIDEOS")
        assumeTrue(spec != null)
        OpenCvTestSupport.load()
        val out = File(System.getenv("SLABLESS_BENCH_OUT") ?: "build/finder-bench")
        val runDir = File(out, System.getenv("SLABLESS_BENCH_NAME") ?: "today").apply { mkdirs() }
        val videos = spec!!.split(";").filter { it.isNotBlank() }.flatMap { dir ->
            File(dir).walkTopDown().filter { it.name.matches(VIDEO) }.toList()
        }.distinctBy { it.name }.sortedBy { it.name }

        val summary = StringBuilder(
            "video\tside\tframes\tdetected\tdetect_ms\twith_card\trefined\tcompared\tagreeing\tunreliable" +
                "\tleft_mm\tright_mm\ttop_mm\tbottom_mm\tlr\ttb\tconfidence\tanalysis_ms\n",
        )
        val frames = StringBuilder("video\tframe\tfound\tsupport\tms\tcorners\n")
        for (video in videos) {
            val id = video.nameWithoutExtension
            val thumbs = File(out, "frames/$id").apply { mkdirs() }
            val analyzer = SideAnalyzer()
            var n = 0
            var detected = 0
            var detectMs = 0L
            val started = System.currentTimeMillis()
            decode(video) { frame ->
                // the finder alone, on the ≤1280 px copy the analysis uses, timed
                val small = smaller(frame, 1280)
                val t0 = System.nanoTime()
                val d = CardDetector.detectScored(small)
                val ms = (System.nanoTime() - t0) / 1_000_000
                detectMs += ms
                if (d != null) detected++
                val corners = d?.quad?.let { q -> q.corners.joinToString(" ") { "%.0f,%.0f".format(Locale.ROOT, it.x, it.y) } } ?: ""
                frames.append("$id\t$n\t${d != null}\t${d?.support?.let { "%.3f".format(Locale.ROOT, it) } ?: ""}\t$ms\t$corners\n")
                val thumb = File(thumbs, "f%02d.jpg".format(n))
                run {
                    val t = smaller(frame, 320)
                    Imgcodecs.imwrite(thumb.path, t, MatOfInt(Imgcodecs.IMWRITE_JPEG_QUALITY, 85))
                    t.release()
                }
                // around the card found (its box + 20%, from the full frame, ≤384 px): a holder's edge 1–2 mm from the
                // card is a few pixels here, not lost as in the whole-frame thumbnail
                d?.quad?.let { q -> crop(frame, q.scaled(frame.width().toDouble() / small.width()), File(out, "crops/$id/f%02d.jpg".format(n))) }
                small.release()
                analyzer.offer(frame)
                n++
            }
            val r = analyzer.finish()
            val c = r.centering
            val o = r.outline
            fun mm(v: Double?) = v?.let { "%.2f".format(Locale.ROOT, it) } ?: ""
            summary.append(
                listOf(
                    id, if ("_back" in id) "back" else "front", n, detected, if (n > 0) detectMs / n else 0,
                    r.framesWithCard, analyzer.refined, o?.compared ?: "", o?.agreeing ?: "", o?.unreliable ?: "",
                    mm(c?.leftMm), mm(c?.rightMm), mm(c?.topMm), mm(c?.bottomMm),
                    c?.let { "%.1f".format(Locale.ROOT, it.leftRightPercent) } ?: "",
                    c?.let { "%.1f".format(Locale.ROOT, it.topBottomPercent) } ?: "",
                    mm(c?.confidence), System.currentTimeMillis() - started,
                ).joinToString("\t") + "\n",
            )
            if (System.getenv("SLABLESS_BENCH_SURFACE") == "1") dumpSurface(r, id, File(out, "surface/$id"))
            println("$id: $detected/$n frames found, ${r.framesWithCard} with card, outline ${o?.agreeing}/${o?.compared}")
            r.release()
            // written after every video, so a long run can be read while it goes
            File(runDir, "videos.tsv").writeText(summary.toString())
            File(runDir, "frames.tsv").writeText(frames.toString())
        }
    }

    private fun dumpSurface(r: SideAnalysis, id: String, dir: File) {
        val s = r.surface ?: return
        val side = if ("_back" in id) "back" else "front"
        dir.mkdirs()
        r.bestWarps.firstOrNull()?.let { Imgcodecs.imwrite(File(dir, "$side-m80.jpg").path, it) }
        s.crops.forEachIndexed { i, list -> list.forEachIndexed { n, c -> Imgcodecs.imwrite(File(dir, "surface-$side-$i-$n.jpg").path, c) } }
        val marks = s.marks.joinToString(",") { m ->
            "{\"x\":${m.xMm},\"y\":${m.yMm},\"length\":${m.lengthMm},\"angle\":${m.angleDeg},\"score\":${m.score},\"frames\":${m.frames}}"
        }
        File(dir, "marks.json").writeText("{\"$side\":{\"frames\":${s.framesChecked},\"marks\":[$marks]}}")
    }

    private fun crop(frame: Mat, quad: CardQuad, file: File) {
        val xs = quad.corners.map { it.x }; val ys = quad.corners.map { it.y }
        val w = xs.max() - xs.min(); val h = ys.max() - ys.min()
        val x0 = (xs.min() - w * 0.2).coerceAtLeast(0.0).toInt(); val y0 = (ys.min() - h * 0.2).coerceAtLeast(0.0).toInt()
        val x1 = (xs.max() + w * 0.2).coerceAtMost(frame.width().toDouble()).toInt(); val y1 = (ys.max() + h * 0.2).coerceAtMost(frame.height().toDouble()).toInt()
        if (x1 - x0 < 16 || y1 - y0 < 16) return
        val part = frame.submat(Rect(x0, y0, x1 - x0, y1 - y0))
        val small = smaller(part, 384)
        file.parentFile.mkdirs()
        Imgcodecs.imwrite(file.path, small, MatOfInt(Imgcodecs.IMWRITE_JPEG_QUALITY, 90))
        small.release(); part.release()
    }

    private fun smaller(frame: Mat, maxSide: Int): Mat {
        val longest = maxOf(frame.width(), frame.height())
        if (longest <= maxSide) return frame.clone()
        val f = maxSide.toDouble() / longest
        return Mat().also { Imgproc.resize(frame, it, Size(frame.width() * f, frame.height() * f), 0.0, 0.0, Imgproc.INTER_AREA) }
    }

    /**
     * The app's sampling: ~6 frames a second, at most 60, upright, longest side ≤1920 px. Decoded with ffmpeg (on the
     * PATH), which turns phone videos upright from their rotation tag: desktop OpenCV squeezed 1080p ones sideways.
     */
    private fun decode(file: File, onFrame: (Mat) -> Unit) {
        fun probe(vararg args: String) = ProcessBuilder("ffprobe", "-v", "error", *args, file.path)
            .redirectErrorStream(true).start().inputStream.bufferedReader().readText().trim()
        val count = probe("-select_streams", "v:0", "-count_packets", "-show_entries", "stream=nb_read_packets", "-of", "csv=p=0").toInt()
        val rate = probe("-select_streams", "v:0", "-show_entries", "stream=avg_frame_rate", "-of", "csv=p=0")
            .split("/").let { (a, b) -> a.toDouble() / b.toDouble() }
        val step = maxOf((rate / 6.0).toInt(), (count + 59) / 60, 1)
        val tmp = createTempDirectory("bench").toFile()
        try {
            val p = ProcessBuilder(
                "ffmpeg", "-v", "error", "-i", file.path,
                "-vf", "select=not(mod(n\\,$step)),scale='if(gt(iw,ih),min(1920,iw),-2)':'if(gt(iw,ih),-2,min(1920,ih))'",
                "-fps_mode", "passthrough", "-q:v", "2", File(tmp, "%04d.jpg").path,
            ).redirectErrorStream(true).start()
            val log = p.inputStream.bufferedReader().readText()
            check(p.waitFor() == 0) { "ffmpeg failed on $file: $log" }
            for (f in tmp.listFiles()!!.sortedBy { it.name }) {
                val g = Imgcodecs.imread(f.path)
                onFrame(g)
                g.release()
            }
        } finally {
            tmp.deleteRecursively()
        }
    }

    private companion object {
        val VIDEO = Regex("scan_\\d+_(front|back)\\.mp4")
    }
}

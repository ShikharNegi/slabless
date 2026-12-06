package app.slabless.scan

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Matrix
import android.util.Log
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Debug builds only ([start] is called from the app in debug builds): a log of what the card scanner reads, for
 * tuning on real cards (full-art cards whose number or name is misread). Written to the app's folder on shared
 * storage, `Android/data/app.slabless/files/debug-scans/`, like the debug videos: `scan-log.txt` gets a line
 * whenever the text read changes (each line's text and where it sits), every lookup and its result; a small
 * picture of the frame is kept at each lookup and every few seconds while text is read without one
 * (`frame_<time>.jpg`, the newest [KEEP_PICTURES]). Never throws: it must never break scanning.
 */
object DebugScanLog {
    private const val DIR = "debug-scans"
    private const val KEEP_PICTURES = 60
    private const val MAX_LOG_BYTES = 2_000_000L
    private const val PICTURE_EVERY_MS = 4_000L
    private const val PICTURE_LONG_SIDE = 1280

    @Volatile private var dir: File? = null
    @Volatile private var pictureWanted = false
    private var lastText: String? = null
    private var lastPictureAt = 0L
    private val time = SimpleDateFormat("HH:mm:ss.SSS", Locale.ROOT)

    val enabled: Boolean get() = dir != null

    fun start(context: Context) {
        dir = context.getExternalFilesDir(DIR)?.apply { mkdirs() }
    }

    /** One analysed frame: logged when its text differs from the last one. True when a picture should be kept. */
    @Synchronized
    fun frame(lines: List<TextLine>, reading: ScanReading): Boolean {
        if (dir == null) return false
        val text = lines.joinToString(" | ") { it.text }
        val now = System.currentTimeMillis()
        if (text != lastText) {
            lastText = text
            write(
                "frame number=${reading.collectorNumber} name=${reading.name}\n" +
                    lines.joinToString("") { "    [top ${it.top} h ${it.height}] ${it.text}\n" },
            )
        }
        val want = pictureWanted || (lines.isNotEmpty() && now - lastPictureAt >= PICTURE_EVERY_MS)
        if (want) {
            pictureWanted = false
            lastPictureAt = now
        }
        return want
    }

    /** A lookup started from [reading]; the next frame's picture is kept. */
    fun lookup(reading: ScanReading) {
        if (dir == null) return
        pictureWanted = true
        write("LOOKUP number=${reading.collectorNumber} name=${reading.name}\n")
    }

    /** Anything else worth seeing, e.g. how the candidates scored. */
    fun note(text: String) {
        if (dir == null) return
        write("NOTE $text\n")
    }

    fun result(text: String) {
        if (dir == null) return
        write("RESULT $text\n")
    }

    /** Keeps [bitmap] (turned upright by [rotationDegrees]) as a small JPEG. */
    fun picture(bitmap: Bitmap, rotationDegrees: Int) {
        val target = dir ?: return
        try {
            val scale = minOf(1f, PICTURE_LONG_SIDE.toFloat() / maxOf(bitmap.width, bitmap.height))
            val m = Matrix().apply { postScale(scale, scale); postRotate(rotationDegrees.toFloat()) }
            val upright = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, m, true)
            val name = "frame_${System.currentTimeMillis()}.jpg"
            File(target, name).outputStream().use { upright.compress(Bitmap.CompressFormat.JPEG, 85, it) }
            if (upright !== bitmap) upright.recycle()
            write("picture $name\n")
            target.listFiles { f -> f.name.startsWith("frame_") }?.sortedByDescending { it.name }?.drop(KEEP_PICTURES)?.forEach { it.delete() }
        } catch (e: Exception) {
            Log.w("DebugScanLog", "Couldn't keep a picture", e)
        }
    }

    @Synchronized
    private fun write(entry: String) {
        val target = dir ?: return
        try {
            val log = File(target, "scan-log.txt")
            if (log.length() > MAX_LOG_BYTES) log.renameTo(File(target, "scan-log.old.txt"))
            log.appendText("${time.format(Date())} $entry")
        } catch (e: Exception) {
            Log.w("DebugScanLog", "Couldn't write", e)
        }
    }
}

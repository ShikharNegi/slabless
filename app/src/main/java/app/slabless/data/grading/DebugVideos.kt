package app.slabless.data.grading

import android.content.Context
import android.media.MediaMetadataRetriever
import android.os.Build
import android.util.Log
import app.slabless.BuildConfig
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Debug builds only: keeps a copy of each tilt video so it can be pulled off the phone and
 * used to tune the pre-grade pipeline. Copies go to the app's folder on shared storage,
 * `Android/data/app.slabless/files/debug-videos/` (visible in Android Studio's Device
 * Explorer and over USB, no permission needed), and only the newest [keep] are kept (a
 * detailed check of both sides makes 10).
 * Release builds keep nothing: the video is deleted as soon as analysis ends.
 */
@Singleton
class DebugVideos internal constructor(
    private val dir: () -> File?,
    private val enabled: Boolean,
    private val keep: Int = 12,
    /** Lines put at the top of every note (which phone, what was recorded). */
    private val header: (File) -> String = { "" },
) {

    @Inject constructor(@ApplicationContext context: Context) :
        this({ context.getExternalFilesDir(DIR) }, BuildConfig.DEBUG, header = ::recordingHeader)

    /**
     * Copies [video] (its name says when and which side) if enabled, plus [note] (e.g. how long
     * analysis took) as a .txt file next to it and any [pictures] (file suffix → writer); never throws.
     */
    fun keep(video: File, note: String = "", pictures: List<Pair<String, (File) -> Unit>> = emptyList()) {
        if (!enabled || !video.exists()) return
        try {
            val target = dir() ?: return
            target.mkdirs()
            video.copyTo(File(target, video.name), overwrite = true)
            // the phone's rotation during the recording, when it was logged ([MotionLog])
            RecordingFiles.motionFile(video).takeIf { it.exists() }?.copyTo(RecordingFiles.motionFile(File(target, video.name)), overwrite = true)
            val text = header(video) + note
            if (text.isNotEmpty()) File(target, video.nameWithoutExtension + ".txt").writeText(text)
            // e.g. the flattened views centering was measured on: "<video name>_w0.jpg"
            pictures.forEach { (suffix, write) -> write(File(target, "${video.nameWithoutExtension}_$suffix")) }
            prune(target)
        } catch (e: Exception) {
            // Debug aid only: a full disk must never break pre-grading.
            Log.w("DebugVideos", "Couldn't keep ${video.name}", e)
        }
    }

    private fun prune(target: File) {
        target.listFiles { f -> f.isFile && f.name.endsWith(".mp4") }
            ?.sortedByDescending { it.lastModified() }
            ?.drop(keep)
            ?.forEach { old ->
                target.listFiles { f -> f.name.startsWith(old.nameWithoutExtension + "_w") }?.forEach { it.delete() }
                File(target, old.nameWithoutExtension + ".txt").delete()
                RecordingFiles.motionFile(old).delete()
                old.delete()
            }
    }

    companion object {
        const val DIR = "debug-videos"

        /**
         * How the camera was set up for the latest recording (set by the camera screen): whether
         * the live check ran and what resolutions CameraX picked. Debug notes only.
         */
        @Volatile var cameraSetup: String = ""

        /** Which phone made [video], and its real size and frame rate as stored in the file. */
        fun recordingHeader(video: File): String = buildString {
            append("phone: ${Build.MANUFACTURER} ${Build.MODEL} (Android ${Build.VERSION.RELEASE})\n")
            // which code analysed it: a recording made on an older test build looks like a bug in the new one
            append("app: ${BuildConfig.VERSION_NAME}, built from ${BuildConfig.GIT_COMMIT}\n")
            runCatching {
                val r = MediaMetadataRetriever()
                try {
                    r.setDataSource(video.absolutePath)
                    val w = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)
                    val h = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)
                    val ms = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()
                    val frames = if (Build.VERSION.SDK_INT >= 28) r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_FRAME_COUNT)?.toLongOrNull() else null
                    val fps = if (frames != null && ms != null && ms > 0) " at %.0f fps".format(frames * 1000.0 / ms) else ""
                    val rate = if (ms != null && ms > 0) ", %.0f Mbit/s".format(video.length() * 8.0 / 1000 / ms) else ""
                    if (w != null && h != null) append("video: ${w}x$h$fps, ${(ms ?: 0) / 100 / 10.0} s$rate\n")
                } finally {
                    r.release()
                }
            }
            if (cameraSetup.isNotEmpty()) append("camera: $cameraSetup\n")
        }
    }
}

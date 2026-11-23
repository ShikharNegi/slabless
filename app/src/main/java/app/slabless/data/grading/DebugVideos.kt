package app.slabless.data.grading

import android.content.Context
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
 * Explorer and over USB, no permission needed), and only the newest [keep] are kept.
 * Release builds keep nothing: the video is deleted as soon as analysis ends.
 */
@Singleton
class DebugVideos internal constructor(private val dir: () -> File?, private val enabled: Boolean, private val keep: Int = 5) {

    @Inject constructor(@ApplicationContext context: Context) :
        this({ context.getExternalFilesDir(DIR) }, BuildConfig.DEBUG)

    /** Copies [video] (its name says when and which side) if enabled; never throws. */
    fun keep(video: File) {
        if (!enabled || !video.exists()) return
        try {
            val target = dir() ?: return
            target.mkdirs()
            video.copyTo(File(target, video.name), overwrite = true)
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
            ?.forEach { it.delete() }
    }

    companion object {
        const val DIR = "debug-videos"
    }
}

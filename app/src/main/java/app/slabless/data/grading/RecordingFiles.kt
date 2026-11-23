package app.slabless.data.grading

import java.io.File

/**
 * Tilt videos are temporary: recorded to the cache folder as `scan_<time>.mp4` and deleted
 * as soon as analysis ends (in a finally block). [deleteStale] removes any left behind by a
 * crash or a killed app, and runs at app start.
 */
object RecordingFiles {
    const val PREFIX = "scan_"
    const val SUFFIX = ".mp4"

    /** `scan_<time>.mp4`, or `scan_<time>_<side>.mp4` so kept debug copies say which side they are. */
    fun newFile(cacheDir: File, now: Long, side: String? = null): File =
        File(cacheDir, "$PREFIX$now${side?.let { "_$it" } ?: ""}$SUFFIX")

    /** Deletes stale recordings; returns how many were removed. */
    fun deleteStale(cacheDir: File): Int =
        cacheDir.listFiles { f -> f.isFile && f.name.startsWith(PREFIX) && f.name.endsWith(SUFFIX) }
            ?.count { it.delete() } ?: 0
}

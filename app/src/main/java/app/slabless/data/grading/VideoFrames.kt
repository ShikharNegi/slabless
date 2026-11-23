package app.slabless.data.grading

import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.os.Build
import androidx.core.graphics.scale
import java.io.File
import org.opencv.android.Utils
import org.opencv.core.Mat
import org.opencv.imgproc.Imgproc

/**
 * Pulls frames out of a recorded video with Android's MediaMetadataRetriever, ~[fps] per
 * second, scaled so the longest side is at most [maxSide]. At 1920 a card filling most of
 * the picture has ~12 px per mm, a little more than the 10 px/mm it is flattened to; the
 * card is found on a smaller copy, so this costs little extra time.
 */
class VideoFrames(
    private val file: File,
    private val fps: Double = 6.0,
    private val maxSide: Int = 1920,
    /** Longer videos are sampled more sparsely so analysis time stays about the same. */
    private val maxFrames: Int = 60,
) {

    /** Calls [onFrame] with each frame as BGR (released right after), then reports progress 0..1. */
    fun forEach(onProgress: (Float) -> Unit = {}, onFrame: (Mat) -> Unit) {
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(file.absolutePath)
            val durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: return
            val stepMs = maxOf((1000 / fps).toLong(), durationMs / maxFrames)
            val times = (0 until durationMs step stepMs).toList()
            times.forEachIndexed { index, ms ->
                val bitmap = frameAt(retriever, ms * 1000) ?: return@forEachIndexed
                val rgba = Mat()
                val bgr = Mat()
                try {
                    Utils.bitmapToMat(bitmap, rgba)
                    Imgproc.cvtColor(rgba, bgr, Imgproc.COLOR_RGBA2BGR)
                    onFrame(bgr)
                } finally {
                    rgba.release(); bgr.release(); bitmap.recycle()
                }
                onProgress((index + 1f) / times.size)
            }
        } finally {
            retriever.release()
        }
    }

    private fun frameAt(retriever: MediaMetadataRetriever, timeUs: Long): Bitmap? {
        val option = MediaMetadataRetriever.OPTION_CLOSEST
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            retriever.getScaledFrameAtTime(timeUs, option, maxSide, maxSide)
        } else {
            retriever.getFrameAtTime(timeUs, option)?.let { full ->
                val f = maxSide.toFloat() / maxOf(full.width, full.height)
                if (f >= 1f) full else full.scale((full.width * f).toInt(), (full.height * f).toInt()).also { full.recycle() }
            }
        }
    }
}

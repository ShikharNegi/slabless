package app.slabless.data.grading

import android.graphics.ImageFormat
import android.media.Image
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import java.io.File
import org.opencv.core.Core
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc

/**
 * Decodes a recorded video once, front to back, with the phone's hardware video decoder
 * (`MediaCodec`), handing over ~[fps] frames per second (at most [maxFrames]) as upright BGR
 * images no larger than [maxSide]. Much faster than asking `MediaMetadataRetriever` for one
 * frame at a time: that decodes again from the previous key frame for every request.
 */
class VideoDecoder(
    private val file: File,
    private val fps: Double = 6.0,
    private val maxSide: Int = 1920,
    private val maxFrames: Int = 60,
) {
    /** Calls [onFrame] with each kept frame (owned by the callee: release it), then reports progress 0..1. */
    fun forEach(onProgress: (Float) -> Unit = {}, onFrame: (Mat) -> Unit) {
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            extractor.setDataSource(file.absolutePath)
            val track = (0 until extractor.trackCount).first { extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("video/") == true }
            extractor.selectTrack(track)
            val format = extractor.getTrackFormat(track)
            val mime = format.getString(MediaFormat.KEY_MIME)!!
            val durationUs = if (format.containsKey(MediaFormat.KEY_DURATION)) format.getLong(MediaFormat.KEY_DURATION) else 10_000_000L
            val rotation = rotationOf(format)
            val stepUs = maxOf((1_000_000 / fps).toLong(), durationUs / maxFrames)
            format.setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible)
            codec = MediaCodec.createDecoderByType(mime).apply {
                configure(format, null, null, 0)
                start()
            }
            val info = MediaCodec.BufferInfo()
            var inputDone = false
            var nextUs = 0L
            while (true) {
                if (!inputDone) {
                    val i = codec.dequeueInputBuffer(TIMEOUT_US)
                    if (i >= 0) {
                        val size = extractor.readSampleData(codec.getInputBuffer(i)!!, 0)
                        if (size < 0) {
                            codec.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            codec.queueInputBuffer(i, 0, size, extractor.sampleTime, 0)
                            extractor.advance()
                        }
                    }
                }
                val o = codec.dequeueOutputBuffer(info, TIMEOUT_US)
                if (o < 0) continue // try again later, or the output format changed
                // Every frame has to be decoded (later frames depend on it), but only the
                // ones we keep are converted, which is the expensive part.
                if (info.size > 0 && info.presentationTimeUs >= nextUs) {
                    codec.getOutputImage(o)?.use { image -> onFrame(toBgr(image, rotation)) }
                    nextUs = info.presentationTimeUs + stepUs
                    onProgress((info.presentationTimeUs.toFloat() / durationUs).coerceIn(0f, 1f))
                }
                codec.releaseOutputBuffer(o, false)
                if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
            }
            onProgress(1f)
        } finally {
            runCatching { codec?.stop() }
            codec?.release()
            extractor.release()
        }
    }

    private fun rotationOf(format: MediaFormat): Int {
        if (format.containsKey(MediaFormat.KEY_ROTATION)) return format.getInteger(MediaFormat.KEY_ROTATION)
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(file.absolutePath)
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
        } finally {
            retriever.release()
        }
    }

    /** YUV 4:2:0 picture (any plane layout) → upright BGR, scaled to fit [maxSide]. */
    private fun toBgr(image: Image, rotation: Int): Mat {
        check(image.format == ImageFormat.YUV_420_888) { "Unexpected decoder output ${image.format}" }
        val crop = image.cropRect
        val w = crop.width() and 1.inv()
        val h = crop.height() and 1.inv()
        val i420 = ByteArray(w * h * 3 / 2)
        var pos = 0
        image.planes.forEachIndexed { p, plane ->
            val shift = if (p == 0) 0 else 1
            val pw = w shr shift
            val ph = h shr shift
            val buffer = plane.buffer
            val rowStride = plane.rowStride
            val pixelStride = plane.pixelStride
            val x0 = crop.left shr shift
            val y0 = crop.top shr shift
            val row = ByteArray(rowStride)
            for (y in 0 until ph) {
                val start = (y0 + y) * rowStride + x0 * pixelStride
                if (pixelStride == 1) {
                    buffer.position(start)
                    buffer.get(i420, pos, pw)
                } else {
                    // Interleaved chroma (U and V alternate): pick every pixelStride-th byte.
                    val length = minOf(rowStride, buffer.limit() - start)
                    buffer.position(start)
                    buffer.get(row, 0, length)
                    for (x in 0 until pw) i420[pos + x] = row[x * pixelStride]
                }
                pos += pw
            }
        }
        val yuv = Mat(h * 3 / 2, w, CvType.CV_8UC1)
        val bgr = Mat()
        try {
            yuv.put(0, 0, i420)
            Imgproc.cvtColor(yuv, bgr, Imgproc.COLOR_YUV2BGR_I420)
        } finally {
            yuv.release()
        }
        val longest = maxOf(w, h)
        if (longest > maxSide) {
            val f = maxSide.toDouble() / longest
            Imgproc.resize(bgr, bgr, Size(w * f, h * f), 0.0, 0.0, Imgproc.INTER_AREA)
        }
        when ((rotation % 360 + 360) % 360) {
            90 -> Core.rotate(bgr, bgr, Core.ROTATE_90_CLOCKWISE)
            180 -> Core.rotate(bgr, bgr, Core.ROTATE_180)
            270 -> Core.rotate(bgr, bgr, Core.ROTATE_90_COUNTERCLOCKWISE)
        }
        return bgr
    }

    private companion object {
        const val TIMEOUT_US = 10_000L
    }
}

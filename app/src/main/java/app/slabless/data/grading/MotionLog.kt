package app.slabless.data.grading

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import java.io.File

/**
 * The phone's rotation while a tilt video records (debug builds, for now): the game rotation vector
 * (orientation from gyroscope + accelerometer, no compass, so no jumps near metal) and the raw gyroscope,
 * 200 times a second. Saved next to the video as `<video>_motion.csv` and kept with the debug copy.
 *
 * Why: from the video alone, a raised part of the card and a slightly bigger tilt of the phone look
 * almost the same (the shape prototype measured a ~1 mm bend as 3.8 mm). Knowing how far the phone
 * really turned between frames leaves only the card's shape to work out.
 *
 * Sensor times and [markVideoStart] use the same clock (`SystemClock.elapsedRealtimeNanos`); the exact
 * offset to the video's frames is refined later by matching the turn rate seen in the video.
 */
class MotionLog(context: Context) : SensorEventListener {
    private val sensors = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
    private val rotation = sensors?.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR)
    private val gyro = sensors?.getDefaultSensor(Sensor.TYPE_GYROSCOPE)
    private val samples = ArrayList<Sample>(4096)
    private var thread: HandlerThread? = null
    @Volatile private var videoStartNs: Long? = null
    private var startedNs = 0L

    /** One reading: [kind] 'r' (rotation quaternion x, y, z, w) or 'g' (rad/s around x, y, z). */
    data class Sample(val kind: Char, val timeNs: Long, val values: FloatArray)

    /** Starts listening on a background thread (sensor callbacks never run on the main thread). */
    fun start() {
        val manager = sensors ?: return
        val t = HandlerThread("motion-log").apply { start() }
        thread = t
        startedNs = SystemClock.elapsedRealtimeNanos()
        val handler = Handler(t.looper)
        rotation?.let { manager.registerListener(this, it, PERIOD_US, handler) }
        gyro?.let { manager.registerListener(this, it, PERIOD_US, handler) }
    }

    /** When CameraX reported that the recording started. */
    fun markVideoStart(nowNs: Long = SystemClock.elapsedRealtimeNanos()) {
        if (videoStartNs == null) videoStartNs = nowNs
    }

    /** Stops listening and writes everything to [file] (nothing if there were no sensors). */
    fun stopTo(file: File?) {
        sensors?.unregisterListener(this)
        thread?.quitSafely()
        thread = null
        val copy = synchronized(samples) { samples.toList() }
        if (file != null && copy.isNotEmpty()) {
            file.writeText(csv(copy, videoStartNs, startedNs, rotation?.name, gyro?.name))
        }
    }

    override fun onSensorChanged(event: SensorEvent) {
        val kind = when (event.sensor.type) {
            Sensor.TYPE_GAME_ROTATION_VECTOR -> 'r'
            Sensor.TYPE_GYROSCOPE -> 'g'
            else -> return
        }
        synchronized(samples) { samples += Sample(kind, event.timestamp, event.values.copyOf()) }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    companion object {
        /** 200 Hz: the fastest rate allowed without the high-sampling-rate permission (Android 12+). */
        const val PERIOD_US = 5_000

        /**
         * The file: a few `#` header lines (when the video started, which sensors), then one line per reading,
         * `r,<time ns>,x,y,z,w` or `g,<time ns>,x,y,z`. Times are the sensors' own (elapsed realtime) clock.
         */
        fun csv(samples: List<Sample>, videoStartNs: Long?, startedNs: Long, rotationName: String?, gyroName: String?): String = buildString {
            append("# slabless motion log v1\n")
            append("# clock: elapsedRealtimeNanos\n")
            append("# logging_started_ns=$startedNs\n")
            append("# video_start_event_ns=${videoStartNs ?: "unknown"}\n")
            append("# rotation_sensor=${rotationName ?: "none"} (game rotation vector: quaternion x,y,z,w)\n")
            append("# gyroscope=${gyroName ?: "none"} (rad/s around the phone's x,y,z)\n")
            for (s in samples.sortedBy { it.timeNs }) {
                append(s.kind).append(',').append(s.timeNs)
                val n = if (s.kind == 'r') 4 else 3
                for (i in 0 until n) append(',').append(s.values.getOrElse(i) { 0f })
                append('\n')
            }
        }
    }
}

package app.slabless.ui.grades

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import android.view.Surface
import android.view.WindowManager
import app.slabless.grading.TiltGuide
import app.slabless.grading.TiltPlan
import app.slabless.grading.TiltProgress
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Feeds [TiltGuide] from the phone's gravity sensor while a full-card video records, for the tilt dial.
 *
 * Android note: sensors are read through [SensorManager] with a listener, here at the "game" rate
 * (~50 readings a second), which is plenty for a dial. The gravity sensor is the accelerometer with hand
 * movements filtered out by the phone; phones without it get the raw accelerometer, smoothed here. No
 * permission is needed for either.
 */
class TiltSensor(private val context: Context) : SensorEventListener {
    private val manager = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
    private val gravity = manager?.getDefaultSensor(Sensor.TYPE_GRAVITY)
    private val sensor = gravity ?: manager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
    private val smoothed = FloatArray(3)
    private var first = true
    private var rotation = 0
    @Volatile private var guide: TiltGuide? = null
    private val _progress = MutableStateFlow(TiltProgress.EMPTY)
    val progress: StateFlow<TiltProgress> = _progress.asStateFlow()

    /** Whether this phone can guide the tilt at all. */
    val available: Boolean get() = sensor != null

    fun start(plan: TiltPlan = TiltPlan.FULL_CARD) {
        val s = sensor ?: return
        rotation = displayRotation()
        first = true
        guide = TiltGuide(plan)
        _progress.value = TiltProgress(emptySet(), plan = plan)
        manager?.registerListener(this, s, SensorManager.SENSOR_DELAY_GAME)
    }

    fun stop() {
        manager?.unregisterListener(this)
        guide = null
    }

    override fun onSensorChanged(event: SensorEvent) {
        val g = guide ?: return
        val v = event.values
        if (gravity == null) {
            // accelerometer: a simple low-pass keeps gravity and drops the hand's quick movements
            if (first) v.copyInto(smoothed, endIndex = 3) else for (i in 0..2) smoothed[i] = 0.85f * smoothed[i] + 0.15f * v[i]
            first = false
        } else {
            v.copyInto(smoothed, endIndex = 3)
        }
        // Both report the reaction to gravity, i.e. "up", in the phone's own axes.
        val (x, y) = TiltGuide.toScreen(smoothed[0].toDouble(), smoothed[1].toDouble(), rotation)
        _progress.value = g.add(x, y, smoothed[2].toDouble())
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    private fun displayRotation(): Int {
        val r = if (Build.VERSION.SDK_INT >= 30) {
            runCatching { context.display?.rotation }.getOrNull()
        } else {
            @Suppress("DEPRECATION")
            (context.getSystemService(Context.WINDOW_SERVICE) as? WindowManager)?.defaultDisplay?.rotation
        }
        return when (r) {
            Surface.ROTATION_90 -> 1
            Surface.ROTATION_180 -> 2
            Surface.ROTATION_270 -> 3
            else -> 0
        }
    }
}

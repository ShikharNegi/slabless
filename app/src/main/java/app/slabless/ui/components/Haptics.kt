package app.slabless.ui.components

import android.content.Context
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView

/** Short vibrations for moments the user may not be looking at the screen (eyes on the card). */
enum class Buzz {
    /** Short and light: progress, e.g. one tilt direction done. */
    TICK,
    /** Something worked: a card recognised, a recording finished. */
    CONFIRM,
    /** Worth a look: the same card again, or one that needs a choice. */
    DOUBLE,
    /** Didn't work: not found, couldn't be read. */
    REJECT,
}

fun interface Haptics {
    fun play(buzz: Buzz)
}

/** Screens play feedback through this; the app shell provides the real one (tests: a recorder or nothing). */
val LocalHaptics = staticCompositionLocalOf { Haptics { } }

/**
 * How each [Buzz] feels: one of Android's predefined vibration effects (Android 10+, tuned to each phone's
 * motor), or for older phones a pattern of on/off times in ms (the first is a pause). Pure, so it's tested.
 */
data class BuzzPattern(val predefined: Int, val timings: LongArray) {
    companion object {
        // VibrationEffect.EFFECT_* values (constants, so this stays pure Kotlin)
        private const val EFFECT_CLICK = 0
        private const val EFFECT_DOUBLE_CLICK = 1
        private const val EFFECT_HEAVY_CLICK = 5

        fun of(buzz: Buzz): BuzzPattern = when (buzz) {
            // A clear click, not the faint clock tick: it has to be felt while the eyes are on the card.
            Buzz.TICK -> BuzzPattern(EFFECT_CLICK, longArrayOf(0, 20))
            Buzz.CONFIRM -> BuzzPattern(EFFECT_HEAVY_CLICK, longArrayOf(0, 45))
            Buzz.DOUBLE -> BuzzPattern(EFFECT_DOUBLE_CLICK, longArrayOf(0, 25, 100, 25))
            Buzz.REJECT -> BuzzPattern(-1, longArrayOf(0, 60, 80, 60))
        }
    }
}

/**
 * Plays [Buzz]es on the phone's vibration motor.
 *
 * Android note: this used to go through a view's "haptic feedback" (no permission needed), but those
 * effects are touch feedback: phones mute them when touch vibration is off in the system settings, and the
 * light tick is too faint to notice on many. The motor is driven directly instead, which needs the VIBRATE
 * permission: a "normal" permission, granted when the app is installed, never asked for. [enabled] is the
 * app's own switch (Settings → Vibration). Phones without a motor fall back to the view's feedback.
 */
class MotorHaptics(private val context: Context, private val view: View, private val enabled: () -> Boolean) : Haptics {
    private val vibrator: Vibrator? by lazy {
        val v = if (Build.VERSION.SDK_INT >= 31) {
            (context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        }
        v?.takeIf { it.hasVibrator() }
    }

    override fun play(buzz: Buzz) {
        if (!enabled()) return
        val motor = vibrator ?: return viewFeedback(buzz)
        val pattern = BuzzPattern.of(buzz)
        val effect = if (Build.VERSION.SDK_INT >= 29 && pattern.predefined >= 0) {
            VibrationEffect.createPredefined(pattern.predefined)
        } else {
            VibrationEffect.createWaveform(pattern.timings, -1)
        }
        runCatching { motor.vibrate(effect) }.onFailure { viewFeedback(buzz) }
    }

    private fun viewFeedback(buzz: Buzz) {
        view.performHapticFeedback(
            when (buzz) {
                Buzz.REJECT -> HapticFeedbackConstants.LONG_PRESS
                else -> HapticFeedbackConstants.VIRTUAL_KEY
            },
        )
    }
}

@Composable
fun rememberHaptics(enabled: Boolean): Haptics {
    val view = LocalView.current
    val context = LocalContext.current
    val on by rememberUpdatedState(enabled)
    return remember(view, context) { MotorHaptics(context.applicationContext, view) { on } }
}

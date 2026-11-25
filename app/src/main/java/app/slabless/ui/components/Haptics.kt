package app.slabless.ui.components

import android.os.Build
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalView

/** Short vibrations for moments the user may not be looking at the screen (eyes on the card). */
enum class Buzz {
    /** Very light: progress, e.g. one side of a tilt done. */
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
 * Android's built-in feedback effects, played on [view]. They're tuned to each phone's vibration
 * motor and follow the phone's own touch-vibration setting, so no VIBRATE permission is needed;
 * [enabled] is the app's own switch (Settings → Vibration).
 */
class ViewHaptics(private val view: View, private val enabled: () -> Boolean) : Haptics {
    override fun play(buzz: Buzz) {
        if (!enabled()) return
        when (buzz) {
            Buzz.TICK -> view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            Buzz.CONFIRM -> view.performHapticFeedback(
                if (Build.VERSION.SDK_INT >= 30) HapticFeedbackConstants.CONFIRM else HapticFeedbackConstants.VIRTUAL_KEY,
            )
            Buzz.REJECT -> view.performHapticFeedback(
                if (Build.VERSION.SDK_INT >= 30) HapticFeedbackConstants.REJECT else HapticFeedbackConstants.LONG_PRESS,
            )
            Buzz.DOUBLE -> {
                view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                view.postDelayed({ if (enabled()) view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY) }, DOUBLE_GAP_MS)
            }
        }
    }

    private companion object {
        const val DOUBLE_GAP_MS = 120L
    }
}

@Composable
fun rememberHaptics(enabled: Boolean): Haptics {
    val view = LocalView.current
    val on by rememberUpdatedState(enabled)
    return remember(view) { ViewHaptics(view) { on } }
}

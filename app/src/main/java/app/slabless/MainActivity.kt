package app.slabless

import android.content.Intent
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.DisposableEffect
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.slabless.data.grading.PreGradeNotifications
import app.slabless.theme.SlablessTheme
import kotlinx.coroutines.flow.MutableStateFlow
import app.slabless.ui.navigation.SlablessAppShell
import app.slabless.widget.BinderWidgetProvider
import dagger.hilt.android.AndroidEntryPoint
import androidx.compose.runtime.getValue

/**
 * The only Activity. Compose draws every screen inside it; navigation swaps composables
 * rather than starting new Activities.
 */
@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    private val viewModel: MainViewModel by viewModels()

    /** A pre-grade to open, from a tapped notification (handled once by the app shell). */
    private val openPreGrade = MutableStateFlow<Long?>(null)

    /** A card to open, from a tapped binder widget. */
    private val openCard = MutableStateFlow<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        val splash = installSplashScreen()
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) readOpenRequest(intent)
        // Keep the system splash up until the saved theme is known, so the first frame
        // is already in the right colours (no flash of the default theme). On Android 12+ also until the logo's
        // launch animation (card pops out of the case, ~850 ms) has played, so it isn't cut off mid-move.
        val shown = SystemClock.uptimeMillis()
        val animated = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && savedInstanceState == null
        splash.setKeepOnScreenCondition {
            viewModel.themeSelection.value == null || (animated && SystemClock.uptimeMillis() - shown < SPLASH_POP_MS)
        }

        setContent {
            val selection by viewModel.themeSelection.collectAsStateWithLifecycle()
            val current = selection ?: return@setContent
            val palette = current.palette(isSystemInDarkTheme())

            // Status/navigation bar icons must be light on dark themes and dark on light ones.
            DisposableEffect(palette.isDark) {
                val style = if (palette.isDark) {
                    SystemBarStyle.dark(Color.TRANSPARENT)
                } else {
                    SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
                }
                enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
                onDispose {}
            }

            val open by openPreGrade.collectAsStateWithLifecycle()
            val card by openCard.collectAsStateWithLifecycle()
            SlablessTheme(palette) {
                SlablessAppShell(
                    openPreGrade = open, onOpenedPreGrade = { openPreGrade.value = null },
                    openCard = card, onOpenedCard = { openCard.value = null },
                )
            }
        }
    }

    /** A notification tapped while the app is open ("singleTop": this activity, not a second one). */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        readOpenRequest(intent)
    }

    private fun readOpenRequest(intent: Intent?) {
        val id = intent?.getLongExtra(PreGradeNotifications.EXTRA_PRE_GRADE_ID, -1L) ?: -1L
        if (id > 0) openPreGrade.value = id
        intent?.getStringExtra(BinderWidgetProvider.EXTRA_CARD_ID)?.let { openCard.value = it }
    }

    /** Leaving the app: binder widgets pick up new cards, binders and the theme now rather than at their next update. */
    override fun onStop() {
        super.onStop()
        BinderWidgetProvider.refreshAll(this)
    }
}

/** How long the launch animation runs: 400 ms in the case, then a 450 ms pop (`splash_logo_animated.xml`). */
private const val SPLASH_POP_MS = 850L

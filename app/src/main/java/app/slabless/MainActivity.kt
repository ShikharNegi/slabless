package app.slabless

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.DisposableEffect
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.slabless.theme.SlablessTheme
import app.slabless.ui.navigation.SlablessAppShell
import dagger.hilt.android.AndroidEntryPoint
import androidx.compose.runtime.getValue

/**
 * The only Activity. Compose draws every screen inside it; navigation swaps composables
 * rather than starting new Activities.
 */
@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    private val viewModel: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        val splash = installSplashScreen()
        super.onCreate(savedInstanceState)
        // Keep the system splash up until the saved theme is known, so the first frame
        // is already in the right colours (no flash of the default theme).
        splash.setKeepOnScreenCondition { viewModel.themeSelection.value == null }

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

            SlablessTheme(palette) { SlablessAppShell() }
        }
    }
}

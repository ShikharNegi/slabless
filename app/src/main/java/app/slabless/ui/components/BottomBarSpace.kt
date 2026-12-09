package app.slabless.ui.components

import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Room to leave at the bottom of a scrolling screen for the floating bar (and Android's navigation area under it).
 *
 * The bar floats over the screen instead of taking space below it, so a list would otherwise end behind the bar.
 * Screens add this as bottom content padding: the list still scrolls under the bar, but its last item can come fully
 * above it. 0 on screens without the bar (the app shell pads those itself).
 */
val LocalBottomBarSpace = staticCompositionLocalOf { 0.dp }

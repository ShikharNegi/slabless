package app.slabless.ui.navigation

import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.slabless.theme.SlablessColors
import app.slabless.theme.SlablessTheme
import dev.chrisbanes.haze.HazeInput
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.blur.HazeBlurStyle
import dev.chrisbanes.haze.blur.hazeBlur

/** The floating bar's own height; screens under it leave [FloatingBar.space] free at the bottom of their lists. */
object FloatingBar {
    val Height: Dp = 68.dp
    val SideMargin: Dp = 16.dp
    /** Gap between the bar and Android's own navigation area (gesture handle or buttons). */
    val BottomMargin: Dp = 12.dp

    /** Bottom space a scrolling screen needs so its last item can scroll fully above the bar. */
    fun space(systemNavigation: Dp): Dp = systemNavigation + BottomMargin + Height + 12.dp
}

/**
 * The floating bottom bar (approved mockup, Dec 2026, "Option B"): a rounded bar of clear frosted glass hovering over
 * the screen, which scrolls on underneath it. Only the open tab has colour: a block in the theme's button colour.
 *
 * The glass: [hazeState] carries the screen drawn behind (the NavHost marks itself as the source), blurred here on
 * Android 12+ (RenderEffect). Older phones can't blur cheaply, so they get the same frost, a little more solid. The
 * frost never drops below about 55% (light) / 65% (dark), so the labels stay readable (4.5:1) whatever scrolls under.
 * [hazeState] null (screenshot tests): the frost alone.
 */
@Composable
fun FloatingNavBar(
    isSelected: (TopLevelDestination) -> Boolean,
    onSelect: (TopLevelDestination) -> Unit,
    hazeState: HazeState?,
    modifier: Modifier = Modifier,
) {
    val colors = SlablessTheme.colors
    val shape = RoundedCornerShape(22.dp)
    val blurs = hazeState != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    val style = remember(colors.isDark, colors.background) {
        HazeBlurStyle {
            blurRadius(20.dp)
            backgroundColor(colors.background)
            colorEffects(emptyList())
        }
    }
    Row(
        modifier
            .fillMaxWidth()
            .height(FloatingBar.Height)
            .clip(shape)
            .then(if (blurs) Modifier.hazeBlur(HazeInput.Sources(hazeState!!), style) else Modifier)
            .background(frost(colors, solid = !blurs))
            .border(1.dp, rim(colors), shape)
            .padding(6.dp)
            .selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        TopLevelDestination.entries.forEach { destination ->
            val on = isSelected(destination)
            val content = if (on) colors.onPrimary else colors.text
            Box(
                Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(16.dp))
                    .background(if (on) colors.primary else Color.Transparent)
                    .selectable(selected = on, role = Role.Tab, onClick = { onSelect(destination) }),
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(destination.icon, contentDescription = null, tint = content, modifier = Modifier.size(22.dp))
                    Spacer(Modifier.height(3.dp))
                    Text(
                        destination.label,
                        color = content,
                        fontSize = 12.sp,
                        lineHeight = 14.sp,
                        fontWeight = if (on) FontWeight.SemiBold else FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

/** Clear glass: white-ish frost on light themes, smoky grey on dark ones; no theme tint. */
private fun frost(colors: SlablessColors, solid: Boolean): Brush {
    val extra = if (solid) 0.18f else 0f
    return if (colors.isDark) {
        Brush.linearGradient(listOf(Color(0xFF28282E).copy(alpha = 0.70f + extra), Color(0xFF141418).copy(alpha = 0.66f + extra)))
    } else {
        Brush.linearGradient(listOf(Color.White.copy(alpha = 0.72f + extra), Color.White.copy(alpha = 0.55f + extra)))
    }
}

/** The glass's bright rim: strongest along the top edge. */
private fun rim(colors: SlablessColors): Brush = if (colors.isDark) {
    Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.22f), Color.White.copy(alpha = 0.08f)))
} else {
    Brush.verticalGradient(listOf(Color.White, Color.Black.copy(alpha = 0.10f)))
}

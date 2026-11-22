package app.slabless.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/**
 * The full Slabless token set as Compose colours. Material's ColorScheme can't express
 * everything (e.g. "accent as text" vs "accent as icon"), so screens read these via
 * [SlablessTheme.colors] whenever the distinction matters.
 */
@Immutable
data class SlablessColors(
    val isDark: Boolean,
    val background: Color,
    val surface: Color,
    val border: Color,
    val text: Color,
    val mutedText: Color,
    val primary: Color,
    val onPrimary: Color,
    val accent: Color,
    val accentText: Color,
    val success: Color,
    val successText: Color,
    val warning: Color,
    val warningText: Color,
)

fun Int.toColor(): Color = Color(0xFF000000.toInt() or this)

fun ThemePalette.toSlablessColors() = SlablessColors(
    isDark = isDark,
    background = background.toColor(),
    surface = surface.toColor(),
    border = border.toColor(),
    text = text.toColor(),
    mutedText = mutedText.toColor(),
    primary = primary.toColor(),
    onPrimary = onPrimary.toColor(),
    accent = accent.toColor(),
    accentText = accentText.toColor(),
    success = success.toColor(),
    successText = successText.toColor(),
    warning = warning.toColor(),
    warningText = warningText.toColor(),
)

/**
 * Maps tokens onto Material 3 roles. Key decision: M3 uses `primary` for text buttons
 * and other text, but our `primary` is a fill colour that is often unreadable as text,
 * so text-ish roles (secondary, tertiary, error) get the text-safe shades instead.
 */
fun ThemePalette.toColorScheme(): ColorScheme {
    val c = toSlablessColors()
    // The better-contrasting of our two neutrals, for content drawn on an accent/warning fill.
    fun onFill(fill: Int): Color =
        if (ColorMath.contrastRatio(fill, text) >= ColorMath.contrastRatio(fill, background)) c.text else c.background
    val onAccent = onFill(accentText)
    val onWarning = onFill(warningText)
    return if (isDark) {
        darkColorScheme(
            primary = c.primary, onPrimary = c.onPrimary,
            primaryContainer = c.primary, onPrimaryContainer = c.onPrimary,
            secondary = c.accentText, onSecondary = onAccent,
            secondaryContainer = c.border, onSecondaryContainer = c.text,
            tertiary = c.accentText, onTertiary = onAccent,
            background = c.background, onBackground = c.text,
            surface = c.surface, onSurface = c.text,
            surfaceVariant = c.surface, onSurfaceVariant = c.mutedText,
            surfaceContainerLowest = c.background, surfaceContainerLow = c.surface,
            surfaceContainer = c.surface, surfaceContainerHigh = c.surface, surfaceContainerHighest = c.border,
            surfaceTint = Color.Transparent,
            inverseSurface = c.text, inverseOnSurface = c.background, inversePrimary = c.accentText,
            outline = c.mutedText, outlineVariant = c.border,
            error = c.warningText, onError = onWarning,
            errorContainer = c.surface, onErrorContainer = c.warningText,
        )
    } else {
        lightColorScheme(
            primary = c.primary, onPrimary = c.onPrimary,
            primaryContainer = c.primary, onPrimaryContainer = c.onPrimary,
            secondary = c.accentText, onSecondary = onAccent,
            secondaryContainer = c.border, onSecondaryContainer = c.text,
            tertiary = c.accentText, onTertiary = onAccent,
            background = c.background, onBackground = c.text,
            surface = c.surface, onSurface = c.text,
            surfaceVariant = c.surface, onSurfaceVariant = c.mutedText,
            surfaceContainerLowest = c.surface, surfaceContainerLow = c.surface,
            surfaceContainer = c.surface, surfaceContainerHigh = c.background, surfaceContainerHighest = c.border,
            surfaceTint = Color.Transparent,
            inverseSurface = c.text, inverseOnSurface = c.background, inversePrimary = c.primary,
            outline = c.mutedText, outlineVariant = c.border,
            error = c.warningText, onError = onWarning,
            errorContainer = c.surface, onErrorContainer = c.warningText,
        )
    }
}

private val SlablessTypography = Typography().run {
    copy(
        headlineSmall = headlineSmall.copy(fontWeight = FontWeight.SemiBold),
        titleLarge = titleLarge.copy(fontWeight = FontWeight.SemiBold),
        titleMedium = titleMedium.copy(fontWeight = FontWeight.SemiBold),
        labelLarge = labelLarge.copy(fontWeight = FontWeight.SemiBold, fontSize = 15.sp),
    )
}

/** Fallback so previews and tests that forget to wrap in SlablessTheme fail loudly. */
private val LocalSlablessColors = staticCompositionLocalOf<SlablessColors> {
    error("SlablessColors not provided; wrap content in SlablessTheme")
}

@Composable
fun SlablessTheme(palette: ThemePalette, content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalSlablessColors provides palette.toSlablessColors()) {
        MaterialTheme(colorScheme = palette.toColorScheme(), typography = SlablessTypography, content = content)
    }
}

object SlablessTheme {
    val colors: SlablessColors
        @Composable get() = LocalSlablessColors.current
}

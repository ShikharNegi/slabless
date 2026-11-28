package app.slabless.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.slabless.R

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

/** Text face: bundled (OFL, licences in assets/licenses) so the app looks the same offline on every phone. */
val InterFamily = FontFamily(
    Font(R.font.inter_regular, FontWeight.Normal),
    Font(R.font.inter_medium, FontWeight.Medium),
    Font(R.font.inter_semibold, FontWeight.SemiBold),
)

/** Figures: prices, collector numbers, grades and measurements, so they line up in columns. */
val MonoFamily = FontFamily(
    Font(R.font.jetbrains_mono_regular, FontWeight.Normal),
    Font(R.font.jetbrains_mono_medium, FontWeight.Medium),
    Font(R.font.jetbrains_mono_semibold, FontWeight.SemiBold),
)

/** The same style in the figures face. */
fun TextStyle.mono() = copy(fontFamily = MonoFamily)

// Inter everywhere, no extra letter spacing, nothing heavier than semibold. (Inter's "tnum" also widens hyphens, so
// figures that must line up use [mono] instead.)
private fun TextStyle.inter(weight: FontWeight) =
    copy(fontFamily = InterFamily, fontWeight = weight, letterSpacing = 0.sp)

private val SlablessTypography = Typography().run {
    copy(
        displayLarge = displayLarge.inter(FontWeight.Normal),
        displayMedium = displayMedium.inter(FontWeight.Normal),
        displaySmall = displaySmall.inter(FontWeight.Normal),
        headlineLarge = headlineLarge.inter(FontWeight.SemiBold),
        headlineMedium = headlineMedium.inter(FontWeight.SemiBold),
        headlineSmall = headlineSmall.inter(FontWeight.SemiBold),
        titleLarge = titleLarge.inter(FontWeight.SemiBold),
        titleMedium = titleMedium.inter(FontWeight.SemiBold),
        titleSmall = titleSmall.inter(FontWeight.Medium),
        bodyLarge = bodyLarge.inter(FontWeight.Normal),
        bodyMedium = bodyMedium.inter(FontWeight.Normal),
        bodySmall = bodySmall.inter(FontWeight.Normal),
        labelLarge = labelLarge.inter(FontWeight.SemiBold).copy(fontSize = 15.sp),
        labelMedium = labelMedium.inter(FontWeight.Medium),
        labelSmall = labelSmall.inter(FontWeight.Medium),
    )
}

// Text fields 8, chips and menus 10, cards 12, sheets 16.
private val SlablessShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(12.dp),
    large = RoundedCornerShape(16.dp),
)

/** Fallback so previews and tests that forget to wrap in SlablessTheme fail loudly. */
private val LocalSlablessColors = staticCompositionLocalOf<SlablessColors> {
    error("SlablessColors not provided; wrap content in SlablessTheme")
}

@Composable
fun SlablessTheme(palette: ThemePalette, content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalSlablessColors provides palette.toSlablessColors()) {
        MaterialTheme(colorScheme = palette.toColorScheme(), typography = SlablessTypography, shapes = SlablessShapes, content = content)
    }
}

object SlablessTheme {
    val colors: SlablessColors
        @Composable get() = LocalSlablessColors.current
}

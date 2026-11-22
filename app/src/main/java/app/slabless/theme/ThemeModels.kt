package app.slabless.theme

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

// ---- JSON shape of assets/themes.json (kotlinx.serialization ≈ Jackson DTOs) ----

@Serializable
data class ThemeCatalogJson(
    val schemaVersion: Int,
    val themes: List<ThemeJson>,
)

@Serializable
data class ThemeJson(
    val id: String,
    val number: String? = null,
    val name: String,
    val tier: ThemeTier,
    val variants: ThemeVariantsJson,
)

@Serializable
data class ThemeVariantsJson(
    val light: PaletteJson? = null,
    val dark: PaletteJson? = null,
)

@Serializable
data class PaletteJson(
    val background: String,
    val surface: String,
    val border: String,
    val text: String,
    val mutedText: String,
    val primary: String,
    val onPrimary: String,
    val accent: String,
    val success: String,
    val warning: String,
    /** Hand-picked text shades for tokens whose raw colour is too faint as text. */
    val textOverrides: Map<String, String> = emptyMap(),
)

@Serializable
enum class ThemeTier {
    @SerialName("base") BASE,
    @SerialName("fun") FUN,
}

// ---- Resolved, validated model used by the app ----

/**
 * One fully resolved variant. Colours are packed 0xRRGGBB ints so this class (and all
 * the contrast checks on it) can be unit-tested on the plain JVM.
 *
 * [accent], [success] and [warning] are the raw colours for fills and icons; the
 * `*Text` versions are guaranteed to reach 4.5:1 on both background and surface.
 * [text] and [mutedText] are already text-safe.
 */
data class ThemePalette(
    val isDark: Boolean,
    val background: Int,
    val surface: Int,
    val border: Int,
    val text: Int,
    val mutedText: Int,
    val primary: Int,
    val onPrimary: Int,
    val accent: Int,
    val success: Int,
    val warning: Int,
    val accentText: Int,
    val successText: Int,
    val warningText: Int,
)

data class ThemeDefinition(
    val id: String,
    /** Display number such as "258"; null for base themes. */
    val number: String?,
    val name: String,
    val tier: ThemeTier,
    val light: ThemePalette?,
    val dark: ThemePalette?,
) {
    init {
        require(light != null || dark != null) { "Theme $id has no variants" }
    }

    val isDarkOnly: Boolean get() = light == null
    val isLightOnly: Boolean get() = dark == null
    val variants: List<ThemePalette> get() = listOfNotNull(light, dark)

    /** Picks the variant for the requested mode, falling back to the only one available. */
    fun palette(dark: Boolean): ThemePalette =
        if (dark) this.dark ?: light!! else light ?: this.dark!!
}

/** User's light/dark preference. Single-variant themes ignore it. */
enum class Appearance { SYSTEM, LIGHT, DARK }

class ThemeCatalog(val themes: List<ThemeDefinition>) {
    init {
        require(themes.isNotEmpty()) { "Theme catalog is empty" }
        val duplicates = themes.groupBy { it.id }.filterValues { it.size > 1 }.keys
        require(duplicates.isEmpty()) { "Duplicate theme ids: $duplicates" }
        require(themes.any { it.id == DEFAULT_THEME_ID }) { "Missing default theme '$DEFAULT_THEME_ID'" }
    }

    val default: ThemeDefinition get() = byId(DEFAULT_THEME_ID)!!

    fun byId(id: String): ThemeDefinition? = themes.firstOrNull { it.id == id }

    companion object {
        const val DEFAULT_THEME_ID = "classic"
    }
}

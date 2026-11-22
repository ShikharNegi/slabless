package app.slabless.theme

import app.slabless.theme.ColorMath.ensureContrast
import app.slabless.theme.ColorMath.parseHex
import kotlinx.serialization.json.Json

/**
 * Turns the themes.json text into a validated [ThemeCatalog].
 *
 * Throws [IllegalArgumentException] for structural problems (bad hex, unknown schema,
 * duplicate ids). Contrast problems are fixed here rather than rejected: any text role
 * below 4.5:1 uses its `textOverrides` entry if it has one, otherwise a derived shade.
 */
object ThemeCatalogParser {

    const val SUPPORTED_SCHEMA_VERSION = 1

    private val TEXT_ROLES = setOf("text", "mutedText", "accent", "success", "warning")

    private val json = Json { ignoreUnknownKeys = true }

    fun parse(text: String): ThemeCatalog {
        val catalog = json.decodeFromString<ThemeCatalogJson>(text)
        require(catalog.schemaVersion == SUPPORTED_SCHEMA_VERSION) {
            "Unsupported themes.json schemaVersion ${catalog.schemaVersion}"
        }
        return ThemeCatalog(catalog.themes.map(::toDefinition))
    }

    private fun toDefinition(theme: ThemeJson): ThemeDefinition {
        require(theme.id.matches(Regex("^[a-z0-9_]+$"))) { "Invalid theme id \"${theme.id}\"" }
        return ThemeDefinition(
            id = theme.id,
            number = theme.number,
            name = theme.name,
            tier = theme.tier,
            light = theme.variants.light?.let { resolve(theme.id, it, isDark = false) },
            dark = theme.variants.dark?.let { resolve(theme.id, it, isDark = true) },
        )
    }

    private fun resolve(themeId: String, p: PaletteJson, isDark: Boolean): ThemePalette {
        val unknown = p.textOverrides.keys - TEXT_ROLES
        require(unknown.isEmpty()) { "Theme $themeId has textOverrides for non-text roles: $unknown" }

        val background = parseHex(p.background)
        val surface = parseHex(p.surface)
        val backdrops = listOf(background, surface)

        fun textSafe(role: String, raw: String): Int =
            ensureContrast(parseHex(p.textOverrides[role] ?: raw), backdrops)

        return ThemePalette(
            isDark = isDark,
            background = background,
            surface = surface,
            border = parseHex(p.border),
            text = textSafe("text", p.text),
            mutedText = textSafe("mutedText", p.mutedText),
            primary = parseHex(p.primary),
            onPrimary = ensureContrast(parseHex(p.onPrimary), listOf(parseHex(p.primary))),
            accent = parseHex(p.accent),
            success = parseHex(p.success),
            warning = parseHex(p.warning),
            accentText = textSafe("accent", p.accent),
            successText = textSafe("success", p.success),
            warningText = textSafe("warning", p.warning),
        )
    }
}

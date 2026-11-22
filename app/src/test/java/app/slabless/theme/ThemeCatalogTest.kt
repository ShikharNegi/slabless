package app.slabless.theme

import app.slabless.theme.ColorMath.MIN_ACCENT_WARNING_HUE_DISTANCE
import app.slabless.theme.ColorMath.MIN_TEXT_CONTRAST
import app.slabless.theme.ColorMath.contrastRatio
import app.slabless.theme.ColorMath.hueDistance
import app.slabless.theme.ColorMath.toHex
import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import java.io.File
import org.junit.Test

/**
 * Validates the shipped assets/themes.json. If a designer edits a colour so that any
 * text drops below 4.5:1, or a warning starts to clash with its accent, this fails.
 */
class ThemeCatalogTest {

    private val catalog: ThemeCatalog =
        ThemeCatalogParser.parse(File("src/main/assets/themes.json").readText())

    @Test
    fun `ships the base theme and all eight fun themes`() {
        assertThat(catalog.themes.map { it.id }).containsExactly(
            "classic", "tidepool", "spark", "ember", "phantom", "sprout", "moonlight", "fluff", "skyward",
        ).inOrder()
        assertThat(catalog.default.tier).isEqualTo(ThemeTier.BASE)
        assertThat(catalog.themes.filter { it.tier == ThemeTier.FUN }.map { it.number })
            .containsExactly("258", "025", "006", "094", "001", "197", "133", "384")
    }

    @Test
    fun `dark-only themes have no light variant and the rest have both`() {
        val darkOnly = catalog.themes.filter { it.isDarkOnly }.map { it.id }
        assertThat(darkOnly).containsExactly("phantom", "moonlight", "skyward")
        catalog.themes.filterNot { it.isDarkOnly }.forEach {
            assertWithMessage(it.id).that(it.light).isNotNull()
            assertWithMessage(it.id).that(it.dark).isNotNull()
        }
    }

    @Test
    fun `every text colour meets WCAG AA on background and surface`() {
        forEachVariant { label, p ->
            mapOf(
                "text" to p.text,
                "mutedText" to p.mutedText,
                "accentText" to p.accentText,
                "successText" to p.successText,
                "warningText" to p.warningText,
            ).forEach { (role, color) ->
                listOf("background" to p.background, "surface" to p.surface).forEach { (bgName, bg) ->
                    assertWithMessage("$label $role ${toHex(color)} on $bgName ${toHex(bg)}")
                        .that(contrastRatio(color, bg)).isAtLeast(MIN_TEXT_CONTRAST)
                }
            }
            assertWithMessage("$label onPrimary on primary")
                .that(contrastRatio(p.onPrimary, p.primary)).isAtLeast(MIN_TEXT_CONTRAST)
        }
    }

    @Test
    fun `no theme uses a derived colour where the JSON value would have passed`() {
        // Guards against the loader silently rewriting colours that were already fine.
        forEachVariant { label, p ->
            if (ColorMath.minContrast(p.accent, listOf(p.background, p.surface)) >= MIN_TEXT_CONTRAST) {
                assertWithMessage(label).that(p.accentText).isEqualTo(p.accent)
            }
        }
    }

    @Test
    fun `warning never clashes with the accent`() {
        forEachVariant { label, p ->
            assertWithMessage("$label accent ${toHex(p.accentText)} vs warning ${toHex(p.warningText)}")
                .that(hueDistance(p.accentText, p.warningText)).isAtLeast(MIN_ACCENT_WARNING_HUE_DISTANCE)
            assertWithMessage("$label raw accent vs raw warning")
                .that(hueDistance(p.accent, p.warning)).isAtLeast(MIN_ACCENT_WARNING_HUE_DISTANCE)
        }
    }

    @Test
    fun `variants are flagged with the right darkness`() {
        forEachVariant { label, p ->
            val bgIsDark = ColorMath.relativeLuminance(p.background) < 0.18
            assertWithMessage(label).that(p.isDark).isEqualTo(bgIsDark)
        }
    }

    @Test
    fun `tidepool light uses its hand-picked accent text shade`() {
        val light = catalog.byId("tidepool")!!.light!!
        assertThat(toHex(light.accent)).isEqualTo("#C2560F")
        assertThat(toHex(light.accentText)).isEqualTo("#A8490B")
    }

    @Test
    fun `fun themes are shown with a three-digit number`() {
        catalog.themes.filter { it.tier == ThemeTier.FUN }.forEach {
            assertWithMessage(it.id).that(it.number).matches("^\\d{3}$")
        }
    }

    private fun forEachVariant(block: (String, ThemePalette) -> Unit) {
        catalog.themes.forEach { theme ->
            theme.light?.let { block("${theme.id}/light", it) }
            theme.dark?.let { block("${theme.id}/dark", it) }
        }
    }
}

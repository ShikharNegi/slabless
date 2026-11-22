package app.slabless.theme

import com.google.common.truth.Truth.assertThat
import org.junit.Assert.assertThrows
import org.junit.Test

class ThemeCatalogParserTest {

    private fun palette(
        accent: String = "#8A5A00",
        warning: String = "#B42318",
        overrides: String = "",
    ) = """{"background":"#F6F5F1","surface":"#FFFFFF","border":"#E4E2DC","text":"#17181C",
        "mutedText":"#5F6168","primary":"#F2C14E","onPrimary":"#15130D","accent":"$accent",
        "success":"#15803D","warning":"$warning"$overrides}"""

    private fun catalog(vararg themes: String, schema: Int = 1) =
        """{"schemaVersion":$schema,"themes":[${themes.joinToString(",")}]}"""

    private fun theme(id: String = "classic", light: String? = palette(), dark: String? = null, tier: String = "base") =
        """{"id":"$id","name":"$id","tier":"$tier","variants":{""" +
            listOfNotNull(light?.let { "\"light\":$it" }, dark?.let { "\"dark\":$it" }).joinToString(",") + "}}"

    @Test
    fun `parses a minimal catalog`() {
        val parsed = ThemeCatalogParser.parse(catalog(theme()))
        assertThat(parsed.default.id).isEqualTo("classic")
        assertThat(parsed.default.isLightOnly).isTrue()
        assertThat(parsed.default.light!!.accentText).isEqualTo(0x8A5A00)
    }

    @Test
    fun `derives a darker text shade when accent is too light`() {
        val parsed = ThemeCatalogParser.parse(catalog(theme(light = palette(accent = "#F2C14E"))))
        val p = parsed.default.light!!
        assertThat(p.accent).isEqualTo(0xF2C14E)
        assertThat(p.accentText).isNotEqualTo(0xF2C14E)
        assertThat(ColorMath.minContrast(p.accentText, listOf(p.background, p.surface))).isAtLeast(4.5)
    }

    @Test
    fun `explicit text override wins over derivation`() {
        val parsed = ThemeCatalogParser.parse(
            catalog(theme(light = palette(accent = "#F2C14E", overrides = ""","textOverrides":{"accent":"#6B4500"}"""))),
        )
        assertThat(parsed.default.light!!.accentText).isEqualTo(0x6B4500)
    }

    @Test
    fun `a failing override is still corrected`() {
        val parsed = ThemeCatalogParser.parse(
            catalog(theme(light = palette(overrides = ""","textOverrides":{"accent":"#FFE9A0"}"""))),
        )
        val p = parsed.default.light!!
        assertThat(ColorMath.minContrast(p.accentText, listOf(p.background, p.surface))).isAtLeast(4.5)
    }

    @Test
    fun `rejects overrides for non-text roles`() {
        assertThrows(IllegalArgumentException::class.java) {
            ThemeCatalogParser.parse(catalog(theme(light = palette(overrides = ""","textOverrides":{"primary":"#000000"}"""))))
        }
    }

    @Test
    fun `rejects malformed colours`() {
        assertThrows(IllegalArgumentException::class.java) {
            ThemeCatalogParser.parse(catalog(theme(light = palette(accent = "orange"))))
        }
    }

    @Test
    fun `rejects unknown schema version`() {
        assertThrows(IllegalArgumentException::class.java) {
            ThemeCatalogParser.parse(catalog(theme(), schema = 2))
        }
    }

    @Test
    fun `rejects duplicate ids, missing default and themes without variants`() {
        assertThrows(IllegalArgumentException::class.java) {
            ThemeCatalogParser.parse(catalog(theme(), theme()))
        }
        assertThrows(IllegalArgumentException::class.java) {
            ThemeCatalogParser.parse(catalog(theme(id = "other")))
        }
        assertThrows(IllegalArgumentException::class.java) {
            ThemeCatalogParser.parse(catalog(theme(light = null, dark = null)))
        }
    }

    @Test
    fun `palette falls back to the only variant`() {
        val darkOnly = ThemeCatalogParser.parse(catalog(theme(), theme(id = "night", light = null, dark = palette()))).byId("night")!!
        assertThat(darkOnly.isDarkOnly).isTrue()
        assertThat(darkOnly.palette(dark = false)).isSameInstanceAs(darkOnly.dark)
    }
}

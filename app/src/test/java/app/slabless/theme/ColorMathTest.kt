package app.slabless.theme

import com.google.common.truth.Truth.assertThat
import org.junit.Assert.assertThrows
import org.junit.Test

class ColorMathTest {

    @Test
    fun `black on white is 21 to 1`() {
        assertThat(ColorMath.contrastRatio(0x000000, 0xFFFFFF)).isWithin(0.01).of(21.0)
        assertThat(ColorMath.contrastRatio(0xFFFFFF, 0xFFFFFF)).isWithin(0.0001).of(1.0)
    }

    @Test
    fun `contrast matches a known reference value`() {
        // #767676 on white is the classic "just passes AA" grey (4.54:1).
        assertThat(ColorMath.contrastRatio(0x767676, 0xFFFFFF)).isWithin(0.01).of(4.54)
    }

    @Test
    fun `parseHex accepts only #RRGGBB`() {
        assertThat(ColorMath.parseHex("#F2c14E")).isEqualTo(0xF2C14E)
        assertThrows(IllegalArgumentException::class.java) { ColorMath.parseHex("F2C14E") }
        assertThrows(IllegalArgumentException::class.java) { ColorMath.parseHex("#FFF") }
        assertThrows(IllegalArgumentException::class.java) { ColorMath.parseHex("#GGGGGG") }
    }

    @Test
    fun `oklch round trip is lossless within one step`() {
        listOf(0x5DB7E8, 0xC2560F, 0x15803D, 0x000000, 0xFFFFFF, 0x8B5CF6).forEach { rgb ->
            val back = ColorMath.fromOklch(ColorMath.toOklch(rgb))
            listOf(16, 8, 0).forEach { shift ->
                val diff = ((rgb shr shift) and 0xFF) - ((back shr shift) and 0xFF)
                assertThat(kotlin.math.abs(diff)).isAtMost(1)
            }
        }
    }

    @Test
    fun `ensureContrast leaves passing colours alone`() {
        assertThat(ColorMath.ensureContrast(0x17181C, listOf(0xFFFFFF))).isEqualTo(0x17181C)
    }

    @Test
    fun `ensureContrast darkens on light backgrounds and keeps the hue`() {
        val raw = 0xF2C14E // gold: ~1.7:1 on white
        val fixed = ColorMath.ensureContrast(raw, listOf(0xFFFFFF, 0xF6F5F1))
        assertThat(ColorMath.minContrast(fixed, listOf(0xFFFFFF, 0xF6F5F1))).isAtLeast(4.5)
        assertThat(ColorMath.relativeLuminance(fixed)).isLessThan(ColorMath.relativeLuminance(raw))
        assertThat(ColorMath.hueDistance(raw, fixed)).isLessThan(15.0)
    }

    @Test
    fun `ensureContrast lightens on dark backgrounds`() {
        val raw = 0x8A5A00
        val fixed = ColorMath.ensureContrast(raw, listOf(0x0F1115, 0x1A1D24))
        assertThat(ColorMath.minContrast(fixed, listOf(0x0F1115, 0x1A1D24))).isAtLeast(4.5)
        assertThat(ColorMath.relativeLuminance(fixed)).isGreaterThan(ColorMath.relativeLuminance(raw))
    }

    @Test
    fun `hue distance wraps around 360`() {
        val red = 0xFF0000
        assertThat(ColorMath.hueDistance(red, red)).isWithin(0.001).of(0.0)
        assertThat(ColorMath.hueDistance(0xFF0040, 0xFF4000)).isLessThan(60.0)
    }
}

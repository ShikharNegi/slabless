package app.slabless.theme

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cbrt
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.sin

/**
 * Pure colour maths on packed 0xRRGGBB ints, kept free of Android/Compose types so it
 * runs in plain JVM unit tests.
 *
 * - WCAG 2.x relative luminance and contrast ratio, the measure behind the 4.5:1 rule.
 * - OKLCH, a perceptual colour space, used to judge hue clashes and to darken or
 *   lighten a colour without shifting its perceived hue.
 */
object ColorMath {

    const val MIN_TEXT_CONTRAST = 4.5

    /** Minimum OKLCH hue distance between a theme's accent and warning colours. */
    const val MIN_ACCENT_WARNING_HUE_DISTANCE = 30.0

    private val HEX = Regex("^#[0-9A-Fa-f]{6}$")

    /** Parses "#RRGGBB" into 0xRRGGBB. */
    fun parseHex(hex: String): Int {
        require(HEX.matches(hex)) { "Expected a colour like #1A2B3C, got \"$hex\"" }
        return hex.substring(1).toInt(16)
    }

    fun toHex(rgb: Int): String = "#%06X".format(rgb and 0xFFFFFF)

    fun relativeLuminance(rgb: Int): Double {
        val r = srgbToLinear(((rgb shr 16) and 0xFF) / 255.0)
        val g = srgbToLinear(((rgb shr 8) and 0xFF) / 255.0)
        val b = srgbToLinear((rgb and 0xFF) / 255.0)
        return 0.2126 * r + 0.7152 * g + 0.0722 * b
    }

    fun contrastRatio(a: Int, b: Int): Double {
        val la = relativeLuminance(a)
        val lb = relativeLuminance(b)
        return (maxOf(la, lb) + 0.05) / (minOf(la, lb) + 0.05)
    }

    /** Lowest contrast of [foreground] against any of [backgrounds]. */
    fun minContrast(foreground: Int, backgrounds: List<Int>): Double =
        backgrounds.minOf { contrastRatio(foreground, it) }

    /**
     * Returns [color] unchanged if it already reaches [minRatio] against every background;
     * otherwise walks its OKLCH lightness towards black (light backgrounds) or white (dark
     * backgrounds), keeping its hue, until it does. Falls back to pure black/white.
     */
    fun ensureContrast(color: Int, backgrounds: List<Int>, minRatio: Double = MIN_TEXT_CONTRAST): Int {
        if (minContrast(color, backgrounds) >= minRatio) return color
        val darken = backgrounds.map(::relativeLuminance).average() > 0.18
        val start = toOklch(color)
        var l = start.l
        var chroma = start.c
        while (l in 0.0..1.0) {
            l += if (darken) -0.005 else 0.005
            chroma *= 0.995 // ease chroma off so the colour stays inside the sRGB gamut
            val candidate = fromOklch(Oklch(l.coerceIn(0.0, 1.0), chroma, start.h))
            if (minContrast(candidate, backgrounds) >= minRatio) return candidate
        }
        return if (darken) 0x000000 else 0xFFFFFF
    }

    /** Smallest angle between two colours' OKLCH hues, in degrees (0..180). */
    fun hueDistance(a: Int, b: Int): Double {
        val d = abs(toOklch(a).h - toOklch(b).h) % 360.0
        return if (d > 180.0) 360.0 - d else d
    }

    data class Oklch(val l: Double, val c: Double, val h: Double)

    fun toOklch(rgb: Int): Oklch {
        val r = srgbToLinear(((rgb shr 16) and 0xFF) / 255.0)
        val g = srgbToLinear(((rgb shr 8) and 0xFF) / 255.0)
        val b = srgbToLinear((rgb and 0xFF) / 255.0)
        val l = cbrt(0.4122214708 * r + 0.5363325363 * g + 0.0514459929 * b)
        val m = cbrt(0.2119034982 * r + 0.6806995451 * g + 0.1073969566 * b)
        val s = cbrt(0.0883024619 * r + 0.2817188376 * g + 0.6299787005 * b)
        val okL = 0.2104542553 * l + 0.7936177850 * m - 0.0040720468 * s
        val okA = 1.9779984951 * l - 2.4285922050 * m + 0.4505937099 * s
        val okB = 0.0259040371 * l + 0.7827717662 * m - 0.8086757660 * s
        val hue = (Math.toDegrees(atan2(okB, okA)) + 360.0) % 360.0
        return Oklch(okL, hypot(okA, okB), hue)
    }

    fun fromOklch(c: Oklch): Int {
        val rad = Math.toRadians(c.h)
        val a = c.c * cos(rad)
        val b = c.c * sin(rad)
        val l = (c.l + 0.3963377774 * a + 0.2158037573 * b).pow(3)
        val m = (c.l - 0.1055613458 * a - 0.0638541728 * b).pow(3)
        val s = (c.l - 0.0894841775 * a - 1.2914855480 * b).pow(3)
        val r = 4.0767416621 * l - 3.3077115913 * m + 0.2309699292 * s
        val g = -1.2684380046 * l + 2.6097574011 * m - 0.3413193965 * s
        val bl = -0.0041960863 * l - 0.7034186147 * m + 1.7076147010 * s
        return (channel(r) shl 16) or (channel(g) shl 8) or channel(bl)
    }

    private fun channel(linear: Double): Int =
        (linearToSrgb(linear.coerceIn(0.0, 1.0)) * 255.0 + 0.5).toInt().coerceIn(0, 255)

    private fun srgbToLinear(c: Double): Double =
        if (c <= 0.04045) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)

    private fun linearToSrgb(c: Double): Double =
        if (c <= 0.0031308) c * 12.92 else 1.055 * c.pow(1.0 / 2.4) - 0.055
}

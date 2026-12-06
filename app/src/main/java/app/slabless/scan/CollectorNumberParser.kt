package app.slabless.scan

/**
 * Finds the collector number in OCR output.
 *
 * Handles regular numbers ("125/197", "025/165"), subset numbers ("TG12/TG30",
 * "GG01/GG70", "SV049/SV094", "RC5/RC32"), black-star promos ("SWSH123", "SVP 049"),
 * and the usual OCR slips inside the digits: O→0, I/l/|→1, S→5, B→8, Z→2.
 */
object CollectorNumberParser {

    /** Subset prefixes that really are letters. Longest first so "SWSH" wins over "SW". */
    private val SUBSET_PREFIXES = listOf("TG", "GG", "SV", "RC", "H")

    private val PROMO_PREFIXES = listOf("SWSH", "HGSS", "SVP", "SM", "XY", "BW", "DP", "MEP")

    private const val DIGITISH = "0-9OoIl|SsBZ"

    private val SLASHED = Regex(
        // Not preceded by another "x/" and not followed by "/y": rejects dates like 12/30/2023. Letters may touch
        // it: newer cards print the set code and a language box just before the number ("CRI EN 119/086"), and
        // they're read glued on ("CRI19/086", "PBLa g15/084").
        "(?<![0-9/])([A-Z]{0,2}[$DIGITISH]{1,3})\\s*/\\s*([A-Z]{0,2}[$DIGITISH]{2,3})(?![0-9])(?!\\s*/)",
    )

    /** Language codes printed between a promo's prefix and its number ("MEP EN 057" on MEP promos, Dec 2026). */
    private val LANGUAGE_CODES = listOf("EN", "DE", "FR", "IT", "ES", "PT", "NL", "PL", "JP", "JA", "KO", "ZH")

    private val PROMO = Regex(
        "(?<![A-Za-z0-9])(${PROMO_PREFIXES.joinToString("|")})\\s?-?\\s?(?:(?:${LANGUAGE_CODES.joinToString("|")})\\s?)?([$DIGITISH]{2,3})(?![0-9A-Z])",
    )

    fun parse(lines: List<TextLine>): CollectorNumber? {
        // The number is printed near the bottom; prefer the lowest plausible match.
        val sorted = lines.sortedByDescending { it.top }
        sorted.forEach { line -> parseSlashed(line.text)?.let { return it } }
        sorted.forEach { line -> parsePromo(line.text)?.let { return it } }
        return null
    }

    fun parse(text: String): CollectorNumber? = parseSlashed(text) ?: parsePromo(text)

    private fun parseSlashed(text: String): CollectorNumber? =
        SLASHED.findAll(text).firstNotNullOfOrNull { m ->
            // A set code read glued on ("CRI19"): the digits at its end are the number. A digit lost to the code
            // ("119" read as "19") is found again by the lookup, which also tries numbers ending in what was read.
            val number = normalizeToken(m.groupValues[1])
                ?: m.groupValues[1].takeLastWhile(Char::isDigit).takeIf { it.isNotEmpty() }
                ?: return@firstNotNullOfOrNull null
            val total = normalizeToken(m.groupValues[2]) ?: return@firstNotNullOfOrNull null
            CollectorNumber(number, total).takeIf(::isPlausible)
        }

    private fun parsePromo(text: String): CollectorNumber? =
        PROMO.findAll(text.uppercase()).firstNotNullOfOrNull { m ->
            // "SMOOTH" in an ability's name isn't promo "SM00": a real digit, and not running into a word
            if (m.groupValues[2].none(Char::isDigit)) return@firstNotNullOfOrNull null
            val digits = fixDigits(m.groupValues[2]) ?: return@firstNotNullOfOrNull null
            CollectorNumber(m.groupValues[1] + digits, null)
        }

    /** Splits a known letter prefix off, then repairs the digit part. Null if not a number. */
    private fun normalizeToken(raw: String): String? {
        val upper = raw.uppercase()
        val prefix = SUBSET_PREFIXES.firstOrNull { p ->
            // Repair the digit part from the raw text: uppercasing would turn a misread "l" into "L".
            val rest = if (upper.startsWith(p)) raw.substring(p.length) else ""
            rest.isNotEmpty() && fixDigits(rest) != null &&
                // A lone "S"/"B"/"O" etc. at the start is a misread digit, not a prefix.
                rest.any { it.isDigit() }
        }
        return if (prefix != null) {
            prefix + fixDigits(raw.substring(prefix.length))!!
        } else {
            fixDigits(raw)
        }
    }

    private fun fixDigits(s: String): String? {
        val fixed = s.map {
            when (it) {
                'O', 'o' -> '0'
                'I', 'l', '|' -> '1'
                'S', 's' -> '5'
                'B' -> '8'
                'Z' -> '2'
                else -> it
            }
        }.joinToString("")
        return fixed.takeIf { it.isNotEmpty() && it.all(Char::isDigit) }
    }

    private fun isPlausible(c: CollectorNumber): Boolean {
        val total = c.numericTotal
        val number = c.number.toIntOrNull()
        if (total != null) {
            if (total !in 10..400) return false
            // Secret rares go past the total, but not wildly.
            if (number != null && (number < 1 || number > total + 150)) return false
        }
        // Subset numbers must have a matching subset total ("TG12/TG30"), not "TG12/197".
        val numberPrefix = c.number.takeWhile { it.isLetter() }
        val totalPrefix = c.printedTotal.orEmpty().takeWhile { it.isLetter() }
        return numberPrefix == totalPrefix
    }
}

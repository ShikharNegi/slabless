package app.slabless.scan

/**
 * Guesses the card name: the tallest text line in the top part of the card that isn't
 * one of the fixed labels printed around it (stage, HP, card type).
 */
object CardNameGuesser {

    private val LABELS = Regex(
        "^(BASIC|STAGE\\s*[12I]|VSTAR|VMAX|TRAINER|SUPPORTER|ITEM|STADIUM|TOOL|ENERGY|" +
            "SPECIAL ENERGY|POKEMON TOOL|TERA|ACE SPEC|RULE|EVOLVES FROM.*|PUT .*|HP\\s*\\d*)$",
        RegexOption.IGNORE_CASE,
    )
    private val TRAILING_HP = Regex("\\s*(HP)?\\s*\\d{2,3}\\s*(HP)?$", RegexOption.IGNORE_CASE)

    fun guess(lines: List<TextLine>): String? {
        if (lines.isEmpty()) return null
        val top = lines.minOf { it.top }
        val bottom = lines.maxOf { it.top + it.height }
        val cutoff = top + (bottom - top) * 0.3
        return lines
            .filter { it.top <= cutoff }
            .map { it.copy(text = it.text.replace(TRAILING_HP, "").trim()) }
            .filter { line ->
                line.text.count(Char::isLetter) >= 3 &&
                    !LABELS.matches(line.text) &&
                    CollectorNumberParser.parse(line.text) == null
            }
            .maxByOrNull { it.height }
            ?.text
    }
}

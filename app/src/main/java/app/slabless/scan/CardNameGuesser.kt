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
            ?.let(::tidy)
    }

    /**
     * The card-type mark after a name is printed as a stylised logo that the text reader often joins onto the
     * name ("Greninjaex" for "Greninja ex"): split it off again. These are the game's card-type terms, never
     * part of a creature's name in capitals ("GX", "V", ...); lower-case "ex" could end a name, so the lookup
     * also tries the joined spelling when the split one finds nothing ([joined]).
     */
    fun tidy(name: String): String = name.trim().replace(GLUED_SUFFIX, "$1 $2")

    /** The name as read before [tidy] split a card-type mark off it, or null if it didn't. */
    fun joined(name: String): String? = SPLIT_SUFFIX.find(name)?.let { name.removeRange(it.range.first, it.range.first + 1) }

    /**
     * The name for a name search with stray reads around it dropped: words without letters (HP figures, energy
     * symbols read as "@" or "4") at either end, and symbols stuck to the ends ("Voltfang:"). Null if that changes
     * nothing or leaves no name.
     */
    fun searchName(name: String): String? {
        val words = name.trim().split(Regex("\\s+")).map { it.trim { c -> !c.isLetterOrDigit() } }
        val kept = words.dropWhile { w -> w.none(Char::isLetter) }.dropLastWhile { w -> w.none(Char::isLetter) }
        return kept.joinToString(" ").takeIf { it.count(Char::isLetter) >= 3 && it != name.trim() }
    }

    private val GLUED_SUFFIX = Regex("([a-z])(ex|EX|GX|VMAX|VSTAR|V)$")
    private val SPLIT_SUFFIX = Regex(" (ex|EX|GX|VMAX|VSTAR|V)$")
}

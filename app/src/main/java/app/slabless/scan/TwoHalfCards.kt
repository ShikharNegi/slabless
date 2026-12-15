package app.slabless.scan

/**
 * Cards printed as two halves that make one picture side by side ("Sparkmouse & Voltfang LEGEND"; LEGEND is the card
 * type, always in capitals). Both halves have the same name, HP and attacks and are numbered one after the other. On
 * them the attacks, and on one half the name, run sideways: the text reader copes, but a sideways line is as tall as
 * it's long, so the name can't be told by its size ([CardNameGuesser] looks for the card type instead).
 */
object TwoHalfCards {
    private const val TYPE = "LEGEND"

    /** As read: its large decorated L is often lost or taken for another letter ("EGEND", "Z EGEND"). */
    private const val TYPE_READ = "[A-Z]?\\s?EGEND"

    /** Fewest letters before the card type that can be a name ("esLEGEND" is the end of one, not enough to search). */
    private const val MIN_LETTERS = 4

    private const val WORD = "[\\p{L}][\\p{L}'’.-]*"
    private val NAME = Regex("(?:($WORD)\\s*&\\s*)?($WORD?)\\s*$TYPE_READ(?![\\p{L}])")
    private val NOT_A_NAME = Regex("pok.mon", RegexOption.IGNORE_CASE)

    fun isOne(name: String): Boolean = name.trim().endsWith(" $TYPE")

    /**
     * The name in a line of text, wherever it's printed: the one or two words just before the card type ("attached to
     * Sparkmouse & Voltfang LEGEND." → "Sparkmouse & Voltfang LEGEND"). Without the "&" only the last word is sure to
     * be part of it. Null when there's none.
     */
    fun nameIn(line: String): String? = NAME.findAll(line).firstNotNullOfOrNull { m ->
        val (first, second) = m.destructured
        // "any Pokémon LEGEND": other cards' text about the type
        if (second.count(Char::isLetter) < MIN_LETTERS || NOT_A_NAME.matches(second)) return@firstNotNullOfOrNull null
        if (first.isEmpty()) "$second $TYPE" else "$first & $second $TYPE"
    }

    /** The best of several lines' names: both words rather than one, then the longest. */
    fun nameIn(lines: List<TextLine>): String? =
        lines.mapNotNull { nameIn(it.text) }.maxWithOrNull(compareBy({ '&' in it }, { it.length }))

    /** True for the card type on its own or with the last letters of the name ("esLEGEND"): not a name. */
    fun isOnlyType(line: String): Boolean = "EGEND" in line && nameIn(line) == null && line.count(Char::isLetter) < TYPE.length + MIN_LETTERS

    /**
     * How well a name read, possibly only its second word ("Voltfang LEGEND"), fits a two-half card's [name]: 0..1 by the
     * letters that differ, the card type left out (it would make any two of these cards look alike). Below a whole
     * name's 1. Null when either isn't such a name.
     */
    fun partialScore(read: String, name: String): Double? {
        if (!isOne(read) || !isOne(name)) return null
        val part = NameSimilarity.normalize(read.trim().removeSuffix(TYPE))
        val whole = NameSimilarity.normalize(name.trim().removeSuffix(TYPE))
        if (part.length < MIN_LETTERS || whole.isEmpty()) return null
        return PARTIAL * (1.0 - ScanEvidence.substringDistance(part, whole).toDouble() / part.length)
    }

    private const val PARTIAL = 0.97
}

package app.slabless.ui.grades

import java.text.Normalizer

/**
 * Grades search (approved mockup): filters the pre-grade list on the phone as you type. Every word typed has to appear
 * somewhere in what the row is about: the card's name, set name or code, collector number (also without its leading
 * zeros, "89" finds 089/197), the grade range, the date, the kind of check and the reasons ("whitening", "crease").
 * Case, accents and the dash in "9–10" don't matter.
 */
object GradeSearch {

    /** The list is short with fewer than this, so the box only shows from here on (or while something is typed). */
    const val SHOW_FROM = 4

    fun haystack(vararg parts: String?): String = normalize(parts.filterNotNull().joinToString(" "))

    fun matches(haystack: String, query: String): Boolean {
        val words = normalize(query).split(' ').filter { it.isNotEmpty() }
        return words.all { it in haystack }
    }

    fun filter(items: List<PreGradeListItem>, query: String): List<PreGradeListItem> =
        if (query.isBlank()) items else items.filter { matches(it.searchText, query) }

    /** "089" → "89", for a number typed without its zeros. */
    fun numberWithoutZeros(number: String): String = number.trimStart('0').ifEmpty { number }

    private fun normalize(s: String): String =
        Normalizer.normalize(s, Normalizer.Form.NFD)
            .replace(Regex("\\p{M}"), "")
            .lowercase()
            .replace(Regex("[–—−]"), "-")
            .replace(Regex("\\s+"), " ")
            .trim()
}

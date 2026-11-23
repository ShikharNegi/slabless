package app.slabless.data.cards

import app.slabless.scan.CollectorNumber
import app.slabless.scan.CollectorNumberParser

/**
 * What the user typed into card search, split into a name part and a collector-number part,
 * in any order: "greninja 100", "100 greninja", "greninja 100/086", "TG12", "charm 4/102".
 * Either part may be missing. A plain number ("100") has no printed total.
 */
data class SearchQuery(val name: String, val number: CollectorNumber?) {

    /** The number as an integer when it was typed without a total ("100"), else null. */
    val plainNumber: Int? get() = number?.takeIf { it.printedTotal == null }?.number?.toIntOrNull()

    val isEmpty: Boolean get() = name.isEmpty() && number == null

    companion object {
        /** "100/086", "100 / 086", "TG12/TG30". */
        private val SLASHED = Regex("(?<![A-Za-z0-9])[A-Za-z]{0,2}\\d{1,3}\\s*/\\s*[A-Za-z]{0,2}\\d{1,3}(?![A-Za-z0-9])")
        /** A plain number "100" or a code like "TG12", "SWSH123", "SVP049". */
        private val CODE = Regex("[A-Za-z]{0,4}\\d{1,4}")

        fun parse(text: String): SearchQuery {
            var rest = text.trim()
            var number: CollectorNumber? = null
            SLASHED.find(rest)?.let { m ->
                number = CollectorNumberParser.parse(m.value)
                if (number != null) rest = rest.removeRange(m.range)
            }
            val words = rest.split(Regex("\\s+")).filter { it.isNotEmpty() }.toMutableList()
            if (number == null) {
                val i = words.indexOfFirst { CODE.matches(it) }
                if (i >= 0) {
                    val token = words.removeAt(i)
                    number = CollectorNumberParser.parse(token) ?: CollectorNumber(token.uppercase(), null)
                }
            }
            return SearchQuery(words.joinToString(" "), number)
        }
    }
}

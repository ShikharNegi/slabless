package app.slabless.data.cards

import app.slabless.data.db.entity.SetEntity
import app.slabless.scan.NameSimilarity

/**
 * A search like "leafling ember" or "crown leafling": the card's name plus a word or two of its set's name (or the
 * set's code), at the start or the end. [name] is what's left for the card name, [sets] the sets those words fit.
 */
data class SetNameMatch(val name: String, val sets: List<SetEntity>) {

    companion object {
        /** At most this many sets are searched (each needs its card list, one request the first time). */
        const val MAX_SETS = 4
        /** Words shorter than this only match a set code exactly ("ex" mustn't pick every set with "Ex…" in it). */
        private const val MIN_PREFIX = 3

        /**
         * Splits [text] (no collector number) into card name + set words. Tries the most set words first (leaving at
         * least one for the name), at the end then at the start. Each set word has to begin a word of the set's name,
         * or a single word has to be the set's code. Null when no set fits. Newest sets first, [MAX_SETS] at most.
         */
        fun find(text: String, sets: List<SetEntity>): SetNameMatch? {
            val words = text.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
            if (words.size < 2 || sets.isEmpty()) return null
            val setWords = sets.associateWith { s -> s.name.split(Regex("[^\\p{L}\\p{N}]+")).map(NameSimilarity::normalize).filter { it.isNotEmpty() } }
            for (n in words.size - 1 downTo 1) {
                for (fromEnd in listOf(true, false)) {
                    val part = if (fromEnd) words.takeLast(n) else words.take(n)
                    val rest = if (fromEnd) words.dropLast(n) else words.drop(n)
                    val keys = part.map(NameSimilarity::normalize)
                    if (keys.any { it.isEmpty() }) continue
                    val fits = sets.filter { s -> fits(keys, setWords.getValue(s), s.abbreviation) }
                    if (fits.isNotEmpty()) {
                        val newest = fits.sortedWith(compareByDescending<SetEntity> { it.releaseDate ?: "" }.thenByDescending { it.listedAt })
                        return SetNameMatch(rest.joinToString(" "), newest.take(MAX_SETS))
                    }
                }
            }
            return null
        }

        private fun fits(keys: List<String>, setWords: List<String>, code: String?): Boolean {
            if (keys.size == 1 && code != null && keys[0] == NameSimilarity.normalize(code)) return true
            return keys.all { k -> k.length >= MIN_PREFIX && setWords.any { it.startsWith(k) } }
        }
    }
}

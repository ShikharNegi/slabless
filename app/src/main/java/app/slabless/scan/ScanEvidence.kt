package app.slabless.scan

/**
 * Everything the text reader saw on a card over the last few frames, to check candidate cards against: a card's
 * attacks, HP, illustrator and set code are read too, and they tell cards apart where the collector number and
 * name alone are misread (busy full-art print) or the same (a reprint). Matching allows read errors ("Ablity
 * Smooth Goat" for "Ability Smooth Coat").
 */
class ScanEvidence(
    lines: List<String>,
    /** The name guessed in each frame, most often first ("Zaper", "ZapCx" beside one frame's "Gap ex"). */
    val names: List<String> = emptyList(),
) {
    val lines: List<String> = lines.distinct()
    val isEmpty: Boolean get() = lines.isEmpty()

    /** Each line as letters and digits only, lower case ("Phantom Maze 130+" → "phantommaze130"). */
    private val squashed = this.lines.map(::squash).filter { it.isNotEmpty() }
    private val tokens = this.lines.flatMap { it.split(Regex("[^\\p{L}\\p{N}]+")) }.map { it.lowercase() }.filter { it.isNotEmpty() }.toSet()

    /**
     * How well [phrase] appears somewhere in what was read: 1 = exactly (inside a line, spaces and symbols ignored),
     * down to 0, by the fewest letters that would have to change. Phrases shorter than [MIN_FUZZY] letters must
     * appear as a whole word, or exactly inside a line when they are two words.
     */
    fun mention(phrase: String?): Double {
        val p = squash(phrase.orEmpty())
        if (p.isEmpty()) return 0.0
        if (p.length < MIN_FUZZY) {
            // a short name with its mark ("Zap ex" = "zapex") is read squashed into junk ("oAeZap eX"): two words
            // together are unlikely by chance, so they may sit inside a line; one short word must stand alone
            val words = phrase.orEmpty().trim().split(WORD_GAP).size
            val inside = words > 1 && p.length >= MIN_SHORT_PAIR && squashed.any { it.contains(p) }
            return if (inside || p in tokens || squashed.any { it == p }) 1.0 else 0.0
        }
        var best = 0.0
        for (s in squashed) {
            if (s.contains(p)) return 1.0
            best = maxOf(best, 1.0 - substringDistance(p, s).toDouble() / p.length)
        }
        return best.coerceAtLeast(0.0)
    }

    /** HP figures read ("HP 60", "60 HP", "HP60"), most often read first. */
    fun hpRead(): List<Int> = lines.flatMap { line -> HP.findAll(line).mapNotNull { m -> (m.groupValues[1] + m.groupValues[2]).toIntOrNull() } }
        .filter { it in HP_RANGE && it % 10 == 0 }
        .groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.map { it.key }

    /** True when [n] was read as a number on its own ("240", "HP240", "240HP"; HP on a card). */
    fun hasNumber(n: Int): Boolean {
        val s = n.toString()
        return tokens.any { t -> t == s || HP_MARKS.any { t == it + s || t == s + it } }
    }

    /**
     * Possible set codes: newer cards print one before the collector number ("CRI EN 119/086"), read glued to
     * what's around it ("JCRI19/086", "OPBLa g15/084"). Every 3-letter run of capitals on a line with a number in
     * it ("JCR", "CRI", "OPB", "PBL").
     */
    fun codeCandidates(): Set<String> = lines.filter { NUMBER_LINE.containsMatchIn(it) }.flatMap { line ->
        CAPITALS.findAll(line).flatMap { m -> m.value.windowed(CODE_LENGTH) }
    }.toSet()

    companion object {
        val EMPTY = ScanEvidence(emptyList())
        private const val MIN_FUZZY = 6
        private const val MIN_SHORT_PAIR = 4
        /** "HP" as printed in English, German, French, and the other three. */
        private val HP_MARKS = listOf("hp", "kp", "pv", "ps")
        private val HP = Regex("(?i)(?<![0-9])(\\d{2,3})\\s*(?:HP|KP|PV|PS)\\b|\\b(?:HP|KP|PV|PS)\\s*(\\d{2,3})(?![0-9])")
        private val HP_RANGE = 30..400
        private val WORD_GAP = Regex("[\\s-]+")
        private const val CODE_LENGTH = 3
        private val NUMBER_LINE = Regex("[0-9]\\s*/\\s*[0-9OoIl]")
        private val CAPITALS = Regex("[A-Z]{3,}")

        fun squash(text: String): String = text.filter(Char::isLetterOrDigit).lowercase()

        /** Fewest edits that turn [p] into some part of [s] (Sellers: free start and end in [s]). */
        fun substringDistance(p: String, s: String): Int {
            var prev = IntArray(s.length + 1) // row 0: a match may start anywhere in s
            for (i in 1..p.length) {
                val cur = IntArray(s.length + 1)
                cur[0] = i
                for (j in 1..s.length) {
                    val cost = if (p[i - 1] == s[j - 1]) 0 else 1
                    cur[j] = minOf(prev[j - 1] + cost, prev[j] + 1, cur[j - 1] + 1)
                }
                prev = cur
            }
            return prev.min()
        }
    }
}

/**
 * The lines read in the last [windowMs] (a card is in view for a few seconds; older lines may be another card's),
 * at most [maxLines] of the newest.
 */
class ScanEvidenceCollector(private val windowMs: Long = 5_000, private val maxLines: Int = 120) {
    private val seen = LinkedHashMap<String, Long>()
    private val names = ArrayList<Pair<String, Long>>()

    fun add(lines: List<TextLine>, now: Long) {
        lines.forEach { l -> l.text.trim().takeIf { it.isNotEmpty() }?.let { seen.remove(it); seen[it] = now } }
        CardNameGuesser.guess(lines)?.let { names += it to now }
        prune(now)
    }

    fun snapshot(now: Long): ScanEvidence {
        prune(now)
        val byCount = names.groupingBy { it.first }.eachCount().entries.sortedByDescending { it.value }.map { it.key }
        return ScanEvidence(seen.keys.toList(), byCount)
    }

    fun clear() {
        seen.clear()
        names.clear()
    }

    private fun prune(now: Long) {
        seen.entries.removeAll { now - it.value > windowMs }
        while (seen.size > maxLines) seen.remove(seen.keys.first())
        names.removeAll { now - it.second > windowMs }
    }
}

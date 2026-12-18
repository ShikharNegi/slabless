package app.slabless.data.cards

import app.slabless.data.remote.TcgdexApi
import app.slabless.data.remote.TcgdexCard
import app.slabless.data.remote.TcgdexSetBrief
import app.slabless.scan.ScanReading
import java.time.Clock
import java.time.Duration
import retrofit2.HttpException

/**
 * Finds a Japanese card on TCGdex's Japanese catalogue ([japanese], ids "ja@…", see `TcgdexCatalog`). Japanese cards
 * print the set code in a box before the number ("M1L 046/063"), and the code is TCGdex's set id: so the sets whose
 * printed total is the one read, narrowed by the code read (allowing the usual misreads, "MIL" for "M1L"), then that
 * number in each. Several sets share a total (M1L and M1S both print "/063"): without a code read, every one's card is
 * offered. With no number read, the name is searched.
 */
class JapaneseLookup(
    private val japanese: TcgdexApi,
    private val clock: Clock = Clock.systemUTC(),
) {
    private var setList: List<TcgdexSetBrief> = emptyList()
    private var listedAt = 0L

    /** The cards that fit; empty when nothing does. [lines] = the text read (the set code is looked for there). */
    suspend fun find(reading: ScanReading, lines: List<String>): List<TcgdexCard> {
        val number = reading.collectorNumber
        if (number != null) {
            val total = number.numericTotal
            val sets = sets().filter { s -> total == null || s.cardCount.official == total }
            val byCode = listOfNotNull(pickByCode(sets, lines, number.number))
            val tried = byCode.ifEmpty { if (total != null) sets.take(MAX_SETS) else emptyList() }
            val found = tried.mapNotNull { s -> notFoundAsNull { japanese.cardInSet(s.id, number.number) } }
            if (found.isNotEmpty()) return found
        }
        val name = reading.name?.takeIf { it.isNotBlank() } ?: return emptyList()
        return notFoundAsNull { japanese.searchByName("like:$name", perPage = NAME_RESULTS) }.orEmpty()
            .take(MAX_DETAILS).mapNotNull { notFoundAsNull { japanese.card(it.id) } }
    }

    /** The Japanese set list, asked again once a week (one request). */
    private suspend fun sets(): List<TcgdexSetBrief> {
        if (setList.isEmpty() || clock.millis() - listedAt > MAX_AGE.toMillis()) {
            setList = japanese.sets()
            listedAt = clock.millis()
        }
        return setList
    }

    private suspend fun <T> notFoundAsNull(block: suspend () -> T): T? = try {
        block()
    } catch (e: HttpException) {
        if (e.code() == 404) null else throw e
    }

    companion object {
        private val MAX_AGE: Duration = Duration.ofDays(7)
        /** Sets tried for a number when no code was read (sets sharing a printed total). */
        private const val MAX_SETS = 6
        private const val NAME_RESULTS = 30
        private const val MAX_DETAILS = 8
        private val TOKEN = Regex("[A-Za-z][A-Za-z0-9]{0,8}")

        /** Short letter-and-digit runs that could be the set code ("M1L", "SV8a", "MIL" misread). */
        fun codesIn(lines: List<String>): Set<String> =
            lines.flatMap { line -> TOKEN.findAll(line).map { it.value } }.filter { it.length in 2..9 }.toSet()

        /** A code read is the set's id once the letters OCR mixes up with digits are folded together. */
        fun sameCode(read: String, setId: String): Boolean = fold(read) == fold(setId.substringAfter('@'))

        /**
         * The set whose code was read, among [sets] (those printing the total read). The code is read off the line with
         * the number, and badly (owner's S24, Dec 18): the regulation mark glued on in front ("JM6", "JMO" for "M6"),
         * the number glued on behind ("JM6002/076"), and the white-on-black box losing letters ("OL", "DL" for
         * "M1L"). So each read run, without a leading letter and the number, is compared with each code, whole or its
         * end; the closest wins if it's within one letter and closer than every other set. Null: no clear code.
         * Only the lines with this card's number count (the previous card's may still be in the text window).
         */
        fun pickByCode(sets: List<TcgdexSetBrief>, lines: List<String>, number: String): TcgdexSetBrief? {
            if (sets.isEmpty()) return null
            // only this card's number line: the text window can still hold the previous card's ("DS o53/063" beside
            // "DL o14/063" tied M1S with M1L); a 0 is often read as "o" or "O"
            val digits = number.trimStart('0').ifEmpty { "0" }
            val ownLine = Regex("(?<![0-9])[0oO]*${Regex.escape(digits)}\\s*/")
            val onNumberLine = lines.filter { ownLine.containsMatchIn(it) }.ifEmpty { lines.filter { "/" in it } }
            val reads = codesIn(onNumberLine).flatMap { t -> variants(t, number) }.filter { it.length >= 2 }.toSet()
            if (reads.isEmpty()) return null
            val distance = sets.associateWith { s -> reads.minOf { r -> codeDistance(r, s.id.substringAfter('@')) } }
            val best = distance.minByOrNull { it.value } ?: return null
            val tied = distance.count { it.value == best.value }
            return best.key.takeIf { best.value <= 1 && tied == 1 }
        }

        /** The run as read, without the number glued on behind, and without one letter (the regulation mark) in front. */
        private fun variants(token: String, number: String): List<String> {
            val bare = token.removeSuffix(number).removeSuffix(number.trimStart('0'))
            return listOf(token, bare, bare.drop(1)).distinct()
        }

        /** Letters to change to turn [read] into [code], or into its end when part of the box was lost. */
        private fun codeDistance(read: String, code: String): Int {
            val r = fold(read)
            val c = fold(code)
            val whole = editDistance(r, c)
            val end = if (r.length < c.length) editDistance(r, c.takeLast(r.length)) else Int.MAX_VALUE
            return minOf(whole, end)
        }

        private fun editDistance(a: String, b: String): Int {
            var prev = IntArray(b.length + 1) { it }
            for (i in 1..a.length) {
                val cur = IntArray(b.length + 1)
                cur[0] = i
                for (j in 1..b.length) cur[j] = minOf(prev[j] + 1, cur[j - 1] + 1, prev[j - 1] + if (a[i - 1] == b[j - 1]) 0 else 1)
                prev = cur
            }
            return prev[b.length]
        }

        private fun fold(code: String) = code.uppercase().map { c ->
            when (c) {
                'O', 'D', 'Q' -> '0'
                'I', 'L', '|', '!' -> '1'
                else -> c
            }
        }.joinToString("")
    }
}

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
            val byCode = sets.filter { s -> codesIn(lines).any { sameCode(it, s.id) } }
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
        private val TOKEN = Regex("[A-Za-z][A-Za-z0-9]{0,5}")

        /** Short letter-and-digit runs that could be the set code ("M1L", "SV8a", "MIL" misread). */
        fun codesIn(lines: List<String>): Set<String> =
            lines.flatMap { line -> TOKEN.findAll(line).map { it.value } }.filter { it.length in 2..6 }.toSet()

        /** A code read is the set's id once the letters OCR mixes up with digits are folded together. */
        fun sameCode(read: String, setId: String): Boolean = fold(read) == fold(setId.substringAfter('@'))

        private fun fold(code: String) = code.uppercase().map { c ->
            when (c) {
                'O', 'D', 'Q' -> '0'
                'I', 'L', '|', '!' -> '1'
                else -> c
            }
        }.joinToString("")
    }
}

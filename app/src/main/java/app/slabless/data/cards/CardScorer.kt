package app.slabless.data.cards

import app.slabless.data.remote.TcgdexCard
import app.slabless.scan.NameSimilarity
import app.slabless.scan.ScanEvidence
import app.slabless.scan.ScanReading

/**
 * How well a candidate card fits what the camera read: not just the collector number and name (often misread on
 * busy full-art print) but everything else printed on it: attack and ability names, HP, illustrator, the set code
 * before the number, a trainer's text. Each clue adds points; the card with the most is the one in the camera,
 * and cards scoring about the same can't be told apart from the text (a reprint and its original) so the user
 * picks. Pure, so it can be tested on its own.
 */
object CardScorer {
    data class Scored(val card: TcgdexCard, val score: Double, val why: String)

    // points per clue; a full match of attacks (or a trainer's text) counts as much as the number
    const val NAME = 3.0
    const val MOVES = 3.0
    const val TEXT = 2.0
    const val HP = 1.0
    const val ILLUSTRATOR = 1.5
    const val SET_CODE = 2.0
    const val NUMBER = 3.0
    /** The number read is the end of the card's ("19" for 119): a digit lost to the set code glued before it. */
    const val NUMBER_END = 2.0
    const val TOTAL = 1.0
    /** A phrase counts as read from this similarity up (allowing a few misread letters). */
    const val READ = 0.8

    fun score(card: TcgdexCard, setCode: String?, reading: ScanReading, evidence: ScanEvidence): Scored {
        val why = ArrayList<String>()
        var score = 0.0
        fun add(points: Double, what: String) {
            if (points > 0) { score += points; why += "$what +%.1f".format(points) }
        }

        val readName = reading.name?.let { NameSimilarity.score(it, card.name) } ?: 0.0
        add(NAME * maxOf(readName, evidence.mention(card.name).takeIf { it >= READ } ?: 0.0), "name")

        val moves = (card.attacks + card.abilities).mapNotNull { it.name }.filter { it.isNotBlank() }
        if (moves.isNotEmpty()) add(MOVES * moves.count { evidence.mention(it) >= READ } / moves.size, "moves")
        // a trainer's or energy's text: its opening words
        card.effect?.let { add(TEXT * if (evidence.mention(it.take(EFFECT_START)) >= READ) 1.0 else 0.0, "text") }
        card.hp?.let { if (evidence.hasNumber(it)) add(HP, "hp") }
        card.illustrator?.let { if (evidence.mention(it) >= READ) add(ILLUSTRATOR, "illustrator") }
        setCode?.let { if (it.uppercase() in evidence.codeCandidates()) add(SET_CODE, "set code") }

        reading.collectorNumber?.let { number ->
            val read = number.number.filter(Char::isDigit).trimStart('0')
            val own = card.localId.filter(Char::isDigit).trimStart('0')
            when {
                read.isEmpty() -> Unit
                read == own && number.number.takeWhile(Char::isLetter).equals(card.localId.takeWhile(Char::isLetter), ignoreCase = true) ->
                    add(NUMBER, "number")
                own.length > read.length && own.endsWith(read) -> add(NUMBER_END, "number end")
            }
            val total = number.numericTotal
            if (total != null && total == card.set.cardCount.official) add(TOTAL, "total")
        }
        return Scored(card, score, why.joinToString(", "))
    }

    private const val EFFECT_START = 40
}

package app.slabless.data.cards

import app.slabless.data.db.SlablessDatabase
import app.slabless.data.remote.TcgdexApi
import app.slabless.data.remote.TcgdexCard
import app.slabless.data.sets.SetProgressRepository
import app.slabless.scan.TwoHalfCards
import javax.inject.Inject
import javax.inject.Singleton
import retrofit2.HttpException

/**
 * Anniversary reprints of older cards. The "Classic Collection" sets reprint cards with the original's number
 * printed on them ("4/102"), but TCGdex files them under their own numbers (001-030), so a number lookup only
 * finds the original. Given the cards a number found, this returns the classic reprints of them: same name,
 * illustrator, HP, attacks and text. A few other printings with the same art also match (a scan of those
 * offers the reprint as one more version to pick); the number alone can't tell a reprint from its original.
 */
@Singleton
class ClassicReprints @Inject constructor(
    private val api: TcgdexApi,
    private val db: SlablessDatabase,
    private val setCards: SetProgressRepository,
) {
    suspend fun of(found: List<TcgdexCard>): List<TcgdexCard> {
        if (found.isEmpty()) return emptyList()
        val classic = db.setDao().classicCollections().map { it.id }.toSet()
        if (classic.isEmpty()) return emptyList()
        val originals = found.filter { it.set.id !in classic }
        if (originals.isEmpty()) return emptyList()
        val names = originals.map { it.name.lowercase() }.toSet()
        // card lists are kept a week; without one (offline on first use) reprints are left out
        val sameName = classic.flatMap { set ->
            setCards.ensureCards(set)
            db.setCardDao().forSet(set).filter { it.name.lowercase() in names }
        }
        return sameName.mapNotNull { row ->
            val reprint = notFoundAsNull { api.card(row.cardId) } ?: return@mapNotNull null
            reprint.takeIf { r -> originals.any { isReprintOf(r, it) } }
        }
    }

    /**
     * Whether [reprint] reprints [original]: [sameCard], and for the two halves of a two-half card (the same name, HP
     * and attacks) also the same half. TCGdex lists some reprinted halves without their attacks, so those are compared
     * only when both have them.
     */
    suspend fun isReprintOf(reprint: TcgdexCard, original: TcgdexCard): Boolean {
        if (!TwoHalfCards.isOne(reprint.name)) return sameCard(reprint, original)
        val comparable = if (reprint.attacks.isEmpty() || original.attacks.isEmpty()) {
            reprint.copy(attacks = emptyList()) to original.copy(attacks = emptyList())
        } else {
            reprint to original
        }
        return sameCard(comparable.first, comparable.second) && sameHalf(reprint.id, original.id) == true
    }

    /** Whether two printings of a two-half card are the same half; null when a set's card list isn't known (offline). */
    suspend fun sameHalf(cardId: String, otherId: String): Boolean? {
        val half = halfOf(cardId) ?: return null
        val other = halfOf(otherId) ?: return null
        return half == other
    }

    /** 0 for the first half, 1 for the second: its place among the set's cards of that name, in number order. Null if unknown. */
    private suspend fun halfOf(cardId: String): Int? {
        val setId = cardId.substringBeforeLast('-')
        setCards.ensureCards(setId)
        val cards = db.setCardDao().forSet(setId)
        val name = cards.firstOrNull { it.cardId == cardId }?.name ?: return null
        return cards.filter { it.name.equals(name, ignoreCase = true) }.indexOfFirst { it.cardId == cardId }
    }

    private suspend fun <T> notFoundAsNull(block: suspend () -> T): T? = try {
        block()
    } catch (e: HttpException) {
        if (e.code() == 404) null else throw e
    }

    companion object {
        /**
         * Same card text and art: name, category, illustrator (needed), HP, attack names and effect text, the texts
         * compared by letters and digits only (a reprint writes "Absorption {GX}" where the original has
         * "Absorption GX").
         */
        fun sameCard(a: TcgdexCard, b: TcgdexCard): Boolean =
            a.illustrator != null && a.name.equals(b.name, ignoreCase = true) && a.category == b.category &&
                a.illustrator == b.illustrator && a.hp == b.hp &&
                a.attacks.map { plain(it.name) } == b.attacks.map { plain(it.name) } && plain(a.effect) == plain(b.effect)

        private fun plain(text: String?): String = text.orEmpty().filter(Char::isLetterOrDigit).lowercase()
    }
}

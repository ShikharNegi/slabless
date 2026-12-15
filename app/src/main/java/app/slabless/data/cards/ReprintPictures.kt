package app.slabless.data.cards

import app.slabless.data.db.SlablessDatabase
import app.slabless.data.db.entity.ReprintPictureEntity
import app.slabless.data.remote.TcgdexApi
import app.slabless.data.remote.TcgdexCard
import app.slabless.scan.TwoHalfCards
import java.io.IOException
import java.time.Clock
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import retrofit2.HttpException

/**
 * Pictures for Classic Collection reprints TCGdex has none of (30th Classic Collection, Dec 2026): each is a reprint of
 * an older card with the same art, and TCGdex has that one's picture. The original (names compared by letters and digits only) is found as [ClassicReprints]
 * matches them the other way round (same name, artist, HP, attacks and text), and its picture is shown for the
 * reprint, which is then called "Name (reprint)" ([app.slabless.data.db.entity.CardEntity.displayName]).
 * Each reprint is looked up once (a few requests, paced); the answer, found or not, is kept in `reprint_pictures`.
 */
@Singleton
class ReprintPictures @Inject constructor(
    private val api: TcgdexApi,
    private val db: SlablessDatabase,
    private val clock: Clock,
    /** Tells the halves of two-half cards apart; null in tests that don't need it. */
    private val reprints: ClassicReprints? = null,
) {
    /** Looks up every card of a Classic Collection set's list that has no picture and wasn't looked up yet. */
    suspend fun resolveSet(setId: String) {
        if (db.setDao().classicCollections().none { it.id == setId }) return
        val missing = db.setCardDao().forSet(setId).filter { it.image == null }
        if (missing.isEmpty()) return
        val checked = db.reprintPictureDao().checkedOf(missing.map { it.cardId }, notFoundSince()).toSet()
        for ((i, id) in missing.filterNot { it.cardId in checked && !outdatedHalf(it.cardId, it.name) }.map { it.cardId }.withIndex()) {
            if (i > 0) delay(PACING_MS)
            if (!resolve(id)) return // offline: try again next time
        }
    }

    /** One card (its page opened): looked up if it's a Classic Collection reprint with no picture. False when offline. */
    suspend fun resolveCard(cardId: String): Boolean {
        val card = db.cardDao().getById(cardId) ?: return true
        if (card.imageSmallUrl != null) return true
        if (db.reprintPictureDao().checkedOf(listOf(cardId), notFoundSince()).isNotEmpty() && !outdatedHalf(cardId, card.name)) return true
        if (db.setDao().classicCollections().none { it.id == card.setId }) return true
        return resolve(cardId)
    }

    /** "Not found" answers older than a week, or from before the matching last changed, are asked again. */
    private fun notFoundSince(): Long = maxOf(clock.millis() - RETRY_NOT_FOUND_MS, MATCHING_CHANGED_AT)

    /** A two-half card answered before its halves were told apart: it may show the other half's picture. */
    private suspend fun outdatedHalf(cardId: String, name: String): Boolean =
        TwoHalfCards.isOne(name) && (db.reprintPictureDao().get(cardId)?.checkedAt ?: 0) < HALVES_SINCE

    private suspend fun resolve(cardId: String): Boolean = try {
        val reprint = api.card(cardId)
        val original = if (reprint.image != null) null else findOriginal(reprint)
        db.reprintPictureDao().upsert(ReprintPictureEntity(cardId, original?.id, original?.image, clock.millis()))
        db.reprintPictureDao().applyToCards()
        db.reprintPictureDao().applyToSetCards()
        true
    } catch (e: CancellationException) {
        throw e
    } catch (e: IOException) {
        false
    } catch (e: HttpException) {
        if (e.code() == 404) {
            db.reprintPictureDao().upsert(ReprintPictureEntity(cardId, null, null, clock.millis()))
            true
        } else {
            false
        }
    }

    /**
     * The original: the same name by the same artist first, else the same name and HP (an artist's name can be written
     * differently); of those with a picture and outside the classic sets, the first whose text matches exactly
     * ([ClassicReprints.sameCard]), else one with the same artist, HP and attack names.
     */
    private suspend fun findOriginal(reprint: TcgdexCard): TcgdexCard? {
        val classic = db.setDao().classicCollections().map { it.id }.toSet()
        val queries = listOfNotNull(
            // a name of several words by its first word only: older sets spell "Genesect-EX" where the reprint has
            // "Genesect EX"; a one-word name exactly ("like:N" would find every name with an n in it)
            reprint.illustrator?.let {
                val name = if (' ' in reprint.name) "like:${reprint.name.substringBefore(' ')}" else "eq:${reprint.name}"
                suspend { api.searchByName(name, perPage = 50, illustrator = "eq:$it") }
            },
            reprint.hp?.let { suspend { api.searchByName("eq:${reprint.name}", perPage = 50, hp = "eq:$it") } },
        )
        val seen = HashSet<String>()
        var fallback: TcgdexCard? = null
        var fetched = 0
        for (query in queries) {
            val candidates = query().filter {
                plain(it.name) == plain(reprint.name) && it.image != null && it.id !in seen && it.id.substringBeforeLast('-') !in classic &&
                    !TcgdexFilters.isPocketCard(it.id, it.image)
            }
            for (brief in candidates) {
                if (fetched >= MAX_DETAILS) return fallback
                seen += brief.id
                delay(PACING_MS)
                fetched++
                val card = try { api.card(brief.id) } catch (e: HttpException) { if (e.code() == 404) continue else throw e }
                if (TwoHalfCards.isOne(reprint.name)) {
                    // the other half matches in everything but its place in the set: never a loose match
                    if (reprints?.isReprintOf(reprint, card) == true) return card
                    continue
                }
                if (ClassicReprints.sameCard(card.copy(name = reprint.name), reprint)) return card
                if (fallback == null && looselySame(card, reprint)) fallback = card
            }
        }
        return fallback
    }

    private fun looselySame(a: TcgdexCard, b: TcgdexCard): Boolean =
        plain(a.name) == plain(b.name) && a.hp == b.hp && a.category == b.category &&
            a.attacks.map { it.name?.lowercase() } == b.attacks.map { it.name?.lowercase() }

    companion object {
        /** Letters and digits only: "Genesect-EX" = "Genesect EX". */
        private fun plain(name: String) = name.filter(Char::isLetterOrDigit).lowercase()

        private const val PACING_MS = 300L
        private const val RETRY_NOT_FOUND_MS = 7L * 24 * 60 * 60 * 1000
        /** Bump when the matching improves, so cards it failed on before are tried again: Dec 10 2026 (one-word names). */
        private const val MATCHING_CHANGED_AT = 1796860980000L
        /** Two-half cards are looked up again if answered before this (Dec 15 2026). */
        private const val HALVES_SINCE = 1797347711000L
        /** At most this many printings' details per reprint (a common name has dozens). */
        private const val MAX_DETAILS = 8
    }
}

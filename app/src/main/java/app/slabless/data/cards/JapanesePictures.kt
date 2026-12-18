package app.slabless.data.cards

import app.slabless.data.db.SlablessDatabase
import app.slabless.data.db.entity.ReprintPictureEntity
import app.slabless.data.remote.TcgdexApi
import app.slabless.data.remote.TcgdexCard
import app.slabless.data.remote.TcgdexCatalog
import java.io.IOException
import java.time.Clock
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import retrofit2.HttpException

/**
 * Pictures for Japanese cards TCGdex has none of (the newest Japanese sets, Dec 2026: M1L, M6). Most come out in
 * English with the same art a few months later, and TCGdex has that printing's picture: same creature number,
 * artist and HP (`searchByArt`; checked on the owner's M1L cards, Dec 18). That picture stands in, the way an
 * anniversary reprint shows its original's (`reprint_pictures` → `cards.stand_in_picture`), and the card page says
 * it's the English printing's. Several matches (a regular and a special printing by the same artist): the one on the
 * same side of its set's printed total as the Japanese card (regular, or above the total). Not found is kept too,
 * and asked again after a week (the English set may not be out yet). Trainers and energies (no creature number) and
 * cards the user gave a picture keep what they have.
 */
@Singleton
class JapanesePictures @Inject constructor(
    private val api: TcgdexApi,
    private val db: SlablessDatabase,
    private val clock: Clock,
) {
    private val dao = db.reprintPictureDao()

    /** Keeps matching Japanese cards without a picture as they're stored. Runs for the app's lifetime. */
    suspend fun watch() {
        // a newer list replaces one still being worked through (or waited on)
        dao.observeJapaneseWithoutPicture().collectLatest { ids ->
            for ((i, id) in ids.withIndex()) {
                if (i > 0) delay(PACING_MS)
                // offline (also a locked phone keeping background apps off the network): try again in a while
                while (!resolve(id)) delay(OFFLINE_RETRY_MS)
            }
        }
    }

    /** One card (its page opened): a Japanese card without a picture, not looked up in the last week. False when offline. */
    suspend fun resolveCard(cardId: String): Boolean {
        if (!TcgdexCatalog.isJapanese(cardId)) return true
        val card = db.cardDao().getById(cardId) ?: return true
        if (card.imageSmallUrl != null) return true
        val known = dao.get(cardId)
        if (known != null && (known.image != null || clock.millis() - known.checkedAt < RETRY_NOT_FOUND_MS)) return true
        return resolve(cardId)
    }

    private suspend fun resolve(cardId: String): Boolean = try {
        val japanese = api.card(cardId)
        val twin = if (japanese.image != null) null else findTwin(japanese)
        dao.upsert(ReprintPictureEntity(cardId, twin?.id, twin?.image, clock.millis()))
        // the English printing's picture is better than one cut from a scan's camera frame
        if (twin?.image != null && db.cardDao().getById(cardId)?.ownPicture?.startsWith(OwnCardPictures.SCAN_PREFIX) == true) {
            db.cardDao().setOwnPicture(cardId, null)
        }
        dao.applyToCards()
        dao.applyToSetCards()
        true
    } catch (e: CancellationException) {
        throw e
    } catch (e: IOException) {
        false
    } catch (e: HttpException) {
        if (e.code() == 404) {
            dao.upsert(ReprintPictureEntity(cardId, null, null, clock.millis()))
            true
        } else {
            false
        }
    }

    private suspend fun findTwin(japanese: TcgdexCard): TcgdexCard? {
        val dex = japanese.dexId.firstOrNull() ?: return null
        val artist = japanese.illustrator?.takeIf { it.isNotBlank() } ?: return null
        val briefs = api.searchByArt("eq:$dex", "eq:$artist", japanese.hp?.let { "eq:$it" })
            .filter { it.image != null && !TcgdexFilters.isPocketCard(it.id, it.image) }
        if (briefs.size <= 1) return briefs.firstOrNull()?.let { notFoundAsNull { api.card(it.id) } }
        val special = isAboveTotal(japanese)
        val cards = briefs.take(MAX_DETAILS).mapNotNull { notFoundAsNull { api.card(it.id) } }
        return cards.firstOrNull { isAboveTotal(it) == special } ?: cards.firstOrNull()
    }

    private suspend fun <T> notFoundAsNull(block: suspend () -> T): T? = try {
        block()
    } catch (e: HttpException) {
        if (e.code() == 404) null else throw e
    }

    companion object {
        private const val PACING_MS = 300L
        private const val OFFLINE_RETRY_MS = 60_000L
        private const val RETRY_NOT_FOUND_MS = 7L * 24 * 60 * 60 * 1000
        private const val MAX_DETAILS = 4

        /** A special printing: numbered above the set's printed total ("094/063" beside "046/063"). */
        fun isAboveTotal(card: TcgdexCard): Boolean {
            val n = card.localId.toIntOrNull() ?: return false
            val total = card.set.cardCount.official ?: return false
            return n > total
        }
    }
}

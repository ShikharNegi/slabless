package app.slabless.data.prices

import app.slabless.data.cards.CardCache
import app.slabless.data.db.SlablessDatabase
import app.slabless.data.db.entity.PriceSource
import app.slabless.data.remote.TcgdexApi
import app.slabless.data.remote.TcgdexCardBrief
import java.io.IOException
import java.time.Clock
import java.time.Duration
import java.time.LocalDate
import javax.inject.Inject
import javax.inject.Qualifier
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import retrofit2.HttpException

/** Pause between TCGdex requests during a refresh (0 in tests). */
@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class PriceRefreshPacing

data class RefreshResult(
    val refreshed: Int,
    /** Cards still older than a day after this run (stopped early, or over the per-run cap). */
    val remaining: Int,
    val outcome: Outcome,
) {
    enum class Outcome { DONE, OFFLINE, SERVER_UNAVAILABLE }
}

/**
 * Refreshes prices of owned cards, at most once a day per card. Requests are made one at a
 * time with a pause in between to stay gentle on TCGdex (it publishes no hard limit).
 * Each run also writes today's price-history entry for every variant the user owns.
 */
@Singleton
class PriceRefreshRepository @Inject constructor(
    private val api: TcgdexApi,
    private val cache: CardCache,
    private val db: SlablessDatabase,
    private val clock: Clock,
    @PriceRefreshPacing private val pacingMillis: Long,
) {
    suspend fun refreshStale(maxCards: Int = MAX_CARDS_PER_RUN): RefreshResult {
        val stale = db.cardDao().ownedCardsNeedingPrices(olderThan = clock.millis() - MAX_AGE.toMillis())
        val batch = stale.take(maxCards)
        var refreshed = 0
        for ((index, card) in batch.withIndex()) {
            if (index > 0 && pacingMillis > 0) delay(pacingMillis)
            try {
                cache.store(listOf(api.card(card.id)))
                recordOwnedHistory(card.id)
                refreshed++
            } catch (e: CancellationException) {
                throw e
            } catch (e: IOException) {
                return RefreshResult(refreshed, stale.size - refreshed, RefreshResult.Outcome.OFFLINE)
            } catch (e: HttpException) {
                if (e.code() >= 500 || e.code() == 429) {
                    return RefreshResult(refreshed, stale.size - refreshed, RefreshResult.Outcome.SERVER_UNAVAILABLE)
                }
                // 404 etc.: the card vanished from TCGdex. Don't retry it every run.
                db.cardDao().markPriceChecked(card.id, clock.millis())
            }
        }
        return RefreshResult(refreshed, stale.size - batch.size, RefreshResult.Outcome.DONE)
    }

    enum class CardFetch { FRESH, UPDATED, OFFLINE, NOT_FOUND, FAILED }

    /**
     * Makes sure one card is stored and its prices are at most a day old (used when its
     * page opens, e.g. from search). One request at most; does nothing if already fresh.
     */
    suspend fun ensureFresh(cardId: String): CardFetch {
        val cached = db.cardDao().getById(cardId)
        val checked = cached?.priceUpdatedAt
        val placeholder = db.cardVariantDao().get(cardId, app.slabless.data.remote.TcgdexVariants.PLACEHOLDER_ID) != null
        if (cached != null && checked != null && clock.millis() - checked < MAX_AGE.toMillis() && !placeholder) return CardFetch.FRESH
        return try {
            cache.store(listOf(api.card(cardId)))
            recordOwnedHistory(cardId)
            CardFetch.UPDATED
        } catch (e: CancellationException) {
            throw e
        } catch (e: IOException) {
            if (cached == null) storeFromSetList(cardId)
            CardFetch.OFFLINE
        } catch (e: HttpException) {
            if (e.code() == 404) {
                CardFetch.NOT_FOUND
            } else {
                if (cached == null) storeFromSetList(cardId)
                CardFetch.FAILED
            }
        }
    }

    /**
     * Offline (or TCGdex down) and the card isn't stored: if a set's card list on the phone has it (set page), keep
     * its name, number and picture so the page opens and it can be added. No prices or versions yet: those come
     * with the next refresh online (a stored card with no price check counts as stale).
     */
    private suspend fun storeFromSetList(cardId: String) {
        val listed = db.setCardDao().getById(cardId) ?: return
        cache.storeBriefs(listOf(TcgdexCardBrief(listed.cardId, listed.localId, listed.name, listed.image)))
    }

    /** Today's history entries for each owned variant (and card-level for unset variants). */
    private suspend fun recordOwnedHistory(cardId: String) {
        val day = LocalDate.now(clock).toEpochDay()
        val history = db.priceHistoryDao()
        val card = db.cardDao().getById(cardId) ?: return
        for (variantId in db.collectionDao().ownedVariantIds(cardId)) {
            if (variantId.isEmpty()) {
                val price = card.latestPriceCents ?: continue
                history.record(cardId, card.latestPriceSource ?: continue, price, card.latestPriceCurrency ?: continue, day)
            } else {
                val variant = db.cardVariantDao().get(cardId, variantId) ?: continue
                variant.cardmarketEurCents?.let { history.record(cardId, PriceSource.CARDMARKET, it, "EUR", day, variantId) }
                variant.tcgplayerUsdCents?.let { history.record(cardId, PriceSource.TCGPLAYER, it, "USD", day, variantId) }
            }
        }
    }

    companion object {
        val MAX_AGE: Duration = Duration.ofDays(1)
        /** A very large collection is spread over several days rather than hammering the API. */
        const val MAX_CARDS_PER_RUN = 400
        const val DEFAULT_PACING_MILLIS = 400L
    }
}

package app.slabless.data.value

import app.slabless.data.collection.CollectionRepository
import app.slabless.data.db.SlablessDatabase
import app.slabless.data.db.entity.PriceSource
import java.time.Clock
import java.time.LocalDate
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine

/**
 * The collection value over time, from the price history already saved (one Cardmarket price per owned printing per
 * day, written by the daily refresh). Nothing new is downloaded.
 */
@Singleton
class ValueHistoryRepository @Inject constructor(
    private val db: SlablessDatabase,
    private val collection: CollectionRepository,
    private val clock: Clock,
) {
    /** The last [days] days up to today (so [days] + 1 points). */
    fun observe(days: Int): Flow<ValueSeries> {
        val today = LocalDate.now(clock).toEpochDay()
        val from = today - days
        val prices = db.priceHistoryDao()
        return combine(
            collection.observeCollection(),
            prices.observeOwnedSince(from, PriceSource.CARDMARKET, CURRENCY),
            prices.observeFirstOwnedDay(PriceSource.CARDMARKET, CURRENCY),
        ) { owned, history, since -> ValueHistory.build(owned, history, from, today, since) }
    }

    companion object {
        const val CURRENCY = CollectionRepository.PRIMARY_CURRENCY
    }
}

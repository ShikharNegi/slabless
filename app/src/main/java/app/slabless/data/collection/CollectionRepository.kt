package app.slabless.data.collection

import androidx.room.withTransaction
import app.slabless.data.cards.CardMatch
import app.slabless.data.cards.CollectorNumberFormat
import app.slabless.data.db.SlablessDatabase
import app.slabless.data.db.dao.CollectionItemWithCard
import app.slabless.data.db.entity.CardCondition
import app.slabless.data.db.entity.CardEntity
import app.slabless.data.db.entity.CollectionItemEntity
import app.slabless.data.db.entity.PriceSource
import app.slabless.data.db.entity.details
import java.time.Clock
import java.time.Duration
import java.time.LocalDate
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map

/**
 * The single entry point to collection data for ViewModels (like a Spring @Service over
 * several repositories). Multi-table writes run in one transaction.
 */
@Singleton
class CollectionRepository @Inject constructor(
    private val db: SlablessDatabase,
    private val clock: Clock,
) {
    private val cards = db.cardDao()
    private val items = db.collectionDao()
    private val prices = db.priceHistoryDao()

    fun observeSummary(currency: String = PRIMARY_CURRENCY): Flow<CollectionSummary> {
        val weekAgo = LocalDate.now(clock).minusDays(7).toEpochDay()
        return combine(
            items.observeTotals(currency),
            items.observeValueOnDay(weekAgo, PriceSource.CARDMARKET, currency),
        ) { totals, valueWeekAgo ->
            CollectionSummary(
                totalValueCents = totals.totalValueCents,
                currency = currency,
                weeklyChangeCents = if (valueWeekAgo > 0) totals.totalValueCents - valueWeekAgo else null,
                cardCount = totals.cardCount,
                setCount = totals.setCount,
            )
        }
    }

    fun observeRecentlyAdded(limit: Int = 3): Flow<List<OwnedCard>> =
        items.observeRecent(limit).map { rows -> rows.map { it.toOwnedCard() } }

    fun observeCollection(): Flow<List<OwnedCard>> =
        items.observeAll().map { rows -> rows.map { it.toOwnedCard() } }

    /**
     * Adds an owned copy. The card row is created if new; if it already exists its catalogue
     * details are refreshed but its cached price is kept.
     */
    suspend fun addToCollection(
        card: CardEntity,
        quantity: Int = 1,
        condition: CardCondition = CardCondition.NEAR_MINT,
        purchasePriceCents: Long? = null,
        purchaseCurrency: String = PRIMARY_CURRENCY,
    ): Long = db.withTransaction {
        if (cards.insertIfAbsent(card) == -1L) cards.updateDetails(card.details())
        items.insert(
            CollectionItemEntity(
                cardId = card.id,
                quantity = quantity,
                condition = condition,
                purchasePriceCents = purchasePriceCents,
                purchaseCurrency = purchaseCurrency,
                dateAdded = clock.millis(),
            ),
        )
    }

    /** Adds a scanned match and records the prices that came with it as its first history. */
    suspend fun addMatch(
        match: CardMatch,
        quantity: Int,
        condition: CardCondition,
        purchasePriceCents: Long?,
    ): Long = db.withTransaction {
        val id = addToCollection(match.card, quantity, condition, purchasePriceCents)
        match.cardmarketEurCents?.let { recordPrice(match.card.id, PriceSource.CARDMARKET, it, "EUR") }
        match.tcgplayerUsdCents?.let { recordPrice(match.card.id, PriceSource.TCGPLAYER, it, "USD") }
        id
    }

    suspend fun updateItem(item: CollectionItemEntity) = items.update(item)

    /** Removes an owned copy; the card stays cached so its price history survives. */
    suspend fun removeItem(itemId: Long) = items.deleteById(itemId)

    /**
     * Stores today's price in the history and, if appropriate, as the card's headline price.
     * Cardmarket is primary; a TCGplayer price is only shown while no Cardmarket price exists.
     */
    suspend fun recordPrice(cardId: String, source: PriceSource, priceCents: Long, currency: String) {
        db.withTransaction {
            val card = cards.getById(cardId) ?: error("Unknown card $cardId")
            prices.record(cardId, source, priceCents, currency, LocalDate.now(clock).toEpochDay())
            if (source == PriceSource.CARDMARKET || card.latestPriceSource != PriceSource.CARDMARKET) {
                cards.updateLatestPrice(cardId, priceCents, currency, source, clock.millis())
            }
        }
    }

    /** True when the card's price is missing or older than a day (Phase 3 refresh rule). */
    fun needsPriceRefresh(card: CardEntity): Boolean {
        val updatedAt = card.priceUpdatedAt ?: return true
        return clock.millis() - updatedAt >= PRICE_MAX_AGE.toMillis()
    }

    private fun CollectionItemWithCard.toOwnedCard() = OwnedCard(
        itemId = item.id,
        cardId = card.id,
        name = card.name,
        setName = card.setName,
        setCode = card.setCode,
        displayNumber = CollectorNumberFormat.display(card.number, card.setPrintedTotal),
        imageUrl = card.imageSmallUrl,
        quantity = item.quantity,
        condition = item.condition,
        latestPriceCents = card.latestPriceCents,
        latestPriceCurrency = card.latestPriceCurrency,
        dateAdded = item.dateAdded,
    )

    companion object {
        const val PRIMARY_CURRENCY = "EUR"
        val PRICE_MAX_AGE: Duration = Duration.ofDays(1)
    }
}

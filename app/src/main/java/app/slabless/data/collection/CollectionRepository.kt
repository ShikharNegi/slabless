package app.slabless.data.collection

import androidx.room.withTransaction
import app.slabless.data.cards.CardMatch
import app.slabless.data.prices.PricePoint
import app.slabless.data.cards.CollectorNumberFormat
import app.slabless.data.db.SlablessDatabase
import app.slabless.data.db.dao.CollectionItemWithCard
import app.slabless.data.db.entity.CardCondition
import app.slabless.data.db.entity.CardEntity
import app.slabless.data.db.entity.CardLanguage
import app.slabless.data.db.entity.CardNameEntity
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
    private val variants = db.cardVariantDao()
    private val names = db.cardNameDao()

    /** Collection value. Always EUR: Cardmarket is the primary price source. */
    fun observeSummary(): Flow<CollectionSummary> {
        val currency = PRIMARY_CURRENCY
        val weekAgo = LocalDate.now(clock).minusDays(7).toEpochDay()
        return combine(
            items.observeTotalsEur(),
            items.observeValueOnDay(weekAgo, PriceSource.CARDMARKET, currency),
            prices.observeFirstOwnedDay(PriceSource.CARDMARKET, currency),
        ) { totals, valueWeekAgo, trackedSince ->
            CollectionSummary(
                totalValueCents = totals.totalValueCents,
                currency = currency,
                // only once prices go back a week; cards priced later are held at their first price (see observeValueOnDay)
                weeklyChangeCents = if (trackedSince != null && trackedSince <= weekAgo) totals.totalValueCents - valueWeekAgo else null,
                cardCount = totals.cardCount,
                setCount = totals.setCount,
            )
        }
    }

    fun observeRecentlyAdded(limit: Int = 3): Flow<List<OwnedCard>> =
        combine(items.observeRecent(limit), names.observeAll(), ::ownedCards)

    fun observeCollection(): Flow<List<OwnedCard>> =
        combine(items.observeAll(), names.observeAll(), ::ownedCards)

    private fun ownedCards(rows: List<CollectionItemWithCard>, names: List<CardNameEntity>): List<OwnedCard> {
        val printed = names.associate { (it.cardId to it.language) to it.name }
        return rows.map { it.toOwnedCard(printed[it.card.id to it.item.language]) }
    }

    /**
     * Adds an owned copy, or merges it into an existing one with the same card, variant,
     * language and condition when the price paid is empty or the same (its quantity grows and it moves to
     * the top of "Recently added"). The card row is created if new; an existing card keeps
     * its cached price. Returns the id of the new or merged copy.
     */
    suspend fun addToCollection(
        card: CardEntity,
        quantity: Int = 1,
        condition: CardCondition = CardCondition.NEAR_MINT,
        purchasePriceCents: Long? = null,
        purchaseCurrency: String = PRIMARY_CURRENCY,
        variantId: String = "",
        binderId: Long? = null,
        language: CardLanguage = CardLanguage.ENGLISH,
    ): Long = db.withTransaction {
        if (cards.insertIfAbsent(card) == -1L) cards.updateDetails(card.details())
        val existing = items.findMergeTarget(card.id, variantId, condition, purchasePriceCents, binderId, language)
        if (existing != null) {
            items.update(existing.copy(quantity = (existing.quantity + quantity).coerceAtMost(MAX_QUANTITY), dateAdded = clock.millis()))
            existing.id
        } else {
            items.insert(
                CollectionItemEntity(
                    cardId = card.id,
                    variantId = variantId,
                    quantity = quantity,
                    condition = condition,
                    purchasePriceCents = purchasePriceCents,
                    purchaseCurrency = purchaseCurrency,
                    dateAdded = clock.millis(),
                    binderId = binderId,
                    language = language,
                ),
            )
        }
    }

    /**
     * Adds a scanned match in the chosen variant and records that variant's prices as its
     * first history entry.
     */
    suspend fun addMatch(
        match: CardMatch,
        quantity: Int,
        condition: CardCondition,
        purchasePriceCents: Long?,
        variantId: String = match.defaultVariant?.variantId.orEmpty(),
        binderId: Long? = null,
        language: CardLanguage = CardLanguage.ENGLISH,
    ): Long = db.withTransaction {
        val id = addToCollection(match.card, quantity, condition, purchasePriceCents, variantId = variantId, binderId = binderId, language = language)
        val variant = match.variants.firstOrNull { it.variantId == variantId }
        if (variant != null) {
            recordVariantPrices(match.card.id, variant.variantId, variant.cardmarketEurCents, variant.tcgplayerUsdCents)
        } else {
            match.cardmarketEurCents?.let { recordPrice(match.card.id, PriceSource.CARDMARKET, it, "EUR") }
            match.tcgplayerUsdCents?.let { recordPrice(match.card.id, PriceSource.TCGPLAYER, it, "USD") }
        }
        id
    }

    /** Stores a variant's current prices on the variant and as today's history entries. */
    suspend fun recordVariantPrices(cardId: String, variantId: String, eurCents: Long?, usdCents: Long?) {
        db.withTransaction {
            val day = LocalDate.now(clock).toEpochDay()
            eurCents?.let { prices.record(cardId, PriceSource.CARDMARKET, it, "EUR", day, variantId) }
            usdCents?.let { prices.record(cardId, PriceSource.TCGPLAYER, it, "USD", day, variantId) }
            if (eurCents != null || usdCents != null) variants.updatePrices(cardId, variantId, eurCents, usdCents, clock.millis())
        }
    }

    suspend fun updateItem(item: CollectionItemEntity) = items.update(item)

    /** One owned copy with its card and the card's variants, for the detail screen. */
    fun observeCopy(itemId: Long): Flow<CollectionItemWithCard?> = items.observeWithCard(itemId)

    /** Cardmarket (EUR) price history of one card variant, oldest first. */
    fun observeHistory(cardId: String, variantId: String): Flow<List<PricePoint>> =
        prices.observeForCard(cardId, PriceSource.CARDMARKET, variantId).map { rows ->
            rows.filter { it.currency == PRIMARY_CURRENCY }.map { PricePoint(it.recordedDay, it.priceCents) }
        }

    /** Most recent price check among owned cards (null if never). */
    fun observeLastPriceUpdate(): Flow<Long?> = cards.observeLastOwnedPriceUpdate()

    /** Saves edits to a copy. Quantity is kept within 1..[MAX_QUANTITY]. */
    suspend fun updateCopy(
        itemId: Long,
        variantId: String,
        quantity: Int,
        condition: CardCondition,
        purchasePriceCents: Long?,
        /** null = as it was. */
        language: CardLanguage? = null,
    ) {
        val item = items.getById(itemId) ?: return
        items.update(
            item.copy(
                variantId = variantId,
                quantity = quantity.coerceIn(1, MAX_QUANTITY),
                condition = condition,
                purchasePriceCents = purchasePriceCents,
                language = language ?: item.language,
            ),
        )
    }

    /**
     * Removes an owned copy and returns it (for Undo). The card stays cached so its price
     * history survives.
     */
    suspend fun removeItem(itemId: Long): CollectionItemEntity? = db.withTransaction {
        items.getById(itemId)?.also { items.deleteById(itemId) }
    }

    /**
     * Quick add from the card page: one Near mint copy of [variantId] with no price paid
     * (merges into an existing such copy). Seeds today's price history for that variant.
     */
    suspend fun addOneOfVariant(cardId: String, variantId: String, binderId: Long? = null): Long = db.withTransaction {
        val card = cards.getById(cardId) ?: error("Unknown card $cardId")
        val id = addToCollection(card, quantity = 1, condition = CardCondition.NEAR_MINT, variantId = variantId, binderId = binderId)
        variants.get(cardId, variantId)?.let { recordVariantPrices(cardId, variantId, it.cardmarketEurCents, it.tcgplayerUsdCents) }
        id
    }

    /** One more copy; for a pre-graded copy the new one gets a row of its own (the pre-grade is that copy's). */
    suspend fun increment(itemId: Long) = db.withTransaction {
        val item = items.getById(itemId) ?: return@withTransaction
        when {
            items.isPreGraded(item.id) -> items.insert(item.copy(id = 0, quantity = 1, dateAdded = clock.millis()))
            item.quantity < MAX_QUANTITY -> items.update(item.copy(quantity = item.quantity + 1))
        }
    }

    /** One fewer copy; at zero the copy is removed and returned (for Undo). */
    suspend fun decrement(itemId: Long): CollectionItemEntity? = db.withTransaction {
        val item = items.getById(itemId) ?: return@withTransaction null
        if (item.quantity > 1) {
            items.update(item.copy(quantity = item.quantity - 1))
            null
        } else {
            items.deleteById(itemId)
            item
        }
    }

    /**
     * Moves [quantity] copies of a row to [toBinderId] (null = Unsorted). Moving fewer than
     * all splits the row; a moved part merges into an identical row (same card, variant,
     * condition and price paid) already in the target binder. Returns the target row id.
     */
    suspend fun moveCopies(itemId: Long, quantity: Int, toBinderId: Long?): Long? = db.withTransaction {
        val item = items.getById(itemId) ?: return@withTransaction null
        if (item.binderId == toBinderId) return@withTransaction item.id
        val moving = quantity.coerceIn(1, item.quantity)
        // a pre-graded copy moves as it is (merging it away would lose which copy the pre-grade is)
        val target = if (moving == item.quantity && items.isPreGraded(item.id)) {
            null
        } else {
            items.findIdentical(item.cardId, item.variantId, item.condition, item.purchasePriceCents, toBinderId, item.id, item.language)
        }
        if (moving == item.quantity) {
            if (target != null) {
                items.update(target.copy(quantity = (target.quantity + moving).coerceAtMost(MAX_QUANTITY)))
                items.deleteById(item.id)
                target.id
            } else {
                items.update(item.copy(binderId = toBinderId))
                item.id
            }
        } else {
            items.update(item.copy(quantity = item.quantity - moving))
            if (target != null) {
                items.update(target.copy(quantity = (target.quantity + moving).coerceAtMost(MAX_QUANTITY)))
                target.id
            } else {
                items.insert(item.copy(id = 0, quantity = moving, binderId = toBinderId))
            }
        }
    }

    /** Bulk move: every copy in [itemIds] goes to [toBinderId] in full. */
    suspend fun moveAll(itemIds: Collection<Long>, toBinderId: Long?) = db.withTransaction {
        itemIds.forEach { id -> items.getById(id)?.let { moveCopies(it.id, it.quantity, toBinderId) } }
    }

    /** Puts a removed copy back exactly as it was, with its original id and date. */
    suspend fun restore(item: CollectionItemEntity) {
        items.insert(item)
    }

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

    private fun CollectionItemWithCard.toOwnedCard(printedName: String?) = OwnedCard(
        itemId = item.id,
        cardId = card.id,
        name = card.displayName,
        setName = card.setName,
        setCode = card.setCode,
        displayNumber = CollectorNumberFormat.display(card.number, card.setPrintedTotal),
        imageUrl = card.smallPicture,
        variantId = item.variantId,
        variantLabel = variant?.label,
        binderId = item.binderId,
        binderName = binder?.name,
        binderColor = binder?.color,
        quantity = item.quantity,
        condition = item.condition,
        purchasePriceCents = item.purchasePriceCents,
        latestPriceCents = when {
            item.variantId.isEmpty() -> card.latestPriceCents
            else -> variant?.cardmarketEurCents ?: variant?.tcgplayerUsdCents
        },
        latestPriceCurrency = when {
            item.variantId.isEmpty() -> card.latestPriceCurrency
            variant?.cardmarketEurCents != null -> "EUR"
            variant?.tcgplayerUsdCents != null -> "USD"
            else -> null
        },
        dateAdded = item.dateAdded,
        setId = card.setId,
        number = card.number,
        setPrintedTotal = card.setPrintedTotal,
        language = item.language,
        printedName = printedName,
    )

    companion object {
        const val PRIMARY_CURRENCY = "EUR"
        const val MAX_QUANTITY = 999
        val PRICE_MAX_AGE: Duration = Duration.ofDays(1)
    }
}

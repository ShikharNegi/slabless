package app.slabless.data.collection

import app.slabless.data.db.SlablessDatabase
import app.slabless.data.db.entity.BinderEntity
import app.slabless.data.db.entity.CardEntity
import app.slabless.data.db.entity.CardLanguage
import app.slabless.data.db.entity.CardVariantEntity
import app.slabless.data.db.entity.CollectionItemEntity
import app.slabless.data.db.entity.PriceSource
import app.slabless.data.prices.PricePoint
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine

/** Everything the card page shows, straight from the database (works offline). */
data class CardPageData(
    val card: CardEntity,
    /** All variants TCGdex lists, plain first. */
    val variants: List<CardVariantEntity>,
    /** The user's copies of this card, any variant/condition. */
    val copies: List<CollectionItemEntity>,
    /** Cardmarket EUR history per variant id ("" = card-level, pre-variant copies). */
    val history: Map<String, List<PricePoint>>,
    /** All binders (for names/colours and the move picker). */
    val binders: List<BinderEntity> = emptyList(),
    /** The card's name as printed in other languages, as far as known. */
    val printedNames: Map<CardLanguage, String> = emptyMap(),
) {
    fun binder(id: Long?): BinderEntity? = id?.let { b -> binders.firstOrNull { it.id == b } }

    fun variant(id: String): CardVariantEntity? = variants.firstOrNull { it.variantId == id }

    /** Value of one copy in EUR, or null if there's no Cardmarket price. */
    fun eurPriceOf(copy: CollectionItemEntity): Long? =
        if (copy.variantId.isEmpty()) {
            card.latestPriceCents.takeIf { card.latestPriceCurrency == "EUR" }
        } else {
            variant(copy.variantId)?.cardmarketEurCents
        }

    val totalCopies: Int get() = copies.sumOf { it.quantity }
    val totalEurCents: Long get() = copies.sumOf { (eurPriceOf(it) ?: 0) * it.quantity }
}

@Singleton
class CardPageRepository @Inject constructor(private val db: SlablessDatabase) {

    fun observe(cardId: String): Flow<CardPageData?> = combine(
        db.cardDao().observeById(cardId),
        db.cardVariantDao().observeForCard(cardId),
        db.collectionDao().observeForCard(cardId),
        db.priceHistoryDao().observeAllVariants(cardId, PriceSource.CARDMARKET),
        combine(db.binderDao().observeAll(), db.cardNameDao().observeForCard(cardId)) { binders, names -> binders to names },
    ) { card, variants, copies, history, (binders, names) ->
        card?.let {
            CardPageData(
                card = it,
                variants = variants,
                copies = copies,
                history = history
                    .filter { row -> row.currency == "EUR" }
                    .groupBy({ row -> row.variantId }, { row -> PricePoint(row.recordedDay, row.priceCents) }),
                binders = binders,
                printedNames = names.associate { n -> n.language to n.name },
            )
        }
    }
}

package app.slabless.data.db.dao

import androidx.room.Dao
import androidx.room.Embedded
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Relation
import androidx.room.Transaction
import androidx.room.Update
import app.slabless.data.db.entity.BinderEntity
import app.slabless.data.db.entity.CardEntity
import app.slabless.data.db.entity.CardCondition
import app.slabless.data.db.entity.CardVariantEntity
import app.slabless.data.db.entity.CollectionItemEntity
import app.slabless.data.db.entity.PriceSource
import kotlinx.coroutines.flow.Flow

/** An owned copy joined with its card and that card's variants. */
data class CollectionItemWithCard(
    @Embedded val item: CollectionItemEntity,
    @Relation(parentColumn = "card_id", entityColumn = "id")
    val card: CardEntity,
    // Room can't join on two columns, so all variants of the card load and the copy's own
    // variant is picked in Kotlin (cards have only a handful).
    @Relation(parentColumn = "card_id", entityColumn = "card_id")
    val variants: List<CardVariantEntity>,
    @Relation(parentColumn = "binder_id", entityColumn = "id")
    val binder: BinderEntity?,
) {
    val variant: CardVariantEntity? get() = variants.firstOrNull { it.variantId == item.variantId }
}

/** Aggregate figures for the Home "Collection value" card. */
data class CollectionTotals(
    /** Sum of quantity × latest price, only for cards priced in [currency]. */
    val totalValueCents: Long,
    val cardCount: Int,
    val setCount: Int,
)

@Dao
interface CollectionDao {

    @Insert
    suspend fun insert(item: CollectionItemEntity): Long

    @Update
    suspend fun update(item: CollectionItemEntity)

    @Query("DELETE FROM collection_items WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("SELECT * FROM collection_items WHERE id = :id")
    suspend fun getById(id: Long): CollectionItemEntity?

    @Query("SELECT * FROM collection_items WHERE card_id = :cardId ORDER BY date_added ASC, id ASC")
    fun observeForCard(cardId: String): Flow<List<CollectionItemEntity>>

    /** Variants owned of one card ("" = copies without a chosen variant). */
    @Query("SELECT DISTINCT variant_id FROM collection_items WHERE card_id = :cardId")
    suspend fun ownedVariantIds(cardId: String): List<String>

    @Transaction
    @Query("SELECT * FROM collection_items WHERE id = :id")
    fun observeWithCard(id: Long): Flow<CollectionItemWithCard?>

    /**
     * An existing copy that a new one should merge into: same card, variant, condition and
     * binder, and the new price paid is empty or identical. Newest first.
     * (`IS` instead of `=` so that NULL binder ids — Unsorted — compare equal.)
     */
    @Query(
        """
        SELECT * FROM collection_items
        WHERE card_id = :cardId AND variant_id = :variantId AND condition = :condition
          AND binder_id IS :binderId
          AND (:purchasePriceCents IS NULL OR purchase_price_cents = :purchasePriceCents)
        ORDER BY date_added DESC, id DESC LIMIT 1
        """,
    )
    suspend fun findMergeTarget(
        cardId: String,
        variantId: String,
        condition: CardCondition,
        purchasePriceCents: Long?,
        binderId: Long?,
    ): CollectionItemEntity?

    /** An identical copy (same everything incl. price paid) in [binderId], for moves. */
    @Query(
        """
        SELECT * FROM collection_items
        WHERE card_id = :cardId AND variant_id = :variantId AND condition = :condition
          AND binder_id IS :binderId AND purchase_price_cents IS :purchasePriceCents AND id != :excludeId
        ORDER BY id LIMIT 1
        """,
    )
    suspend fun findIdentical(
        cardId: String,
        variantId: String,
        condition: CardCondition,
        purchasePriceCents: Long?,
        binderId: Long?,
        excludeId: Long,
    ): CollectionItemEntity?

    /**
     * Flow queries re-emit whenever any table they read changes, so the UI stays in sync.
     * @Transaction makes Room load the items and their related cards in one consistent read.
     */
    @Transaction
    @Query("SELECT * FROM collection_items ORDER BY date_added DESC, id DESC LIMIT :limit")
    fun observeRecent(limit: Int): Flow<List<CollectionItemWithCard>>

    @Transaction
    @Query("SELECT * FROM collection_items ORDER BY date_added DESC, id DESC")
    fun observeAll(): Flow<List<CollectionItemWithCard>>

    /** Value in EUR (Cardmarket): each copy at its own variant's price; copies without a variant use the card price. */
    @Query(
        """
        SELECT
            COALESCE(SUM(ci.quantity * (CASE
                WHEN ci.variant_id != '' THEN v.cardmarket_eur_cents
                WHEN c.latest_price_currency = 'EUR' THEN c.latest_price_cents
            END)), 0) AS totalValueCents,
            COALESCE(SUM(ci.quantity), 0) AS cardCount,
            COUNT(DISTINCT c.set_id) AS setCount
        FROM collection_items ci
        JOIN cards c ON c.id = ci.card_id
        LEFT JOIN card_variants v ON v.card_id = ci.card_id AND v.variant_id = ci.variant_id
        """,
    )
    fun observeTotalsEur(): Flow<CollectionTotals>

    /**
     * What the collection was worth on [day]: each copy is valued at the most recent
     * [source] price recorded on or before that day. Copies with no price then count as 0.
     */
    @Query(
        """
        SELECT COALESCE(SUM(ci.quantity * (
            SELECT ph.price_cents FROM price_history ph
            WHERE ph.card_id = ci.card_id AND ph.variant_id = ci.variant_id
              AND ph.source = :source AND ph.currency = :currency
              AND ph.recorded_day <= :day
            ORDER BY ph.recorded_day DESC LIMIT 1
        )), 0)
        FROM collection_items ci
        """,
    )
    fun observeValueOnDay(day: Long, source: PriceSource, currency: String): Flow<Long>
}

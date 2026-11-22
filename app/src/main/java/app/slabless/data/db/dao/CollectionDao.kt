package app.slabless.data.db.dao

import androidx.room.Dao
import androidx.room.Embedded
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Relation
import androidx.room.Transaction
import androidx.room.Update
import app.slabless.data.db.entity.CardEntity
import app.slabless.data.db.entity.CollectionItemEntity
import app.slabless.data.db.entity.PriceSource
import kotlinx.coroutines.flow.Flow

/** An owned copy joined with its card. */
data class CollectionItemWithCard(
    @Embedded val item: CollectionItemEntity,
    @Relation(parentColumn = "card_id", entityColumn = "id")
    val card: CardEntity,
)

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

    @Query(
        """
        SELECT
            COALESCE(SUM(CASE WHEN c.latest_price_currency = :currency
                              THEN ci.quantity * c.latest_price_cents END), 0) AS totalValueCents,
            COALESCE(SUM(ci.quantity), 0) AS cardCount,
            COUNT(DISTINCT c.set_id) AS setCount
        FROM collection_items ci
        JOIN cards c ON c.id = ci.card_id
        """,
    )
    fun observeTotals(currency: String): Flow<CollectionTotals>

    /**
     * What the collection was worth on [day]: each copy is valued at the most recent
     * [source] price recorded on or before that day. Copies with no price then count as 0.
     */
    @Query(
        """
        SELECT COALESCE(SUM(ci.quantity * (
            SELECT ph.price_cents FROM price_history ph
            WHERE ph.card_id = ci.card_id AND ph.source = :source AND ph.currency = :currency
              AND ph.recorded_day <= :day
            ORDER BY ph.recorded_day DESC LIMIT 1
        )), 0)
        FROM collection_items ci
        """,
    )
    fun observeValueOnDay(day: Long, source: PriceSource, currency: String): Flow<Long>
}

package app.slabless.data.db.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import app.slabless.data.db.entity.CardDetails
import app.slabless.data.db.entity.CardEntity
import app.slabless.data.db.entity.PriceSource
import kotlinx.coroutines.flow.Flow

/** DAOs are interfaces; Room generates the implementation at build time (like Spring Data repositories). */
@Dao
interface CardDao {

    /** Returns -1 if the card already existed. Deliberately not REPLACE: that would delete and re-insert the row. */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIfAbsent(card: CardEntity): Long

    @Update(entity = CardEntity::class)
    suspend fun updateDetails(details: CardDetails)

    @Query("SELECT * FROM cards WHERE id = :id")
    suspend fun getById(id: String): CardEntity?

    @Query("SELECT * FROM cards WHERE id IN (:ids)")
    suspend fun getByIds(ids: List<String>): List<CardEntity>

    @Query("SELECT * FROM cards WHERE id = :id")
    fun observeById(id: String): Flow<CardEntity?>

    @Query(
        """
        UPDATE cards
        SET latest_price_cents = :priceCents, latest_price_currency = :currency,
            latest_price_source = :source, price_updated_at = :updatedAt
        WHERE id = :cardId
        """,
    )
    suspend fun updateLatestPrice(cardId: String, priceCents: Long, currency: String, source: PriceSource, updatedAt: Long)

    /** Records that prices were checked even though nothing changed (or none exist). */
    @Query("UPDATE cards SET price_updated_at = :checkedAt WHERE id = :cardId")
    suspend fun markPriceChecked(cardId: String, checkedAt: Long)

    /** Owned cards whose prices are missing or were last checked at/before [olderThan], oldest first. */
    @Query(
        """
        SELECT DISTINCT c.* FROM cards c
        JOIN collection_items ci ON ci.card_id = c.id
        WHERE c.price_updated_at IS NULL OR c.price_updated_at <= :olderThan
        ORDER BY COALESCE(c.price_updated_at, 0) ASC
        """,
    )
    suspend fun ownedCardsNeedingPrices(olderThan: Long): List<CardEntity>

    /** Most recent price check among owned cards, for "updated today" labels. */
    @Query("SELECT MAX(c.price_updated_at) FROM cards c JOIN collection_items ci ON ci.card_id = c.id")
    fun observeLastOwnedPriceUpdate(): kotlinx.coroutines.flow.Flow<Long?>

    @Query("DELETE FROM cards WHERE id = :id")
    suspend fun deleteById(id: String)
}

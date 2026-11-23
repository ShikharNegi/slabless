package app.slabless.data.db.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction
import app.slabless.data.db.entity.PriceHistoryEntity
import app.slabless.data.db.entity.PriceSource
import kotlinx.coroutines.flow.Flow

@Dao
interface PriceHistoryDao {

    @Insert
    suspend fun insert(entry: PriceHistoryEntity): Long

    @Query("UPDATE price_history SET price_cents = :priceCents, currency = :currency WHERE id = :id")
    suspend fun updatePrice(id: Long, priceCents: Long, currency: String)

    @Query(
        "SELECT * FROM price_history WHERE card_id = :cardId AND variant_id = :variantId " +
            "AND source = :source AND recorded_day = :day",
    )
    suspend fun find(cardId: String, variantId: String, source: PriceSource, day: Long): PriceHistoryEntity?

    /**
     * Records the price for a card/source/day, overwriting an earlier value from the same day.
     * Done as read-then-write in a transaction because SQLite's `ON CONFLICT DO UPDATE` needs
     * SQLite 3.24, newer than what Android 8.0 (our minSdk) ships.
     */
    @Transaction
    suspend fun record(
        cardId: String,
        source: PriceSource,
        priceCents: Long,
        currency: String,
        day: Long,
        variantId: String = "",
    ) {
        val existing = find(cardId, variantId, source, day)
        if (existing == null) {
            insert(
                PriceHistoryEntity(
                    cardId = cardId, variantId = variantId, source = source,
                    priceCents = priceCents, currency = currency, recordedDay = day,
                ),
            )
        } else {
            updatePrice(existing.id, priceCents, currency)
        }
    }

    @Query(
        "SELECT * FROM price_history WHERE card_id = :cardId AND variant_id = :variantId AND source = :source " +
            "ORDER BY recorded_day ASC",
    )
    fun observeForCard(cardId: String, source: PriceSource, variantId: String = ""): Flow<List<PriceHistoryEntity>>

    @Query("SELECT * FROM price_history WHERE card_id = :cardId AND source = :source ORDER BY recorded_day ASC")
    fun observeAllVariants(cardId: String, source: PriceSource): Flow<List<PriceHistoryEntity>>

    @Query("SELECT * FROM price_history WHERE card_id = :cardId ORDER BY recorded_day ASC, source ASC")
    suspend fun getForCard(cardId: String): List<PriceHistoryEntity>
}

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

    /**
     * [source] prices of the printings you own, for the collection value line: every entry after [fromDay], plus each
     * printing's last entry on or before it (the price the line starts from).
     */
    @Query(
        """
        SELECT ph.card_id AS cardId, ph.variant_id AS variantId, ph.recorded_day AS day, ph.price_cents AS cents
        FROM price_history ph
        WHERE ph.source = :source AND ph.currency = :currency
          AND EXISTS (SELECT 1 FROM collection_items ci WHERE ci.card_id = ph.card_id AND ci.variant_id = ph.variant_id)
          AND (ph.recorded_day > :fromDay OR ph.recorded_day = (
              SELECT MAX(p2.recorded_day) FROM price_history p2
              WHERE p2.card_id = ph.card_id AND p2.variant_id = ph.variant_id AND p2.source = :source
                AND p2.currency = :currency AND p2.recorded_day <= :fromDay))
        ORDER BY ph.recorded_day
        """,
    )
    fun observeOwnedSince(fromDay: Long, source: PriceSource, currency: String): Flow<List<DayPrice>>

    /** The first day a [source] price was recorded for any printing you own (when tracking started); null = never. */
    @Query(
        """
        SELECT MIN(ph.recorded_day) FROM price_history ph
        WHERE ph.source = :source AND ph.currency = :currency
          AND EXISTS (SELECT 1 FROM collection_items ci WHERE ci.card_id = ph.card_id AND ci.variant_id = ph.variant_id)
        """,
    )
    fun observeFirstOwnedDay(source: PriceSource, currency: String): Flow<Long?>

    @Query("SELECT * FROM price_history WHERE card_id = :cardId ORDER BY recorded_day ASC, source ASC")
    suspend fun getForCard(cardId: String): List<PriceHistoryEntity>
}

/** One recorded price of a printing (for the collection value line). */
data class DayPrice(val cardId: String, val variantId: String, val day: Long, val cents: Long)

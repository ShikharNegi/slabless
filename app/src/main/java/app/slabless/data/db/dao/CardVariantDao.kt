package app.slabless.data.db.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import app.slabless.data.db.entity.CardVariantEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface CardVariantDao {

    @Upsert
    suspend fun upsertAll(variants: List<CardVariantEntity>)

    @Query("SELECT * FROM card_variants WHERE card_id = :cardId ORDER BY sort_order")
    suspend fun forCard(cardId: String): List<CardVariantEntity>

    @Query("SELECT * FROM card_variants WHERE card_id = :cardId ORDER BY sort_order")
    fun observeForCard(cardId: String): Flow<List<CardVariantEntity>>

    @Query("DELETE FROM card_variants WHERE card_id = :cardId AND variant_id = :variantId")
    suspend fun delete(cardId: String, variantId: String)

    @Query("SELECT * FROM card_variants WHERE card_id = :cardId AND variant_id = :variantId")
    suspend fun get(cardId: String, variantId: String): CardVariantEntity?

    @Query(
        """
        UPDATE card_variants
        SET cardmarket_eur_cents = COALESCE(:eurCents, cardmarket_eur_cents),
            tcgplayer_usd_cents = COALESCE(:usdCents, tcgplayer_usd_cents),
            prices_updated_at = :updatedAt
        WHERE card_id = :cardId AND variant_id = :variantId
        """,
    )
    suspend fun updatePrices(cardId: String, variantId: String, eurCents: Long?, usdCents: Long?, updatedAt: Long)
}

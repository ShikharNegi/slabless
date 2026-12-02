package app.slabless.data.db.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Upsert
import app.slabless.data.db.entity.TradeOfferEntity
import app.slabless.data.db.entity.TradeWantEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface TradeDao {

    @Query("SELECT * FROM trade_offers ORDER BY added_at, collection_item_id")
    fun observeOffers(): Flow<List<TradeOfferEntity>>

    @Query("SELECT * FROM trade_wants ORDER BY added_at, card_id")
    fun observeWants(): Flow<List<TradeWantEntity>>

    @Query("SELECT * FROM trade_offers ORDER BY added_at, collection_item_id")
    suspend fun offers(): List<TradeOfferEntity>

    @Query("SELECT * FROM trade_wants ORDER BY added_at, card_id")
    suspend fun wants(): List<TradeWantEntity>

    /** Adds offers; a copy already on the sheet keeps what it had. */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun addOffers(offers: List<TradeOfferEntity>)

    @Query("UPDATE trade_offers SET quantity = :quantity WHERE collection_item_id = :itemId")
    suspend fun setOfferQuantity(itemId: Long, quantity: Int)

    @Query("DELETE FROM trade_offers WHERE collection_item_id = :itemId")
    suspend fun removeOffer(itemId: Long)

    @Upsert
    suspend fun upsertWant(want: TradeWantEntity)

    @Query("DELETE FROM trade_wants WHERE card_id = :cardId AND variant_id = :variantId")
    suspend fun removeWant(cardId: String, variantId: String)

    @Query("SELECT EXISTS(SELECT 1 FROM trade_wants WHERE card_id = :cardId)")
    fun observeWanted(cardId: String): Flow<Boolean>

    @Query("DELETE FROM trade_offers")
    suspend fun deleteAllOffers()

    @Query("DELETE FROM trade_wants")
    suspend fun deleteAllWants()

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertWants(wants: List<TradeWantEntity>)
}

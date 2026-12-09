package app.slabless.data.db.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction
import app.slabless.data.db.entity.SetCardEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface SetCardDao {

    @Query("SELECT * FROM set_cards WHERE set_id = :setId ORDER BY position")
    fun observeForSet(setId: String): Flow<List<SetCardEntity>>

    @Query("SELECT * FROM set_cards WHERE set_id = :setId ORDER BY position")
    suspend fun forSet(setId: String): List<SetCardEntity>

    @Query("SELECT * FROM set_cards WHERE card_id = :cardId")
    suspend fun getById(cardId: String): SetCardEntity?

    @Query("DELETE FROM set_cards WHERE set_id = :setId")
    suspend fun deleteForSet(setId: String)

    @Insert
    suspend fun insertAll(cards: List<SetCardEntity>)

    /** Swaps a set's whole card list for a fresh one (a card TCGdex dropped goes too). */
    @Transaction
    suspend fun replaceForSet(setId: String, cards: List<SetCardEntity>) {
        deleteForSet(setId)
        insertAll(cards)
    }
}

package app.slabless.data.db.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import app.slabless.data.db.entity.ReprintPictureEntity

@Dao
interface ReprintPictureDao {
    @Query("SELECT * FROM reprint_pictures WHERE card_id = :cardId")
    suspend fun get(cardId: String): ReprintPictureEntity?

    /** Cards looked up already: found, or not found since [notFoundSince] (older "not found" answers are asked again). */
    @Query("SELECT card_id FROM reprint_pictures WHERE card_id IN (:cardIds) AND (image IS NOT NULL OR checked_at >= :notFoundSince)")
    suspend fun checkedOf(cardIds: List<String>, notFoundSince: Long): List<String>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(row: ReprintPictureEntity)

    /** Copies the stand-in pictures onto the stored cards (after cards are written, or a picture is found). */
    @Query(
        "UPDATE cards SET stand_in_picture = (SELECT image FROM reprint_pictures r WHERE r.card_id = cards.id) " +
            "WHERE id IN (SELECT card_id FROM reprint_pictures)",
    )
    suspend fun applyToCards()

    /** Japanese cards ("ja@…") TCGdex has no picture for that haven't been matched to an English printing yet. */
    @Query(
        "SELECT id FROM cards WHERE id LIKE 'ja@%' AND image_small_url IS NULL AND image_large_url IS NULL " +
            "AND id NOT IN (SELECT card_id FROM reprint_pictures)",
    )
    fun observeJapaneseWithoutPicture(): kotlinx.coroutines.flow.Flow<List<String>>

    /** Same for the set pages' card lists (replaced weekly). */
    @Query(
        "UPDATE set_cards SET stand_in_picture = (SELECT image FROM reprint_pictures r WHERE r.card_id = set_cards.card_id) " +
            "WHERE card_id IN (SELECT card_id FROM reprint_pictures)",
    )
    suspend fun applyToSetCards()
}

package app.slabless.data.db.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import app.slabless.data.db.entity.CardLanguage
import app.slabless.data.db.entity.CardNameEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface CardNameDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(names: List<CardNameEntity>)

    @Query("SELECT * FROM card_names WHERE card_id = :cardId AND language = :language")
    suspend fun get(cardId: String, language: CardLanguage): CardNameEntity?

    @Query("SELECT * FROM card_names WHERE name != ''")
    fun observeAll(): Flow<List<CardNameEntity>>

    @Query("SELECT * FROM card_names WHERE card_id = :cardId AND name != ''")
    fun observeForCard(cardId: String): Flow<List<CardNameEntity>>

    /** Names of owned copies' own languages, for backups. */
    @Query(
        "SELECT * FROM card_names n WHERE EXISTS " +
            "(SELECT 1 FROM collection_items ci WHERE ci.card_id = n.card_id AND ci.language = n.language)",
    )
    suspend fun owned(): List<CardNameEntity>

    /** Owned copies in another language whose printed name isn't known yet (added while offline). */
    @Query(
        "SELECT DISTINCT ci.card_id AS cardId, ci.language AS language FROM collection_items ci WHERE ci.language != 'ENGLISH' " +
            "AND NOT EXISTS (SELECT 1 FROM card_names n WHERE n.card_id = ci.card_id AND n.language = ci.language) LIMIT :limit",
    )
    suspend fun missing(limit: Int): List<MissingCardName>
}

data class MissingCardName(val cardId: String, val language: CardLanguage)

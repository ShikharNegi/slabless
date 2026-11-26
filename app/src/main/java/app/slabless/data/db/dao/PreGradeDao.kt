package app.slabless.data.db.dao

import androidx.room.Dao
import androidx.room.Embedded
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Relation
import androidx.room.Transaction
import androidx.room.Update
import app.slabless.data.db.entity.CardEntity
import app.slabless.data.db.entity.PreGradeEntity
import kotlinx.coroutines.flow.Flow

data class PreGradeWithCard(
    @Embedded val preGrade: PreGradeEntity,
    @Relation(parentColumn = "card_id", entityColumn = "id")
    val card: CardEntity?,
)

@Dao
interface PreGradeDao {
    @Insert
    suspend fun insert(preGrade: PreGradeEntity): Long

    @Update
    suspend fun update(preGrade: PreGradeEntity)

    @Query("SELECT * FROM pre_grades WHERE id = :id")
    suspend fun getById(id: Long): PreGradeEntity?

    @Query("DELETE FROM pre_grades WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Transaction
    @Query("SELECT * FROM pre_grades ORDER BY created_at DESC, id DESC")
    fun observeAll(): Flow<List<PreGradeWithCard>>

    @Transaction
    @Query("SELECT * FROM pre_grades WHERE id = :id")
    fun observe(id: Long): Flow<PreGradeWithCard?>

    /** The most recent pre-grade, finished or not (Home's "Last pre-grade" card); null when there are none. */
    @Transaction
    @Query("SELECT * FROM pre_grades ORDER BY created_at DESC, id DESC LIMIT 1")
    fun observeLatest(): Flow<PreGradeWithCard?>

    @Transaction
    @Query("SELECT * FROM pre_grades WHERE card_id = :cardId ORDER BY created_at DESC LIMIT 1")
    fun observeLatestForCard(cardId: String): Flow<PreGradeWithCard?>

    /** Every pre-grade of one card, newest first (the card page's list). */
    @Transaction
    @Query("SELECT * FROM pre_grades WHERE card_id = :cardId ORDER BY created_at DESC, id DESC")
    fun observeForCard(cardId: String): Flow<List<PreGradeWithCard>>

    @Query("SELECT * FROM pre_grades WHERE link_status = :status ORDER BY id")
    suspend fun withLinkStatus(status: app.slabless.data.db.entity.CardLinkStatus): List<PreGradeEntity>

    @Query(
        """
        UPDATE pre_grades SET card_id = :cardId, link_status = :status, link_candidates = :candidates,
            collection_item_id = :itemId
        WHERE id = :id
        """,
    )
    suspend fun setLink(id: Long, cardId: String?, status: app.slabless.data.db.entity.CardLinkStatus?, candidates: String?, itemId: Long?)

    @Query("UPDATE pre_grades SET collection_item_id = :itemId WHERE id = :id")
    suspend fun setCopy(id: Long, itemId: Long?)

    @Query("SELECT * FROM pre_grades ORDER BY id")
    suspend fun all(): List<PreGradeEntity>

    @Query("SELECT * FROM pre_grades WHERE status = :status ORDER BY id")
    suspend fun withStatus(status: app.slabless.data.db.entity.PreGradeStatus): List<PreGradeEntity>

    @Query("UPDATE pre_grades SET analysis_done = :done WHERE id = :id")
    suspend fun setAnalysisDone(id: Long, done: Int)

    @Query("UPDATE pre_grades SET seen = 1 WHERE id = :id")
    suspend fun markSeen(id: Long)

    @Query("DELETE FROM pre_grades")
    suspend fun deleteAll()

    @Query("DELETE FROM pre_grades WHERE status = 'READY'")
    suspend fun deleteFinished()

    @Insert
    suspend fun insertAll(preGrades: List<PreGradeEntity>)
}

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

    @Transaction
    @Query("SELECT * FROM pre_grades WHERE card_id = :cardId ORDER BY created_at DESC LIMIT 1")
    fun observeLatestForCard(cardId: String): Flow<PreGradeWithCard?>

    @Query("SELECT * FROM pre_grades ORDER BY id")
    suspend fun all(): List<PreGradeEntity>

    @Query("DELETE FROM pre_grades")
    suspend fun deleteAll()

    @Insert
    suspend fun insertAll(preGrades: List<PreGradeEntity>)
}

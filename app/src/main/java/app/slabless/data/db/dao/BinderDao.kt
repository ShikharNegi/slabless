package app.slabless.data.db.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Update
import app.slabless.data.db.entity.BinderEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface BinderDao {

    @Query("SELECT * FROM binders ORDER BY sort_order, id")
    fun observeAll(): Flow<List<BinderEntity>>

    @Query("SELECT * FROM binders ORDER BY sort_order, id")
    suspend fun getAll(): List<BinderEntity>

    @Query("SELECT * FROM binders WHERE id = :id")
    suspend fun getById(id: Long): BinderEntity?

    @Query("SELECT * FROM binders WHERE lower(name) = lower(:name) LIMIT 1")
    suspend fun findByName(name: String): BinderEntity?

    @Query("SELECT COALESCE(MAX(sort_order), -1) FROM binders")
    suspend fun maxSortOrder(): Int

    @Insert
    suspend fun insert(binder: BinderEntity): Long

    @Update
    suspend fun update(binder: BinderEntity)

    @Update
    suspend fun updateAll(binders: List<BinderEntity>)

    @Query("UPDATE binders SET cover_card_id = :cardId WHERE id = :id")
    suspend fun setCover(id: Long, cardId: String?)

    /** Copies in the binder become Unsorted (foreign key ON DELETE SET NULL). */
    @Query("DELETE FROM binders WHERE id = :id")
    suspend fun delete(id: Long)
}

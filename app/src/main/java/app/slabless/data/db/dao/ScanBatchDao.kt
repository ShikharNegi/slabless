package app.slabless.data.db.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Update
import app.slabless.data.db.entity.CardCondition
import app.slabless.data.db.entity.ScanBatchItemEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface ScanBatchDao {

    @Insert
    suspend fun insert(item: ScanBatchItemEntity): Long

    @Update
    suspend fun update(item: ScanBatchItemEntity)

    @Query("SELECT * FROM scan_batch WHERE id = :id")
    suspend fun getById(id: Long): ScanBatchItemEntity?

    /** Newest scan first. */
    @Query("SELECT * FROM scan_batch ORDER BY scanned_at DESC, id DESC")
    fun observeAll(): Flow<List<ScanBatchItemEntity>>

    @Query("SELECT * FROM scan_batch ORDER BY scanned_at DESC, id DESC")
    suspend fun all(): List<ScanBatchItemEntity>

    @Query("UPDATE scan_batch SET condition = :condition")
    suspend fun setConditionForAll(condition: CardCondition)

    @Query("UPDATE scan_batch SET binder_id = :binderId")
    suspend fun setBinderForAll(binderId: Long?)

    @Query("DELETE FROM scan_batch WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM scan_batch")
    suspend fun deleteAll()
}

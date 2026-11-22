package app.slabless.data.db.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Update
import app.slabless.data.db.entity.PendingScanEntity
import app.slabless.data.db.entity.PendingScanStatus
import kotlinx.coroutines.flow.Flow

@Dao
interface PendingScanDao {

    @Insert
    suspend fun insert(scan: PendingScanEntity): Long

    @Update
    suspend fun update(scan: PendingScanEntity)

    @Query("DELETE FROM pending_scans WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("SELECT * FROM pending_scans WHERE id = :id")
    suspend fun getById(id: Long): PendingScanEntity?

    @Query("SELECT * FROM pending_scans WHERE status = :status ORDER BY created_at ASC")
    suspend fun getByStatus(status: PendingScanStatus): List<PendingScanEntity>

    @Query("SELECT * FROM pending_scans ORDER BY created_at DESC")
    fun observeAll(): Flow<List<PendingScanEntity>>
}

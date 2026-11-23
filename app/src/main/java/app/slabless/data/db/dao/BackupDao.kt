package app.slabless.data.db.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Upsert
import app.slabless.data.db.entity.BinderEntity
import app.slabless.data.db.entity.CardEntity
import app.slabless.data.db.entity.CardVariantEntity
import app.slabless.data.db.entity.CollectionItemEntity
import app.slabless.data.db.entity.PendingScanEntity
import app.slabless.data.db.entity.PriceHistoryEntity

/** Bulk reads/writes for backup and restore. */
@Dao
interface BackupDao {

    @Query("SELECT * FROM collection_items ORDER BY id")
    suspend fun allCopies(): List<CollectionItemEntity>

    @Query("SELECT * FROM pending_scans ORDER BY id")
    suspend fun allPending(): List<PendingScanEntity>

    /** Cards referenced by owned copies or by pending scans' cached candidates. */
    @Query("SELECT * FROM cards WHERE id IN (:ids)")
    suspend fun cards(ids: List<String>): List<CardEntity>

    @Query("SELECT * FROM card_variants WHERE card_id IN (:cardIds)")
    suspend fun variants(cardIds: List<String>): List<CardVariantEntity>

    @Query("SELECT * FROM price_history WHERE card_id IN (:cardIds) ORDER BY card_id, variant_id, source, recorded_day")
    suspend fun history(cardIds: List<String>): List<PriceHistoryEntity>

    @Query("SELECT * FROM binders ORDER BY sort_order, id")
    suspend fun allBinders(): List<BinderEntity>

    @Query("DELETE FROM binders")
    suspend fun deleteAllBinders()

    @Insert
    suspend fun insertBinders(binders: List<BinderEntity>)

    @Query("DELETE FROM collection_items")
    suspend fun deleteAllCopies()

    @Query("DELETE FROM pending_scans")
    suspend fun deleteAllPending()

    /** Update-or-insert; never deletes, so owned copies referencing a card stay valid. */
    @Upsert
    suspend fun upsertCards(cards: List<CardEntity>)

    @Upsert
    suspend fun upsertVariants(variants: List<CardVariantEntity>)

    @Insert
    suspend fun insertCopies(copies: List<CollectionItemEntity>)

    @Insert
    suspend fun insertPending(scans: List<PendingScanEntity>)

    /** History from the file wins over an entry for the same card/variant/source/day. */
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertHistory(history: List<PriceHistoryEntity>)

    @Query("DELETE FROM price_history WHERE card_id IN (:cardIds)")
    suspend fun deleteHistory(cardIds: List<String>)
}

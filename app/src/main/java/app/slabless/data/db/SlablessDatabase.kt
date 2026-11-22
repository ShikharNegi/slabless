package app.slabless.data.db

import androidx.room.AutoMigration
import androidx.room.Database
import androidx.room.RoomDatabase
import app.slabless.data.db.dao.CardDao
import app.slabless.data.db.dao.CollectionDao
import app.slabless.data.db.dao.PendingScanDao
import app.slabless.data.db.dao.PriceHistoryDao
import app.slabless.data.db.dao.SetDao
import app.slabless.data.db.entity.CardEntity
import app.slabless.data.db.entity.CollectionItemEntity
import app.slabless.data.db.entity.PendingScanEntity
import app.slabless.data.db.entity.PriceHistoryEntity
import app.slabless.data.db.entity.SetEntity

/**
 * Bump [version] and add a migration whenever an entity changes; the exported schema in
 * app/schemas/ lets tests check each migration (similar to Flyway scripts).
 *
 * v2: adds `sets` and `pending_scans`. New tables only, so Room can generate the
 * migration itself (AutoMigration) by diffing the v1 and v2 schema files.
 */
@Database(
    entities = [
        CardEntity::class,
        CollectionItemEntity::class,
        PriceHistoryEntity::class,
        SetEntity::class,
        PendingScanEntity::class,
    ],
    version = 2,
    exportSchema = true,
    autoMigrations = [AutoMigration(from = 1, to = 2)],
)
abstract class SlablessDatabase : RoomDatabase() {
    abstract fun cardDao(): CardDao
    abstract fun collectionDao(): CollectionDao
    abstract fun priceHistoryDao(): PriceHistoryDao
    abstract fun setDao(): SetDao
    abstract fun pendingScanDao(): PendingScanDao

    companion object {
        const val NAME = "slabless.db"
    }
}

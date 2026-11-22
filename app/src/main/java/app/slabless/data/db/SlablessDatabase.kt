package app.slabless.data.db

import androidx.room.Database
import androidx.room.RoomDatabase
import app.slabless.data.db.dao.CardDao
import app.slabless.data.db.dao.CollectionDao
import app.slabless.data.db.dao.PriceHistoryDao
import app.slabless.data.db.entity.CardEntity
import app.slabless.data.db.entity.CollectionItemEntity
import app.slabless.data.db.entity.PriceHistoryEntity

/**
 * Bump [version] and add a Migration whenever an entity changes; the exported schema in
 * app/schemas/ lets tests check each migration (similar to Flyway scripts).
 */
@Database(
    entities = [CardEntity::class, CollectionItemEntity::class, PriceHistoryEntity::class],
    version = 1,
    exportSchema = true,
)
abstract class SlablessDatabase : RoomDatabase() {
    abstract fun cardDao(): CardDao
    abstract fun collectionDao(): CollectionDao
    abstract fun priceHistoryDao(): PriceHistoryDao

    companion object {
        const val NAME = "slabless.db"
    }
}

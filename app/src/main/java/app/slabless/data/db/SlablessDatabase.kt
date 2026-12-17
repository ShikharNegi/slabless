package app.slabless.data.db

import androidx.room.AutoMigration
import androidx.room.Database
import androidx.room.RoomDatabase
import app.slabless.data.db.dao.BackupDao
import app.slabless.data.db.dao.BinderDao
import app.slabless.data.db.dao.CardDao
import app.slabless.data.db.dao.CardNameDao
import app.slabless.data.db.dao.CardVariantDao
import app.slabless.data.db.dao.CollectionDao
import app.slabless.data.db.dao.PendingScanDao
import app.slabless.data.db.dao.PreGradeDao
import app.slabless.data.db.dao.PriceHistoryDao
import app.slabless.data.db.dao.ReprintPictureDao
import app.slabless.data.db.dao.ScanBatchDao
import app.slabless.data.db.dao.SetCardDao
import app.slabless.data.db.dao.SetDao
import app.slabless.data.db.dao.TradeDao
import app.slabless.data.db.entity.BinderEntity
import app.slabless.data.db.entity.CardEntity
import app.slabless.data.db.entity.CardNameEntity
import app.slabless.data.db.entity.CardVariantEntity
import app.slabless.data.db.entity.CollectionItemEntity
import app.slabless.data.db.entity.PendingScanEntity
import app.slabless.data.db.entity.PreGradeEntity
import app.slabless.data.db.entity.PriceHistoryEntity
import app.slabless.data.db.entity.ReprintPictureEntity
import app.slabless.data.db.entity.ScanBatchItemEntity
import app.slabless.data.db.entity.SetCardEntity
import app.slabless.data.db.entity.SetEntity
import app.slabless.data.db.entity.TradeOfferEntity
import app.slabless.data.db.entity.TradeWantEntity

/**
 * Bump [version] and add a migration whenever an entity changes; the exported schema in
 * app/schemas/ lets tests check each migration (similar to Flyway scripts).
 *
 * v2: adds `sets` and `pending_scans`. New tables only, so Room can generate the
 * migration itself (AutoMigration) by diffing the v1 and v2 schema files.
 * v3: adds `card_variants`, plus `variant_id` (default "") on `collection_items` and
 * `price_history`, whose unique index now includes the variant. Also auto-generated.
 * v4: Cardmarket 7-/30-day averages on `card_variants`.
 * v5: `binders`, plus `collection_items.binder_id` (null = Unsorted). Adding a foreign key
 * makes Room rebuild `collection_items` during the auto-migration; data is copied over.
 * v6: `pre_grades` (centering per side, optional card link, estimated range).
 * v7: `pre_grades.grade_likely` and `pre_grades.close_ups` (close-up marks as JSON).
 * v8: `pre_grades.user_edits` (flaws added by hand, marks dismissed; JSON).
 * v9: `scan_batch` (the scan tray: cards scanned but not yet added).
 * v10: `pre_grades` outline check columns. v11: background analysis columns.
 * v12: `pre_grades.surface` (the surface check's possible marks, JSON).
 * v13: `pre_grades` card link (what was read, link status, candidates) and `collection_item_id`
 * (which copy; a new foreign key, so Room rebuilds the table during the auto-migration).
 * v14: `pre_grades.from_photo`. v15: `cards.own_picture` (the user's own picture where TCGdex has none).
 * v16: `set_cards` (each set's card list, for set progress) and `sets.cards_fetched_at`.
 * v21: `reprint_pictures` and `cards`/`set_cards.stand_in_picture` (a Classic Collection reprint shows its original's
 * picture). v20: `card_variants` marketplace product numbers.
 * v22: the language a copy is printed in (`language` on `collection_items`, `scan_batch`, `pending_scans`) and
 * `card_names` (names as printed in other languages).
 * v17: the trade sheet: `trade_offers` (copies offered, FK CASCADE) and `trade_wants` (cards looked for).
 */
@Database(
    entities = [
        CardEntity::class,
        CollectionItemEntity::class,
        PriceHistoryEntity::class,
        SetEntity::class,
        PendingScanEntity::class,
        CardVariantEntity::class,
        BinderEntity::class,
        PreGradeEntity::class,
        ScanBatchItemEntity::class,
        SetCardEntity::class,
        ReprintPictureEntity::class,
        TradeOfferEntity::class,
        TradeWantEntity::class,
        CardNameEntity::class,
    ],
    version = 22,
    exportSchema = true,
    autoMigrations = [
        AutoMigration(from = 1, to = 2),
        AutoMigration(from = 2, to = 3),
        AutoMigration(from = 3, to = 4),
        AutoMigration(from = 4, to = 5),
        AutoMigration(from = 5, to = 6),
        AutoMigration(from = 6, to = 7),
        AutoMigration(from = 7, to = 8),
        AutoMigration(from = 8, to = 9),
        AutoMigration(from = 9, to = 10),
        AutoMigration(from = 10, to = 11),
        AutoMigration(from = 11, to = 12),
        AutoMigration(from = 12, to = 13),
        AutoMigration(from = 13, to = 14),
        AutoMigration(from = 14, to = 15),
        AutoMigration(from = 15, to = 16),
        AutoMigration(from = 16, to = 17),
        AutoMigration(from = 17, to = 18),
        AutoMigration(from = 18, to = 19),
        AutoMigration(from = 19, to = 20),
        AutoMigration(from = 20, to = 21),
        AutoMigration(from = 21, to = 22),
    ],
)
abstract class SlablessDatabase : RoomDatabase() {
    abstract fun cardDao(): CardDao
    abstract fun cardNameDao(): CardNameDao
    abstract fun backupDao(): BackupDao
    abstract fun binderDao(): BinderDao
    abstract fun preGradeDao(): PreGradeDao
    abstract fun cardVariantDao(): CardVariantDao
    abstract fun collectionDao(): CollectionDao
    abstract fun priceHistoryDao(): PriceHistoryDao
    abstract fun setDao(): SetDao
    abstract fun pendingScanDao(): PendingScanDao
    abstract fun scanBatchDao(): ScanBatchDao
    abstract fun setCardDao(): SetCardDao
    abstract fun reprintPictureDao(): ReprintPictureDao
    abstract fun tradeDao(): TradeDao

    companion object {
        const val NAME = "slabless.db"
    }
}

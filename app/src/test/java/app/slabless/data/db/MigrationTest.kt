package app.slabless.data.db

import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.slabless.data.db.entity.PendingScanEntity
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Upgrades a real v1 database file (built from app/schemas/…/1.json) and checks data survives. */
@RunWith(AndroidJUnit4::class)
class MigrationTest {

    private val dbName = "migration-test.db"

    @get:Rule
    val helper = MigrationTestHelper(InstrumentationRegistry.getInstrumentation(), SlablessDatabase::class.java, emptyList()) { config ->
        // Room compares this name with what follows the last "/" of the file's path, which on Windows is the whole path
        val path = config.context.getDatabasePath(config.name).path
        object : SupportSQLiteOpenHelper by FrameworkSQLiteOpenHelperFactory().create(config) {
            override val databaseName = path.substringAfterLast('/')
        }
    }

    @Test
    fun `v1 to v3 keeps the collection and adds the new tables`() = runTest {
        helper.createDatabase(dbName, 1).apply {
            execSQL(
                "INSERT INTO cards (id, name, set_id, set_name, set_code, number, set_printed_total, rarity, " +
                    "image_small_url, image_large_url) VALUES ('s-1', 'Card', 's', 'Set', NULL, '1', 100, NULL, NULL, NULL)",
            )
            execSQL(
                "INSERT INTO collection_items (card_id, quantity, condition, purchase_price_cents, purchase_currency, date_added) " +
                    "VALUES ('s-1', 2, 'NEAR_MINT', 150, 'EUR', 42)",
            )
            close()
        }

        // Validates that each migrated schema exactly matches what that version expects.
        helper.runMigrationsAndValidate(dbName, 2, true).close()
        helper.runMigrationsAndValidate(dbName, 3, true).close()
        helper.runMigrationsAndValidate(dbName, 4, true).close()
        helper.runMigrationsAndValidate(dbName, 5, true).close()
        helper.runMigrationsAndValidate(dbName, 6, true).close()
        helper.runMigrationsAndValidate(dbName, 7, true).close()
        helper.runMigrationsAndValidate(dbName, 8, true).close()

        val db = Room.databaseBuilder(
            InstrumentationRegistry.getInstrumentation().targetContext, SlablessDatabase::class.java, dbName,
        ).allowMainThreadQueries().build()
        try {
            assertThat(db.collectionDao().getById(1)!!.quantity).isEqualTo(2)
            assertThat(db.setDao().count()).isEqualTo(0)
            db.pendingScanDao().insert(PendingScanEntity(collectorNumber = "1", printedTotal = "100", nameGuess = null, createdAt = 0))
            assertThat(db.pendingScanDao().getById(1)).isNotNull()
            assertThat(db.collectionDao().getById(1)!!.variantId).isEqualTo("")
            assertThat(db.collectionDao().getById(1)!!.binderId).isNull() // existing cards land in Unsorted
        } finally {
            db.close()
        }
    }

    @Test
    fun `v2 to v3 keeps price history and allows per-variant prices on the same day`() = runTest {
        helper.createDatabase(dbName, 2).apply {
            execSQL(
                "INSERT INTO cards (id, name, set_id, set_name, set_code, number, set_printed_total, rarity, " +
                    "image_small_url, image_large_url) VALUES ('s-1', 'Card', 's', 'Set', NULL, '1', 100, NULL, NULL, NULL)",
            )
            execSQL(
                "INSERT INTO price_history (card_id, source, price_cents, currency, recorded_day) " +
                    "VALUES ('s-1', 'CARDMARKET', 120, 'EUR', 20000)",
            )
            close()
        }
        helper.runMigrationsAndValidate(dbName, 3, true).close()
        helper.runMigrationsAndValidate(dbName, 4, true).close()
        helper.runMigrationsAndValidate(dbName, 5, true).close()
        helper.runMigrationsAndValidate(dbName, 6, true).close()
        helper.runMigrationsAndValidate(dbName, 7, true).close()
        helper.runMigrationsAndValidate(dbName, 8, true).close()

        val db = Room.databaseBuilder(
            InstrumentationRegistry.getInstrumentation().targetContext, SlablessDatabase::class.java, dbName,
        ).allowMainThreadQueries().build()
        try {
            val dao = db.priceHistoryDao()
            dao.record("s-1", app.slabless.data.db.entity.PriceSource.CARDMARKET, 900, "EUR", 20000, variantId = "rev")
            val history = dao.getForCard("s-1")
            assertThat(history.map { it.variantId to it.priceCents }).containsExactly("" to 120L, "rev" to 900L)
        } finally {
            db.close()
        }
    }

    @Test
    fun `v6 to v7 keeps pre-grades and adds room for close-up marks`() = runTest {
        helper.createDatabase(dbName, 6).apply {
            execSQL(
                "INSERT INTO pre_grades (image_key, created_at, card_id, front_left, front_right, front_top, front_bottom, " +
                    "back_left, back_right, back_top, back_bottom, has_back, grade_low, grade_high) " +
                    "VALUES ('k', 5, NULL, 240, 250, 300, 230, NULL, NULL, NULL, NULL, 0, NULL, NULL)",
            )
            close()
        }
        helper.runMigrationsAndValidate(dbName, 7, true).close()
        helper.runMigrationsAndValidate(dbName, 8, true).close()
        val db = Room.databaseBuilder(
            InstrumentationRegistry.getInstrumentation().targetContext, SlablessDatabase::class.java, dbName,
        ).allowMainThreadQueries().build()
        try {
            val row = db.preGradeDao().all().single()
            assertThat(row.frontTop).isEqualTo(300)
            assertThat(row.closeUps).isNull()
            assertThat(row.gradeLikely).isNull()
            assertThat(row.userEdits).isNull()
        } finally {
            db.close()
        }
    }

    @Test
    fun `v8 to v9 keeps waiting scans and adds an empty scan tray`() = runTest {
        helper.createDatabase(dbName, 8).apply {
            execSQL(
                "INSERT INTO pending_scans (collector_number, printed_total, name_guess, created_at, status, attempts) " +
                    "VALUES ('125', '197', NULL, 5, 'PENDING', 0)",
            )
            close()
        }
        helper.runMigrationsAndValidate(dbName, 9, true).close()
        val db = Room.databaseBuilder(
            InstrumentationRegistry.getInstrumentation().targetContext, SlablessDatabase::class.java, dbName,
        ).allowMainThreadQueries().build()
        try {
            assertThat(db.pendingScanDao().getById(1)?.collectorNumber).isEqualTo("125")
            assertThat(db.scanBatchDao().all()).isEmpty()
        } finally {
            db.close()
        }
    }

    @Test
    fun `v9 to v10 keeps pre-grades and leaves their centering undoubted`() = runTest {
        helper.createDatabase(dbName, 9).apply {
            execSQL(
                "INSERT INTO pre_grades (image_key, created_at, card_id, front_left, front_right, front_top, front_bottom, " +
                    "back_left, back_right, back_top, back_bottom, has_back, grade_low, grade_high, grade_likely, close_ups, user_edits) " +
                    "VALUES ('k', 5, NULL, 240, 250, 300, 230, NULL, NULL, NULL, NULL, 0, 7, 9, 9, NULL, NULL)",
            )
            close()
        }
        helper.runMigrationsAndValidate(dbName, 10, true).close()
        val db = Room.databaseBuilder(
            InstrumentationRegistry.getInstrumentation().targetContext, SlablessDatabase::class.java, dbName,
        ).allowMainThreadQueries().build()
        try {
            val row = db.preGradeDao().all().single()
            assertThat(row.frontTop).isEqualTo(300)
            assertThat(row.frontOutlineViews).isNull()
            assertThat(row.backOutlineAgree).isNull()
        } finally {
            db.close()
        }
    }

    @Test
    fun `v10 to v11 keeps pre-grades as finished and seen`() = runTest {
        helper.createDatabase(dbName, 10).apply {
            execSQL(
                "INSERT INTO pre_grades (image_key, created_at, card_id, front_left, front_right, front_top, front_bottom, " +
                    "back_left, back_right, back_top, back_bottom, has_back, grade_low, grade_high, grade_likely, close_ups, user_edits) " +
                    "VALUES ('k', 5, NULL, 240, 250, 300, 230, NULL, NULL, NULL, NULL, 0, 7, 9, 9, NULL, NULL)",
            )
            close()
        }
        helper.runMigrationsAndValidate(dbName, 11, true).close()
        val db = Room.databaseBuilder(
            InstrumentationRegistry.getInstrumentation().targetContext, SlablessDatabase::class.java, dbName,
        ).allowMainThreadQueries().build()
        try {
            val row = db.preGradeDao().all().single()
            assertThat(row.status).isEqualTo(app.slabless.data.db.entity.PreGradeStatus.READY)
            assertThat(row.seen).isTrue()
            assertThat(row.gradeLikely).isEqualTo(9)
        } finally {
            db.close()
        }
    }

    @Test
    fun `v11 to v12 keeps pre-grades, with no surface check`() = runTest {
        helper.createDatabase(dbName, 11).apply {
            execSQL(
                "INSERT INTO pre_grades (image_key, created_at, card_id, front_left, front_right, front_top, front_bottom, " +
                    "back_left, back_right, back_top, back_bottom, has_back, grade_low, grade_high, grade_likely, close_ups, user_edits, " +
                    "status, seen, analysis_done, analysis_total) " +
                    "VALUES ('k', 5, NULL, 240, 250, 300, 230, NULL, NULL, NULL, NULL, 0, 7, 9, 9, NULL, NULL, 'READY', 1, 0, 0)",
            )
            close()
        }
        helper.runMigrationsAndValidate(dbName, 12, true).close()
        val db = Room.databaseBuilder(
            InstrumentationRegistry.getInstrumentation().targetContext, SlablessDatabase::class.java, dbName,
        ).allowMainThreadQueries().build()
        try {
            val row = db.preGradeDao().all().single()
            assertThat(row.surface).isNull()
            assertThat(row.gradeLikely).isEqualTo(9)
        } finally {
            db.close()
        }
    }

    @Test
    fun `v12 to v13 keeps pre-grades and their card, with no reading or copy`() = runTest {
        helper.createDatabase(dbName, 12).apply {
            execSQL(
                "INSERT INTO cards (id, name, set_id, set_name, number) VALUES ('s1-7', 'Leafling', 's1', 'Set One', '7')",
            )
            execSQL(
                "INSERT INTO pre_grades (image_key, created_at, card_id, front_left, front_right, front_top, front_bottom, " +
                    "back_left, back_right, back_top, back_bottom, has_back, grade_low, grade_high, grade_likely, close_ups, user_edits, " +
                    "status, seen, analysis_done, analysis_total, surface) " +
                    "VALUES ('k', 5, 's1-7', 240, 250, 300, 230, NULL, NULL, NULL, NULL, 0, 7, 9, 9, NULL, NULL, 'READY', 1, 0, 0, '{}')",
            )
            close()
        }
        helper.runMigrationsAndValidate(dbName, 13, true).close()
        val db = Room.databaseBuilder(
            InstrumentationRegistry.getInstrumentation().targetContext, SlablessDatabase::class.java, dbName,
        ).allowMainThreadQueries().build()
        try {
            val row = db.preGradeDao().all().single()
            assertThat(row.cardId).isEqualTo("s1-7")
            assertThat(row.surface).isEqualTo("{}")
            assertThat(row.linkStatus).isNull()
            assertThat(row.collectionItemId).isNull()
        } finally {
            db.close()
        }
    }

    @Test
    fun `v13 to v14 keeps pre-grades as video checks`() = runTest {
        helper.createDatabase(dbName, 13).apply {
            execSQL(
                "INSERT INTO pre_grades (image_key, created_at, front_left, front_right, front_top, front_bottom, has_back, " +
                    "grade_low, grade_high, grade_likely, status, seen, analysis_done, analysis_total) " +
                    "VALUES ('k', 5, 240, 250, 300, 230, 0, 7, 9, 9, 'READY', 1, 0, 0)",
            )
            close()
        }
        helper.runMigrationsAndValidate(dbName, 14, true).close()
        val db = Room.databaseBuilder(
            InstrumentationRegistry.getInstrumentation().targetContext, SlablessDatabase::class.java, dbName,
        ).allowMainThreadQueries().build()
        try {
            val row = db.preGradeDao().all().single()
            assertThat(row.imageKey).isEqualTo("k")
            assertThat(row.fromPhoto).isFalse()
        } finally {
            db.close()
        }
    }

    @Test
    fun `v14 to v15 keeps cards, with no picture of the user's own`() = runTest {
        helper.createDatabase(dbName, 14).apply {
            execSQL(
                "INSERT INTO cards (id, name, set_id, set_name, number, image_small_url) " +
                    "VALUES ('mep-005', 'Promo card', 'mep', 'Promos', '005', NULL)",
            )
            close()
        }
        helper.runMigrationsAndValidate(dbName, 15, true).close()
        val db = Room.databaseBuilder(
            InstrumentationRegistry.getInstrumentation().targetContext, SlablessDatabase::class.java, dbName,
        ).allowMainThreadQueries().build()
        try {
            val card = db.cardDao().getById("mep-005")!!
            assertThat(card.name).isEqualTo("Promo card")
            assertThat(card.ownPicture).isNull()
            assertThat(card.smallPicture).isNull()
        } finally {
            db.close()
        }
    }

    @Test
    fun `v15 to v16 keeps sets and adds an empty card list table`() = runTest {
        helper.createDatabase(dbName, 15).apply {
            execSQL("INSERT INTO sets (id, name, printed_total, total, listed_at) VALUES ('s1', 'Sample Set', 197, 230, 5)")
            close()
        }
        helper.runMigrationsAndValidate(dbName, 16, true).close()
        val db = Room.databaseBuilder(
            InstrumentationRegistry.getInstrumentation().targetContext, SlablessDatabase::class.java, dbName,
        ).allowMainThreadQueries().build()
        try {
            val set = db.setDao().getById("s1")!!
            assertThat(set.printedTotal).isEqualTo(197)
            assertThat(set.cardsFetchedAt).isNull()
            assertThat(db.setCardDao().forSet("s1")).isEmpty()
        } finally {
            db.close()
        }
    }

    @Test
    fun `v16 to v17 keeps copies and adds an empty trade sheet`() = runTest {
        helper.createDatabase(dbName, 16).apply {
            execSQL("INSERT INTO cards (id, name, set_id, set_name, number) VALUES ('c1', 'Sample', 's1', 'Sample Set', '1')")
            execSQL("INSERT INTO collection_items (id, card_id, variant_id, quantity, condition, purchase_currency, date_added) VALUES (1, 'c1', '', 2, 'NEAR_MINT', 'EUR', 5)")
            close()
        }
        helper.runMigrationsAndValidate(dbName, 17, true).close()
        val db = Room.databaseBuilder(
            InstrumentationRegistry.getInstrumentation().targetContext, SlablessDatabase::class.java, dbName,
        ).allowMainThreadQueries().build()
        try {
            assertThat(db.collectionDao().getById(1)?.quantity).isEqualTo(2)
            assertThat(db.tradeDao().offers()).isEmpty()
            assertThat(db.tradeDao().wants()).isEmpty()
        } finally {
            db.close()
        }
    }

    @Test
    fun `v17 to v18 keeps pre-grades and leaves their front layout to be looked at`() = runTest {
        helper.createDatabase(dbName, 17).apply {
            execSQL("INSERT INTO pre_grades (id, image_key, created_at, front_left, front_right, front_top, front_bottom, has_back) VALUES (1, 'k', 5, 730, 320, 310, 650, 0)")
            close()
        }
        helper.runMigrationsAndValidate(dbName, 18, true).close()
        val db = Room.databaseBuilder(
            InstrumentationRegistry.getInstrumentation().targetContext, SlablessDatabase::class.java, dbName,
        ).allowMainThreadQueries().build()
        try {
            val row = db.preGradeDao().getById(1)!!
            assertThat(row.frontLeft).isEqualTo(730)
            assertThat(row.frontLayout).isNull()
        } finally {
            db.close()
        }
    }

    @Test
    fun `v18 to v19 keeps binders, with their cover left automatic`() = runTest {
        helper.createDatabase(dbName, 18).apply {
            execSQL("INSERT INTO binders (id, name, color, sort_order, created_at) VALUES (1, 'Holo', 'blue', 0, 5)")
            close()
        }
        helper.runMigrationsAndValidate(dbName, 19, true).close()
        val db = Room.databaseBuilder(
            InstrumentationRegistry.getInstrumentation().targetContext, SlablessDatabase::class.java, dbName,
        ).allowMainThreadQueries().build()
        try {
            val binder = db.binderDao().getById(1)!!
            assertThat(binder.name).isEqualTo("Holo")
            assertThat(binder.coverCardId).isNull()
        } finally {
            db.close()
        }
    }

    @Test
    fun `v19 to v20 keeps printings, with no listing numbers until the next refresh`() = runTest {
        helper.createDatabase(dbName, 19).apply {
            execSQL("INSERT INTO cards (id, name, set_id, set_name, number) VALUES ('s1-1', 'Card', 's1', 'Set', '1')")
            execSQL("INSERT INTO card_variants (card_id, variant_id, type, label, sort_order, cardmarket_eur_cents) VALUES ('s1-1', 'n', 'normal', 'Normal', 0, 18)")
            close()
        }
        helper.runMigrationsAndValidate(dbName, 20, true).close()
        val db = Room.databaseBuilder(
            InstrumentationRegistry.getInstrumentation().targetContext, SlablessDatabase::class.java, dbName,
        ).allowMainThreadQueries().build()
        try {
            val v = db.cardVariantDao().get("s1-1", "n")!!
            assertThat(v.cardmarketEurCents).isEqualTo(18)
            assertThat(v.cardmarketProductId).isNull()
            assertThat(v.tcgplayerProductId).isNull()
        } finally {
            db.close()
        }
    }

    @Test
    fun `v20 to v21 keeps cards and set lists, with no stand-in pictures yet`() = runTest {
        helper.createDatabase(dbName, 20).apply {
            execSQL("INSERT INTO cards (id, name, set_id, set_name, number) VALUES ('c-1', 'Card', 'c', 'Set', '1')")
            execSQL("INSERT INTO set_cards (card_id, set_id, local_id, name, image, position) VALUES ('c-1', 'c', '1', 'Card', NULL, 0)")
            close()
        }
        helper.runMigrationsAndValidate(dbName, 21, true).close()
        val db = Room.databaseBuilder(
            InstrumentationRegistry.getInstrumentation().targetContext, SlablessDatabase::class.java, dbName,
        ).allowMainThreadQueries().build()
        try {
            assertThat(db.cardDao().getById("c-1")!!.standInPicture).isNull()
            assertThat(db.setCardDao().getById("c-1")!!.standInPicture).isNull()
            assertThat(db.reprintPictureDao().get("c-1")).isNull()
        } finally {
            db.close()
        }
    }

    @Test
    fun `v21 to v22 makes every copy and waiting scan English`() = runTest {
        helper.createDatabase(dbName, 21).apply {
            execSQL("INSERT INTO cards (id, name, set_id, set_name, number) VALUES ('c-1', 'Card', 'c', 'Set', '1')")
            execSQL("INSERT INTO collection_items (card_id, quantity, condition, purchase_currency, date_added) VALUES ('c-1', 2, 'NEAR_MINT', 'EUR', 1)")
            execSQL("INSERT INTO pending_scans (created_at, status, attempts, name_guess) VALUES (1, 'PENDING', 0, 'Card')")
            execSQL("INSERT INTO scan_batch (scanned_at, quantity, condition) VALUES (1, 1, 'NEAR_MINT')")
            close()
        }
        helper.runMigrationsAndValidate(dbName, 22, true).close()
        val db = Room.databaseBuilder(
            InstrumentationRegistry.getInstrumentation().targetContext, SlablessDatabase::class.java, dbName,
        ).allowMainThreadQueries().build()
        try {
            val english = app.slabless.data.db.entity.CardLanguage.ENGLISH
            val copy = db.collectionDao().copiesOf("c-1").single()
            assertThat(copy.quantity to copy.language).isEqualTo(2 to english)
            assertThat(db.backupDao().allPending().single().language).isEqualTo(english)
            assertThat(db.scanBatchDao().all().single().language).isEqualTo(english)
            assertThat(db.cardNameDao().owned()).isEmpty()
        } finally {
            db.close()
        }
    }
}

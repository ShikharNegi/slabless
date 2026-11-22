package app.slabless.data.db

import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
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
    val helper = MigrationTestHelper(InstrumentationRegistry.getInstrumentation(), SlablessDatabase::class.java)

    @Test
    fun `v1 to v2 keeps the collection and adds the new tables`() = runTest {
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

        // Validates that the migrated schema exactly matches what v2 expects.
        helper.runMigrationsAndValidate(dbName, 2, true).close()

        val db = Room.databaseBuilder(
            InstrumentationRegistry.getInstrumentation().targetContext, SlablessDatabase::class.java, dbName,
        ).allowMainThreadQueries().build()
        try {
            assertThat(db.collectionDao().getById(1)!!.quantity).isEqualTo(2)
            assertThat(db.setDao().count()).isEqualTo(0)
            db.pendingScanDao().insert(PendingScanEntity(collectorNumber = "1", printedTotal = "100", nameGuess = null, createdAt = 0))
            assertThat(db.pendingScanDao().getById(1)).isNotNull()
        } finally {
            db.close()
        }
    }
}

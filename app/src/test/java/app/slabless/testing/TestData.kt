package app.slabless.testing

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import app.slabless.data.db.SlablessDatabase
import app.slabless.data.db.entity.CardEntity
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset

/** In-memory Room database: real SQLite (via Robolectric), discarded after each test. */
fun inMemoryDatabase(): SlablessDatabase =
    Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(), SlablessDatabase::class.java)
        .allowMainThreadQueries()
        .build()

/** A clock the test can move forward. */
class MutableClock(var instant: Instant = Instant.parse("2026-11-22T10:00:00Z")) : Clock() {
    override fun getZone(): ZoneId = ZoneOffset.UTC
    override fun withZone(zone: ZoneId?): Clock = this
    override fun instant(): Instant = instant
    fun advanceDays(days: Long) { instant = instant.plusSeconds(days * 86_400) }
}

fun card(
    id: String = "sv03.5-025",
    name: String = "Sample Card",
    setId: String = "sv03.5",
    number: String = "25",
    total: Int? = 165,
) = CardEntity(
    id = id,
    name = name,
    setId = setId,
    setName = "Sample Set",
    setCode = "SMP",
    number = number,
    setPrintedTotal = total,
    rarity = "Common",
    imageSmallUrl = "https://example.invalid/$id.png",
    imageLargeUrl = null,
)

package app.slabless.data.cards

import androidx.test.ext.junit.runners.AndroidJUnit4
import app.slabless.data.db.entity.SetCardEntity
import app.slabless.data.db.entity.SetEntity
import app.slabless.testing.FakeTcgdex
import app.slabless.testing.FakeTcgdex.Companion.brief
import app.slabless.testing.MutableClock
import app.slabless.testing.inMemoryDatabase
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ReprintPicturesTest {
    private val db = inMemoryDatabase()
    private val clock = MutableClock(java.time.Instant.parse("2026-12-20T10:00:00Z"))
    private val tcgdex = FakeTcgdex()
    private val api = tcgdex.api()
    private val pictures = ReprintPictures(api, db, clock)
    private val cache = CardCache(db, SetRepository(api, db.setDao(), clock), clock)

    @After fun tearDown() { db.close(); tcgdex.close() }

    /** A card with what [ClassicReprints.sameCard] compares; no picture when [image] is null. */
    private fun printed(id: String, setId: String, image: String?, illustrator: String = "A. Artist", attack: String = "Fire Spin") =
        FakeTcgdex.card(id, id.substringAfterLast('-'), "Flareon", setId, setId, 30, image = image).replace(
            "\"newField\":\"ignored\"", "\"illustrator\":\"$illustrator\",\"hp\":120,\"attacks\":[{\"name\":\"$attack\"}]",
        )

    private suspend fun classicSet() {
        db.setDao().upsert(SetEntity("anni-c", "Party Classic Collection", 30, 30, listedAt = 0))
        db.setCardDao().insertAll(listOf(SetCardEntity("anni-c-001", "anni-c", "001", "Flareon", null, 0)))
        tcgdex.routes["cards/anni-c-001"] = 200 to printed("anni-c-001", "anni-c", image = null)
    }

    @Test
    fun `a reprint with no picture borrows its original's and is called a reprint`() = runTest {
        classicSet()
        tcgdex.routes["cards?name=eq%3AFlareon&pagination%3AitemsPerPage=50&illustrator=eq%3AA.%20Artist"] = 200 to
            "[" + brief("other-2", "2", "Flareon", "https://img/other/2") + "," + brief("old-4", "4", "Flareon", "https://img/old/4") + "," +
            brief("anni-c-001", "001", "Flareon", null) + "]"
        tcgdex.routes["cards/other-2"] = 200 to printed("other-2", "other", "https://img/other/2", attack = "Quick Attack")
        tcgdex.routes["cards/old-4"] = 200 to printed("old-4", "old", "https://img/old/4")

        pictures.resolveSet("anni-c")

        assertThat(db.reprintPictureDao().get("anni-c-001")!!.originalId).isEqualTo("old-4")
        val row = db.setCardDao().getById("anni-c-001")!!
        assertThat(row.picture).isEqualTo("https://img/old/4/low.webp")
        assertThat(row.showsStandIn).isTrue()
        // stored later (its page opened, a scan): it keeps the original's picture
        cache.store(listOf(api.card("anni-c-001")))
        val card = db.cardDao().getById("anni-c-001")!!
        assertThat(card.largePicture).isEqualTo("https://img/old/4/high.webp")
        assertThat(card.displayName).isEqualTo("Flareon (reprint)")
        // the user's own picture wins, and then it's just the card's name
        db.cardDao().setOwnPicture("anni-c-001", "mine.jpg")
        assertThat(db.cardDao().getById("anni-c-001")!!.displayName).isEqualTo("Flareon")
    }

    @Test
    fun `each reprinted half borrows its own half's picture, also when an old answer had the other half's`() = runTest {
        val name = "Sparkmouse & Voltfang LEGEND"
        fun half(id: String, setId: String, image: String?, attacks: String = "[{\"name\":\"Double Zap\"}]") =
            FakeTcgdex.card(id, id.substringAfterLast('-'), name, setId, setId, 30, image = image)
                .replace("\"newField\":\"ignored\"", "\"illustrator\":\"A. Artist\",\"hp\":150,\"attacks\":$attacks")
        db.setDao().upsert(SetEntity("anni-c", "Party Classic Collection", 30, 30, listedAt = 0, cardsFetchedAt = clock.millis()))
        db.setDao().upsert(SetEntity("old4", "Old Four", 102, 103, listedAt = 0, cardsFetchedAt = clock.millis()))
        fun row(set: String, number: String, i: Int) = SetCardEntity("$set-$number", set, number, name, null, i)
        db.setCardDao().insertAll(listOf(row("anni-c", "019", 0), row("anni-c", "020", 1), row("old4", "99", 0), row("old4", "100", 1)))
        tcgdex.routes["cards/anni-c-019"] = 200 to half("anni-c-019", "anni-c", null, attacks = "[]") // listed without its attacks
        tcgdex.routes["cards/anni-c-020"] = 200 to half("anni-c-020", "anni-c", null)
        tcgdex.routes["cards/old4-99"] = 200 to half("old4-99", "old4", "https://img/99")
        tcgdex.routes["cards/old4-100"] = 200 to half("old4-100", "old4", "https://img/100")
        tcgdex.routes["cards?name=like%3ASparkmouse&pagination%3AitemsPerPage=50&illustrator=eq%3AA.%20Artist"] = 200 to
            "[" + brief("old4-99", "99", name, "https://img/99") + "," + brief("old4-100", "100", name, "https://img/100") + "]"
        db.reprintPictureDao().upsert(app.slabless.data.db.entity.ReprintPictureEntity("anni-c-020", "old4-99", "https://img/99", clock.millis()))
        val reprints = ClassicReprints(
            api, db, app.slabless.data.sets.SetProgressRepository(api, db, app.slabless.data.collection.CollectionRepository(db, clock), clock),
        )

        ReprintPictures(api, db, clock, reprints).resolveSet("anni-c")

        assertThat(db.reprintPictureDao().get("anni-c-019")!!.originalId).isEqualTo("old4-99")
        assertThat(db.reprintPictureDao().get("anni-c-020")!!.originalId).isEqualTo("old4-100")
    }

    @Test
    fun `offline, nothing is remembered so it tries again next time`() = runTest {
        classicSet()
        tcgdex.server.close()
        pictures.resolveSet("anni-c")
        assertThat(db.reprintPictureDao().get("anni-c-001")).isNull()
    }

    @Test
    fun `no original found is remembered, and the card keeps no picture`() = runTest {
        classicSet()
        tcgdex.routes["cards?name=eq%3AFlareon&pagination%3AitemsPerPage=50&illustrator=eq%3AA.%20Artist"] = 200 to "[]"
        tcgdex.routes["cards?name=eq%3AFlareon&pagination%3AitemsPerPage=50&hp=eq%3A120"] = 200 to "[]"
        pictures.resolveSet("anni-c")
        assertThat(db.reprintPictureDao().get("anni-c-001")!!.image).isNull()
        assertThat(db.setCardDao().getById("anni-c-001")!!.picture).isNull()
        tcgdex.routes.clear()
        pictures.resolveSet("anni-c") // not asked again
        assertThat(tcgdex.unmapped).isEmpty()
        clock.advanceDays(8) // but a week on it is
        pictures.resolveSet("anni-c")
        assertThat(tcgdex.unmapped).contains("cards/anni-c-001")
    }

    @Test
    fun `sets other than the Classic Collections are left alone`() = runTest {
        db.setDao().upsert(SetEntity("mep", "MEP Black Star Promos", null, 119, listedAt = 0))
        db.setCardDao().insertAll(listOf(SetCardEntity("mep-001", "mep", "001", "Leafling", null, 0)))
        pictures.resolveSet("mep")
        assertThat(tcgdex.unmapped).isEmpty()
    }
}

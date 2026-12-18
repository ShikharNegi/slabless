package app.slabless.data.cards

import androidx.test.ext.junit.runners.AndroidJUnit4
import app.slabless.testing.FakeTcgdex
import app.slabless.testing.MutableClock
import app.slabless.testing.card
import app.slabless.testing.inMemoryDatabase
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** A Japanese card TCGdex has no picture of shows its English printing's. Names, sets and artists are invented. */
@RunWith(AndroidJUnit4::class)
class JapanesePicturesTest {
    private val db = inMemoryDatabase()
    private val clock = MutableClock()
    private val tcgdex = FakeTcgdex()
    private val pictures = JapanesePictures(tcgdex.api(), db, clock)

    private val japanese = card("ja@Q1L-046", name = "ズモモ", setId = "ja@Q1L", number = "046", total = 63).copy(imageSmallUrl = null)

    private fun jaJson(image: String? = null) = """{"id":"Q1L-046","localId":"046","name":"ズモモ","hp":270,"illustrator":"Some Artist",
        "dexId":[303],${image?.let { "\"image\":\"$it\"," } ?: ""}"set":{"id":"Q1L","name":"テスト","cardCount":{"official":63}}}"""

    private fun enJson(id: String, localId: String) = """{"id":"$id","localId":"$localId","name":"Zumomo ex","hp":270,
        "illustrator":"Some Artist","image":"https://assets.example/en/x/$id","set":{"id":"tst","name":"Test","cardCount":{"official":132}}}"""

    @Before fun setUp() = runTest {
        db.cardDao().insertIfAbsent(japanese)
        tcgdex.routes["/v2/ja/cards/Q1L-046"] = 200 to jaJson()
        tcgdex.routes["cards?dexId=eq%3A303&illustrator=eq%3ASome%20Artist&hp=eq%3A270&pagination%3AitemsPerPage=20"] = 200 to
            """[{"id":"tst-162","localId":"162","name":"Zumomo ex","image":"https://assets.example/en/x/tst-162"},
                {"id":"tst-094","localId":"094","name":"Zumomo ex","image":"https://assets.example/en/x/tst-094"}]"""
        tcgdex.routes["cards/tst-162"] = 200 to enJson("tst-162", "162")
        tcgdex.routes["cards/tst-094"] = 200 to enJson("tst-094", "094")
    }

    @After fun tearDown() { db.close(); tcgdex.close() }

    @Test
    fun `the English printing with the same art stands in, the regular one for a regular card, and keeps its name`() = runTest {
        assertThat(pictures.resolveCard("ja@Q1L-046")).isTrue()
        val stored = db.cardDao().getById("ja@Q1L-046")!!
        assertThat(stored.standInPicture).isEqualTo("https://assets.example/en/x/tst-094")
        assertThat(stored.smallPicture).isEqualTo("https://assets.example/en/x/tst-094/low.webp")
        // not called a reprint: it's the same card, printed in Japanese
        assertThat(stored.displayName).isEqualTo("ズモモ")
    }

    @Test
    fun `the English printing replaces a picture cut from a scan, never one the user chose`() = runTest {
        db.cardDao().setOwnPicture("ja@Q1L-046", OwnCardPictures.SCAN_PREFIX + "x.jpg")
        pictures.resolveCard("ja@Q1L-046")
        assertThat(db.cardDao().getById("ja@Q1L-046")!!.ownPicture).isNull()

        db.cardDao().insertIfAbsent(japanese.copy(id = "ja@Q1L-047", number = "047", ownPicture = "mine.jpg"))
        tcgdex.routes["/v2/ja/cards/Q1L-047"] = 200 to jaJson().replace("Q1L-046", "Q1L-047")
        pictures.resolveCard("ja@Q1L-047")
        assertThat(db.cardDao().getById("ja@Q1L-047")!!.ownPicture).isEqualTo("mine.jpg")
    }

    @Test
    fun `with no English printing yet nothing stands in, and it's not asked again for a week`() = runTest {
        tcgdex.emptySearches = true
        tcgdex.routes.remove("cards?dexId=eq%3A303&illustrator=eq%3ASome%20Artist&hp=eq%3A270&pagination%3AitemsPerPage=20")
        assertThat(pictures.resolveCard("ja@Q1L-046")).isTrue()
        assertThat(db.cardDao().getById("ja@Q1L-046")!!.standInPicture).isNull()
        val asked = tcgdex.server.requestCount
        pictures.resolveCard("ja@Q1L-046")
        assertThat(tcgdex.server.requestCount).isEqualTo(asked)
    }

    @Test
    fun `English cards are left alone`() = runTest {
        assertThat(pictures.resolveCard("s1-7")).isTrue()
        assertThat(tcgdex.server.requestCount).isEqualTo(0)
    }
}

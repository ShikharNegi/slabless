package app.slabless.data.sets

import androidx.test.ext.junit.runners.AndroidJUnit4
import app.slabless.data.collection.CollectionRepository
import app.slabless.data.db.entity.SetCardEntity
import app.slabless.testing.FakeTcgdex
import app.slabless.testing.MutableClock
import app.slabless.testing.card
import app.slabless.testing.inMemoryDatabase
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SetProgressRepositoryTest {

    private val db = inMemoryDatabase()
    private val clock = MutableClock()
    private val tcgdex = FakeTcgdex()
    private val collection = CollectionRepository(db, clock)
    private val repo = SetProgressRepository(tcgdex.api(), db, collection, clock)

    @After fun tearDown() { db.close(); tcgdex.close() }

    private val setJson = """{"id":"s1","name":"Sample Set","cardCount":{"official":3,"total":4},
        "serie":{"id":"ser","name":"Series"},"abbreviation":{"official":"SMP"},"releaseDate":"2026-03-14",
        "cards":[${FakeTcgdex.brief("s1-1", "1", "One")},${FakeTcgdex.brief("s1-2", "2", "Two")},
        ${FakeTcgdex.brief("s1-3", "3", "Three")},${FakeTcgdex.brief("s1-4", "4", "Secret")}]}"""

    @Test
    fun `loads a set's card list once a week and shows it with the cards you own`() = runTest {
        tcgdex.routes["sets/s1"] = 200 to setJson
        collection.addToCollection(card(id = "s1-2", setId = "s1", number = "2", total = 3), quantity = 2)

        assertThat(repo.ensureCards("s1")).isEqualTo(SetProgressRepository.ListLoad.LOADED)
        assertThat(repo.ensureCards("s1")).isEqualTo(SetProgressRepository.ListLoad.FRESH)
        assertThat(tcgdex.server.requestCount).isEqualTo(1)

        val page = repo.observePage("s1").first()
        assertThat(page.tiles.map { it.label to it.owned }).containsExactly("001" to 0, "002" to 2, "003" to 0, "004*" to 0).inOrder()
        assertThat(page.serieName).isEqualTo("Series")
        assertThat(page.releaseDate).isEqualTo("2026-03-14")
        assertThat(page.owned).isEqualTo(1)
        assertThat(page.extraInList).isEqualTo(1)
        assertThat(db.setDao().getById("s1")!!.abbreviation).isEqualTo("SMP")

        clock.advanceDays(8)
        tcgdex.routes["sets/s1"] = 200 to setJson.replace(",${FakeTcgdex.brief("s1-4", "4", "Secret")}", "")
        assertThat(repo.ensureCards("s1")).isEqualTo(SetProgressRepository.ListLoad.LOADED)
        assertThat(db.setCardDao().forSet("s1").map { it.cardId }).containsExactly("s1-1", "s1-2", "s1-3").inOrder()
    }

    @Test
    fun `offline the page still shows numbered slots`() = runTest {
        collection.addToCollection(card(id = "s1-3", setId = "s1", number = "3", total = 3))
        tcgdex.server.close()
        assertThat(repo.ensureCards("s1")).isEqualTo(SetProgressRepository.ListLoad.OFFLINE)
        val page = repo.observePage("s1").first()
        assertThat(page.tiles.map { it.owned }).containsExactly(0, 0, 1).inOrder()
        assertThat(page.listKnown).isFalse()
    }

    @Test
    fun `a missing set is a failure, not a crash`() = runTest {
        assertThat(repo.ensureCards("nope")).isEqualTo(SetProgressRepository.ListLoad.FAILED)
    }

    @Test
    fun `replacing a set's list leaves other sets alone`() = runTest {
        val dao = db.setCardDao()
        dao.replaceForSet("a", listOf(SetCardEntity("a-1", "a", "1", "A", null, 0)))
        dao.replaceForSet("b", listOf(SetCardEntity("b-1", "b", "1", "B", null, 0)))
        dao.replaceForSet("a", listOf(SetCardEntity("a-2", "a", "2", "A2", null, 0)))
        assertThat(dao.forSet("a").map { it.cardId }).containsExactly("a-2")
        assertThat(dao.forSet("b").map { it.cardId }).containsExactly("b-1")
    }
}

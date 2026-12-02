package app.slabless.data.cards

import androidx.test.ext.junit.runners.AndroidJUnit4
import app.slabless.data.collection.CollectionRepository
import app.slabless.data.prices.PriceRefreshRepository
import app.slabless.data.sets.SetProgressRepository
import app.slabless.testing.FakeTcgdex
import app.slabless.testing.FakeTcgdex.Companion.PRICING
import app.slabless.testing.FakeTcgdex.Companion.brief
import app.slabless.testing.FakeTcgdex.Companion.card
import app.slabless.testing.MutableClock
import app.slabless.testing.inMemoryDatabase
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CardSearchRepositoryTest {

    private val db = inMemoryDatabase()
    private val clock = MutableClock()
    private val tcgdex = FakeTcgdex()
    private val api = tcgdex.api()
    private val sets = SetRepository(api, db.setDao(), clock)
    private val cache = CardCache(db, sets, clock)
    private val lookup = CardLookupRepository(api, sets, db, cache)
    private val setCards = SetProgressRepository(api, db, CollectionRepository(db, clock), clock)
    private val search = CardSearchRepository(api, lookup, sets, db, setCards)
    private val refresh = PriceRefreshRepository(api, cache, db, clock, pacingMillis = 0)

    @Before
    fun routes() {
        tcgdex.routes["sets"] = 200 to """[
            {"id":"s1","name":"Set One","cardCount":{"total":120,"official":100}},
            {"id":"swshp","name":"Promos","cardCount":{"total":300,"official":307}}]"""
        tcgdex.routes["sets/s1/7"] = 200 to card("s1-7", "7", "Leafling", "s1", "Set One", 100, pricing = PRICING)
        tcgdex.routes["cards?name=like%3Aleaf&pagination%3AitemsPerPage=60"] = 200 to "[" +
            brief("s1-8", "8", "Leafling Plus") + "," + brief("s1-7", "7", "Leafling") + "," +
            brief("A1-1", "1", "Leafling", image = "https://x/en/tcgp/A1/1") + "," + brief("swshp-SWSH5", "SWSH5", "Leafy Promo") + "]"
    }

    @After fun tearDown() { db.close(); tcgdex.close() }

    @Test
    fun `name search is one request, named via the stored set list, without mobile-game cards`() = runTest {
        val before = tcgdex.server.requestCount
        val hits = (search.remote("leaf") as SearchOutcome.Results).hits
        assertThat(hits.map { it.cardId }).containsExactly("s1-8", "s1-7", "swshp-SWSH5")
        val leafling = hits.first { it.cardId == "s1-7" }
        assertThat(leafling.setName).isEqualTo("Set One")
        assertThat(leafling.number).isEqualTo("7/100")
        assertThat(leafling.imageUrl).endsWith("/low.webp")
        assertThat(hits.first { it.cardId == "swshp-SWSH5" }.number).isEqualTo("SWSH5") // promo: no total
        assertThat(tcgdex.server.requestCount - before).isEqualTo(2) // set list (first time) + search
    }

    @Test
    fun `name with a plain number asks for that number and keeps exact matches`() = runTest {
        // "like:7" also matches 17 and 70; only the card numbered 7 is kept.
        tcgdex.routes["cards?name=like%3Aleaf&pagination%3AitemsPerPage=60&localId=like%3A7"] = 200 to "[" +
            brief("s1-7", "7", "Leafling") + "," + brief("s1-17", "17", "Leafling Max") + "," + brief("s1-70", "70", "Leafy") + "]"
        val hits = (search.remote("leaf 7") as SearchOutcome.Results).hits
        assertThat(hits.map { it.cardId }).containsExactly("s1-7")
        assertThat((search.remote("7 leaf") as SearchOutcome.Results).hits.map { it.cardId }).containsExactly("s1-7")
    }

    @Test
    fun `a mistyped number falls back to the name search`() = runTest {
        tcgdex.routes["cards?name=like%3Aleaf&pagination%3AitemsPerPage=60&localId=like%3A99"] = 200 to "[]"
        val hits = (search.remote("leaf 99") as SearchOutcome.Results).hits
        assertThat(hits.map { it.cardId }).containsExactly("s1-8", "s1-7", "swshp-SWSH5")
    }

    @Test
    fun `name with a full number uses the lookup`() = runTest {
        val hits = (search.remote("leafling 7/100") as SearchOutcome.Results).hits
        assertThat(hits.single().cardId).isEqualTo("s1-7")
    }

    @Test
    fun `typing a name and a number filters stored cards by both`() = runTest {
        search.remote("7/100") // stores s1-7 (Leafling, 7)
        search.remote("leaf") // name results are not stored, so store another card directly
        db.cardDao().insertIfAbsent(app.slabless.testing.card("s1-8").copy(name = "Leafling Plus", number = "8", setPrintedTotal = 100))
        assertThat(search.local("leaf").first().map { it.cardId }).containsExactly("s1-7", "s1-8")
        assertThat(search.local("leaf 7").first().map { it.cardId }).containsExactly("s1-7")
        assertThat(search.local("8 leafling").first().map { it.cardId }).containsExactly("s1-8")
        assertThat(search.local("leaf 9").first()).isEmpty()
    }

    @Test
    fun `number search uses the lookup and returns prices`() = runTest {
        val hits = (search.remote("7/100") as SearchOutcome.Results).hits
        assertThat(hits.single().cardId).isEqualTo("s1-7")
        assertThat(hits.single().priceCents).isEqualTo(285)
    }

    @Test
    fun `offline remote search is reported, local search still finds stored cards`() = runTest {
        search.remote("7/100") // stores the card
        CollectionRepository(db, clock).addToCollection(db.cardDao().getById("s1-7")!!, quantity = 2)
        tcgdex.server.close()
        assertThat(search.remote("leaf")).isEqualTo(SearchOutcome.Offline)

        assertThat(search.local("leaf").first().single().ownedQuantity).isEqualTo(2)
        assertThat(search.local("7/100").first().map { it.cardId }).containsExactly("s1-7")
        assertThat(search.local("007").first().map { it.cardId }).containsExactly("s1-7")
        assertThat(search.local("7/99").first()).isEmpty()
    }

    @Test
    fun `name with set words searches that set's card list, cards really named that way first`() = runTest {
        tcgdex.routes["sets"] = 200 to """[
            {"id":"s1","name":"Set One","cardCount":{"total":120,"official":100}},
            {"id":"s9","name":"Ember Crown","cardCount":{"total":12,"official":10}}]"""
        tcgdex.routes["sets/s9"] = 200 to """{"id":"s9","name":"Ember Crown","cardCount":{"official":10,"total":12},
            "abbreviation":{"official":"EMC"},"releaseDate":"2026-03-14",
            "cards":[${brief("s9-1", "1", "Leafling")},${brief("s9-4", "4", "Mossling")},${brief("s9-11", "11", "Leafling ex")}]}"""
        tcgdex.routes["cards?name=like%3Aleafling%20ember&pagination%3AitemsPerPage=60"] = 200 to "[]"
        val hits = (search.remote("leafling ember") as SearchOutcome.Results).hits
        assertThat(hits.map { it.cardId }).containsExactly("s9-1", "s9-11").inOrder()
        assertThat(hits.first().setCode).isEqualTo("EMC")
        assertThat(hits.first().number).isEqualTo("1/10")
        assertThat(hits[1].number).isEqualTo("11/10")

        // with a plain number; the list is kept, so no second set request
        tcgdex.routes["cards?name=like%3Aleafling%20ember&pagination%3AitemsPerPage=60&localId=like%3A11"] = 200 to "[]"
        tcgdex.routes.remove("sets/s9")
        assertThat((search.remote("leafling ember 11") as SearchOutcome.Results).hits.map { it.cardId }).containsExactly("s9-11")

        // a card really named with the set word comes first
        tcgdex.routes["cards?name=like%3Amossling%20ember&pagination%3AitemsPerPage=60"] = 200 to "[" + brief("s1-9", "9", "Mossling Ember") + "]"
        assertThat((search.remote("mossling ember") as SearchOutcome.Results).hits.map { it.cardId }).containsExactly("s1-9", "s9-4").inOrder()
    }

    @Test
    fun `ensureFresh fetches an uncached card once and then serves it from the phone`() = runTest {
        tcgdex.routes["cards/s1-7"] = 200 to card("s1-7", "7", "Leafling", "s1", "Set One", 100, pricing = PRICING)
        assertThat(refresh.ensureFresh("s1-7")).isEqualTo(PriceRefreshRepository.CardFetch.UPDATED)
        assertThat(refresh.ensureFresh("s1-7")).isEqualTo(PriceRefreshRepository.CardFetch.FRESH)
        clock.advanceDays(1)
        tcgdex.server.close()
        assertThat(refresh.ensureFresh("s1-7")).isEqualTo(PriceRefreshRepository.CardFetch.OFFLINE)
        assertThat(db.cardDao().getById("s1-7")).isNotNull()
    }

    @Test
    fun `ensureFresh reports a card TCGdex doesn't know`() = runTest {
        assertThat(refresh.ensureFresh("zz-1")).isEqualTo(PriceRefreshRepository.CardFetch.NOT_FOUND)
    }
}

package app.slabless.data.cards

import androidx.test.ext.junit.runners.AndroidJUnit4
import app.slabless.data.batch.BatchScanOutcome
import app.slabless.data.batch.ScanBatchRepository
import app.slabless.data.collection.CollectionRepository
import app.slabless.data.db.entity.CardCondition
import app.slabless.data.db.entity.CardLanguage
import app.slabless.data.pending.PendingScanRepository
import app.slabless.data.sets.SetProgressRepository
import app.slabless.scan.CollectorNumber
import app.slabless.scan.ScanEvidence
import app.slabless.scan.ScanReading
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

/** Cards printed in other languages, from the text read to the collection. Names are invented. */
@RunWith(AndroidJUnit4::class)
class LanguageLookupTest {

    private val db = inMemoryDatabase()
    private val clock = MutableClock()
    private val tcgdex = FakeTcgdex()
    private val api = tcgdex.api()
    private val sets = SetRepository(api, db.setDao(), clock)
    private val names = CardNames(db, tcgdex.languages())
    private val lookup = CardLookupRepository(api, sets, db, CardCache(db, sets, clock), null, tcgdex.languages(), names)
    private val collection = CollectionRepository(db, clock)
    private val pending = PendingScanRepository(db.pendingScanDao(), lookup, {}, clock)
    private val batch = ScanBatchRepository(db, lookup, collection, pending, clock, names = names)

    private val number = CollectorNumber("125", "197")
    private val germanText = ScanEvidence(listOf("Glutgeweih", "Wirf eine Münze. Bei Kopf fügt diese Attacke", "20 Schadenspunkte mehr zu.", "125/197"))
    private val englishText = ScanEvidence(listOf("Cinderhorn", "Flip a coin. If heads, then search", "125/197"))

    private fun attacks(json: String, vararg names: String) =
        json.dropLast(1) + ",\"attacks\":[" + names.joinToString(",") { "{\"name\":\"$it\"}" } + "]}"

    @Before
    fun routes() {
        tcgdex.emptySearches = true
        tcgdex.routes["sets"] = 200 to """[{"id":"emc","name":"Ember Crown","cardCount":{"total":230,"official":197}}]"""
        val english = attacks(card("emc-125", "125", "Cinderhorn", "emc", "Ember Crown", 197, pricing = PRICING), "Coal Rush")
        val german = attacks(card("emc-125", "125", "Glutgeweih", "emc", "Glutkrone", 197, pricing = PRICING), "Kohlensturm")
        tcgdex.routes["sets/emc/125"] = 200 to english
        tcgdex.routes["cards/emc-125"] = 200 to english
        tcgdex.routes["/v2/de/sets/emc/125"] = 200 to german
        tcgdex.routes["/v2/de/cards/emc-125"] = 200 to german
    }

    @After fun tearDown() { db.close(); tcgdex.close() }

    private fun requests(): List<String> = List(tcgdex.server.requestCount) { tcgdex.server.takeRequest().target }

    @Test
    fun `a German card is found and stored under its English name, with the printed one kept`() = runTest {
        val found = lookup.lookup(ScanReading(number, "Glutgeweih"), germanText) as LookupResult.Found
        assertThat(found.language).isEqualTo(CardLanguage.GERMAN)
        assertThat(found.matches.single().card.name).isEqualTo("Cinderhorn")
        assertThat(found.matches.single().card.setName).isEqualTo("Ember Crown")
        assertThat(db.cardNameDao().get("emc-125", CardLanguage.GERMAN)?.name).isEqualTo("Glutgeweih")
    }

    @Test
    fun `an English card asks nothing of the other languages`() = runTest {
        val found = lookup.lookup(ScanReading(number, "Cinderhorn"), englishText) as LookupResult.Found
        assertThat(found.language).isEqualTo(CardLanguage.ENGLISH)
        // nor does one with hardly any text, when its name is the English one
        lookup.lookup(ScanReading(number, "Cinderhorn"), ScanEvidence(listOf("Cinderhorn", "125/197")))
        assertThat(requests().filterNot { it.startsWith("/v2/en/") }).isEmpty()
    }

    @Test
    fun `too little text to tell - the name and attack printed decide`() = runTest {
        val found = lookup.lookup(ScanReading(number, "Glutgeweih"), ScanEvidence(listOf("Glutgeweih", "Kohlensturm", "125/197"))) as LookupResult.Found
        assertThat(found.language).isEqualTo(CardLanguage.GERMAN)
        assertThat(found.matches.single().card.name).isEqualTo("Cinderhorn")
        // a name that fits no language: English, as before
        val garbled = lookup.lookup(ScanReading(number, "Xyqqwv"), ScanEvidence(listOf("Xyqqwv", "Coal Rush", "125/197"))) as LookupResult.Found
        assertThat(garbled.language).isEqualTo(CardLanguage.ENGLISH)
    }

    @Test
    fun `a card already found stays found when asking the other languages fails`() = runTest {
        tcgdex.routes["/v2/fr/cards/emc-125"] = 503 to "{}"
        val found = lookup.lookup(ScanReading(number, "Xyqqwv"), ScanEvidence(listOf("Xyqqwv", "125/197"))) as LookupResult.Found
        assertThat(found.matches.single().card.id).isEqualTo("emc-125")
        assertThat(found.language).isEqualTo(CardLanguage.ENGLISH)
    }

    @Test
    fun `a card not listed in its language is still found by its number`() = runTest {
        tcgdex.routes.keys.removeAll { it.startsWith("/v2/de/") }
        val found = lookup.lookup(ScanReading(number, "Glutgeweih"), germanText) as LookupResult.Found
        assertThat(found.matches.single().card.id).isEqualTo("emc-125")
        assertThat(found.language).isEqualTo(CardLanguage.GERMAN)
    }

    @Test
    fun `scanned in two languages it is two rows, then two copies`() = runTest {
        val german = batch.scan(ScanReading(number, "Glutgeweih"), germanText) as BatchScanOutcome.Added
        assertThat(german.entry.title).isEqualTo("Cinderhorn")
        assertThat(german.entry.printedName).isEqualTo("Glutgeweih")
        assertThat(batch.scan(ScanReading(number, "Cinderhorn"), englishText)).isInstanceOf(BatchScanOutcome.Added::class.java)
        assertThat(batch.scan(ScanReading(number, "Glutgeweih"), germanText)).isInstanceOf(BatchScanOutcome.AddedAgain::class.java)
        batch.addAll()
        val owned = collection.observeCollection().first()
        assertThat(owned.map { Triple(it.name, it.language, it.quantity) })
            .containsExactly(Triple("Cinderhorn", CardLanguage.GERMAN, 2), Triple("Cinderhorn", CardLanguage.ENGLISH, 1))
        assertThat(owned.first { it.language == CardLanguage.GERMAN }.printedName).isEqualTo("Glutgeweih")
        // another one merges only with its own language, also when moved between binders
        val match = (lookup.lookup(ScanReading(number, "Cinderhorn"), englishText) as LookupResult.Found).matches.single()
        collection.addMatch(match, 1, CardCondition.NEAR_MINT, null, language = CardLanguage.GERMAN)
        assertThat(collection.observeCollection().first().first { it.language == CardLanguage.GERMAN }.quantity).isEqualTo(3)
    }

    @Test
    fun `the language can be corrected in review`() = runTest {
        val row = (batch.scan(ScanReading(number, "Cinderhorn"), englishText) as BatchScanOutcome.Added).entry
        batch.setLanguage(row.id, CardLanguage.GERMAN)
        val corrected = batch.entries().single()
        assertThat(corrected.item.language).isEqualTo(CardLanguage.GERMAN)
        assertThat(corrected.printedName).isEqualTo("Glutgeweih")
    }

    @Test
    fun `scanned offline the language is kept until it can be looked up`() = runTest {
        tcgdex.failAll = 503
        assertThat(batch.scan(ScanReading(number, "Glutgeweih"), germanText)).isInstanceOf(BatchScanOutcome.Waiting::class.java)
        batch.addAll()
        tcgdex.failAll = null
        pending.resolveAll()
        val scan = pending.observe().first().single()
        assertThat(scan.language).isEqualTo(CardLanguage.GERMAN)
        assertThat(scan.candidates).containsExactly("emc-125")
        assertThat(db.cardNameDao().get("emc-125", CardLanguage.GERMAN)?.name).isEqualTo("Glutgeweih")
    }

    @Test
    fun `names missed while offline are filled in later, and one not listed isn't asked again`() = runTest {
        val match = (lookup.lookup(ScanReading(number, "Cinderhorn"), englishText) as LookupResult.Found).matches.single()
        collection.addMatch(match, 1, CardCondition.NEAR_MINT, null, language = CardLanguage.GERMAN)
        collection.addMatch(match, 1, CardCondition.NEAR_MINT, null, language = CardLanguage.ITALIAN)
        names.fillMissing()
        assertThat(db.cardNameDao().missing(10)).isEmpty()
        assertThat(db.cardNameDao().observeAll().first().map { it.name }).containsExactly("Glutgeweih")
    }

    @Test
    fun `search finds the printed name, on the phone and online`() = runTest {
        val search = CardSearchRepository(api, lookup, sets, db, SetProgressRepository(api, db, collection, clock), tcgdex.languages())
        tcgdex.routes["cards?name=like%3Aglutge&pagination%3AitemsPerPage=60"] = 200 to "[]"
        tcgdex.routes["/v2/de/cards?name=like%3Aglutge&pagination%3AitemsPerPage=60"] = 200 to "[" + brief("emc-125", "125", "Glutgeweih") + "]"
        val online = (search.remote("glutge") as SearchOutcome.Results).hits.single()
        assertThat(online.cardId).isEqualTo("emc-125")
        assertThat(online.setName).isEqualTo("Ember Crown")
        assertThat(search.local("glutge").first()).isEmpty()

        lookup.lookup(ScanReading(number, "Glutgeweih"), germanText)
        val stored = search.local("glutge").first().single()
        assertThat(stored.name to stored.printedName).isEqualTo("Cinderhorn" to "Glutgeweih")
        assertThat(search.local("cinder").first().single().printedName).isNull()
    }
}

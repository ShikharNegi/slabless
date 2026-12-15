package app.slabless.data.cards

import androidx.test.ext.junit.runners.AndroidJUnit4
import app.slabless.data.db.entity.PriceSource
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
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CardLookupRepositoryTest {

    private val db = inMemoryDatabase()
    private val clock = MutableClock()
    private val tcgdex = FakeTcgdex()
    private val api = tcgdex.api()
    private val sets = SetRepository(api, db.setDao(), clock)
    private val repo = CardLookupRepository(api, sets, db, CardCache(db, sets, clock))

    @Before
    fun routes() {
        tcgdex.routes["sets"] = 200 to """[
            {"id":"sv03","name":"Ember Crown","cardCount":{"total":230,"official":197}},
            {"id":"sv03.5","name":"Retro Set","cardCount":{"total":207,"official":165}},
            {"id":"ecard1","name":"Old Set","cardCount":{"total":165,"official":165}},
            {"id":"A1","name":"Pocket Set","cardCount":{"total":286,"official":197}},
            {"id":"me04","name":"Storm Set","cardCount":{"total":122,"official":86}},
            {"id":"me05","name":"Night Set","cardCount":{"total":120,"official":84}}
        ]"""
        tcgdex.routes["sets/sv03"] = 200 to """{"id":"sv03","name":"Ember Crown","cardCount":{"official":197},
            "serie":{"id":"sv","name":"Series"},"abbreviation":{"official":"OBF"},"releaseDate":"2023-08-11"}"""
        tcgdex.routes["sets/sv03/125"] = 200 to card("sv03-125", "125", "Flarebeast ex", "sv03", "Ember Crown", 197, "Double rare", PRICING)
        tcgdex.routes["sets/sv03.5/25"] = 200 to card("sv03.5-025", "025", "Sparkmouse", "sv03.5", "Retro Set", 165)
        tcgdex.routes["sets/sv03.5"] = 200 to """{"id":"sv03.5","name":"Retro Set","abbreviation":{"official":"MEW"}}"""
    }

    @After
    fun tearDown() { db.close(); tcgdex.close() }

    @Test
    fun `number with set total finds the card in the matching set and caches it`() = runTest {
        val result = repo.lookup(ScanReading(CollectorNumber("125", "197"), "Flarebeast ex"))
        val match = (result as LookupResult.Found).matches.single()
        assertThat(match.card.id).isEqualTo("sv03-125")
        assertThat(match.card.setCode).isEqualTo("OBF")
        assertThat(match.card.setPrintedTotal).isEqualTo(197)
        assertThat(match.card.imageSmallUrl).endsWith("/sv03/125/low.webp")
        assertThat(match.cardmarketEurCents).isEqualTo(285)
        assertThat(match.tcgplayerUsdCents).isEqualTo(340)
        // Cached, so it can be shown again offline.
        val cached = db.cardDao().getById("sv03-125")!!
        assertThat(cached.latestPriceSource).isEqualTo(PriceSource.CARDMARKET)
        assertThat(cached.latestPriceCents).isEqualTo(285)
        // The Pocket set with the same total was never queried.
        assertThat(tcgdex.server.requestCount).isAtLeast(3)
    }

    @Test
    fun `variants are cached with their own prices and the plain one sets the headline price`() = runTest {
        tcgdex.routes["sets/sv03/125"] = 200 to card(
            "sv03-125", "125", "Flarebeast ex", "sv03", "Ember Crown", 197,
            pricing = PRICING,
        ).replace(
            "\"newField\":\"ignored\"",
            "\"variants_detailed\":[" +
                "{\"type\":\"reverse\",\"variantId\":\"r\",\"pricing\":{\"cardmarket\":{\"unit\":\"EUR\",\"trend\":0.5,\"trend-holo\":1.25}}}," +
                "{\"type\":\"normal\",\"variantId\":\"n\",\"pricing\":{\"cardmarket\":{\"unit\":\"EUR\",\"trend\":0.5,\"trend-holo\":1.25}}}]",
        )
        val match = (repo.lookup(ScanReading(CollectorNumber("125", "197"), null)) as LookupResult.Found).matches.single()
        assertThat(match.variants.map { it.variantId to it.cardmarketEurCents }).containsExactly("n" to 50L, "r" to 125L).inOrder()
        assertThat(match.defaultVariant!!.variantId).isEqualTo("n")
        assertThat(match.cardmarketEurCents).isEqualTo(50) // not the card-level 2.85, not the reverse
        assertThat(db.cardVariantDao().forCard("sv03-125")).hasSize(2)
        // Offline rebuild keeps the variants.
        assertThat(repo.cachedMatches(listOf("sv03-125")).single().variants.map { it.label })
            .containsExactly("Normal", "Reverse holo").inOrder()
    }

    @Test
    fun `leading zeros are dropped and sets without the card are skipped`() = runTest {
        val result = repo.lookup(ScanReading(CollectorNumber("025", "165"), null))
        val ids = (result as LookupResult.Found).matches.map { it.card.id }
        assertThat(ids).containsExactly("sv03.5-025")
        assertThat(db.cardDao().getById("sv03.5-025")!!.latestPriceCents).isNull()
    }

    @Test
    fun `subset numbers use an exact number search, keeping the cards whose name agrees`() = runTest {
        tcgdex.routes["cards?localId=eq%3ATG12&pagination%3AitemsPerPage=30"] = 200 to "[" +
            brief("swsh9tg-TG12", "TG12", "Mossling") + "," + brief("swsh11tg-TG12", "TG12", "Glimmerwing V") + "]"
        tcgdex.routes["cards/swsh9tg-TG12"] = 200 to card("swsh9tg-TG12", "TG12", "Mossling", "swsh9tg", "Gallery A", 30)
        tcgdex.routes["cards/swsh11tg-TG12"] = 200 to card("swsh11tg-TG12", "TG12", "Glimmerwing V", "swsh11tg", "Gallery B", 30)

        val result = repo.lookup(ScanReading(CollectorNumber("TG12", "TG30"), "Glimmerwing V"))
        assertThat((result as LookupResult.Found).matches.map { it.card.id })
            .containsExactly("swsh11tg-TG12")
    }

    @Test
    fun `without a name, newer sets come first`() = runTest {
        tcgdex.routes["sets/ecard1/25"] = 200 to card("ecard1-25", "25", "Oldie", "ecard1", "Old Set", 165)
        tcgdex.routes["sets/ecard1"] = 200 to """{"id":"ecard1","name":"Old Set","releaseDate":"2002-09-15"}"""
        tcgdex.routes["sets/sv03.5"] = 200 to """{"id":"sv03.5","name":"Retro Set","releaseDate":"2023-09-22"}"""
        val result = repo.lookup(ScanReading(CollectorNumber("025", "165"), null))
        assertThat((result as LookupResult.Found).matches.map { it.card.id }).containsExactly("sv03.5-025", "ecard1-25").inOrder()
        // ...but a matching name wins over recency.
        val named = repo.lookup(ScanReading(CollectorNumber("025", "165"), "Oldie"))
        assertThat((named as LookupResult.Found).matches.first().card.id).isEqualTo("ecard1-25")
    }

    @Test
    fun `newer promos are looked up in their promo set by bare number`() = runTest {
        tcgdex.routes["sets/svp/049"] = 200 to card("svp-049", "049", "Promo Thing", "svp", "Promos", 225)
        val result = repo.lookup(ScanReading(CollectorNumber("SVP049", null), null))
        val match = (result as LookupResult.Found).matches.single()
        assertThat(match.card.id).isEqualTo("svp-049")
        assertThat(match.card.setPrintedTotal).isNull() // promos print no "/total"
    }

    @Test
    fun `falls back to name search and drops Pocket game cards`() = runTest {
        tcgdex.routes["cards?name=like%3AProfessor%27s%20Research&pagination%3AitemsPerPage=100"] = 200 to "[" +
            brief("P-A-007", "007", "Professor's Research", image = "https://assets.example/en/tcgp/P-A/007") + "," +
            brief("sv01-189", "189", "Professor's Research") + "]"
        tcgdex.routes["cards/sv01-189"] = 200 to card("sv01-189", "189", "Professor's Research", "sv01", "Base", 198)

        val result = repo.lookup(ScanReading(null, "Professor's Research"))
        assertThat((result as LookupResult.Found).matches.map { it.card.id }).containsExactly("sv01-189")
    }

    @Test
    fun `a name with the card-type mark glued on is looked up split, and joined if that finds nothing`() = runTest {
        tcgdex.routes["cards?name=like%3AMega%20Sparkmouse%20ex&pagination%3AitemsPerPage=100"] = 200 to "[" + brief("me01-100", "100", "Mega Sparkmouse ex") + "]"
        tcgdex.routes["cards/me01-100"] = 200 to card("me01-100", "100", "Mega Sparkmouse ex", "me01", "Mega", 86)
        val result = repo.lookup(ScanReading(null, "Mega Sparkmouseex"))
        assertThat((result as LookupResult.Found).matches.map { it.card.id }).containsExactly("me01-100")

        // a name that really ends in "ex": the split spelling finds nothing, the joined one does
        tcgdex.routes["cards?name=like%3AVort%20ex&pagination%3AitemsPerPage=100"] = 200 to "[]"
        tcgdex.routes["cards?name=like%3AVortex&pagination%3AitemsPerPage=100"] = 200 to "[" + brief("sv02-010", "010", "Vortex") + "]"
        tcgdex.routes["cards/sv02-010"] = 200 to card("sv02-010", "010", "Vortex", "sv02", "Base", 198)
        val joined = repo.lookup(ScanReading(null, "Vortex"))
        assertThat((joined as LookupResult.Found).matches.map { it.card.id }).containsExactly("sv02-010")
    }

    @Test
    fun `a misread total that finds another card is overruled by a card with the read name and number`() = runTest {
        // "125/197" read for a card really numbered 125 in another set: set 197's card 125 has a different name
        tcgdex.routes["cards?name=like%3AMega%20Sparkmouse%20ex&pagination%3AitemsPerPage=30&localId=like%3A125"] = 200 to "[" +
            brief("me01-125", "125", "Mega Sparkmouse ex") + "," + brief("me01-12", "12", "Mega Sparkmouse ex") + "]"
        tcgdex.routes["cards/me01-125"] = 200 to card("me01-125", "125", "Mega Sparkmouse ex", "me01", "Mega", 86)
        val result = repo.lookup(ScanReading(CollectorNumber("125", "197"), "Mega Sparkmouseex"))
        assertThat((result as LookupResult.Found).matches.map { it.card.id }).containsExactly("me01-125")

        // no card with that name and number: keep what the number found (the name may be the misread part)
        tcgdex.routes["cards?name=like%3ABasic%20Energy&pagination%3AitemsPerPage=30&localId=like%3A125"] = 200 to "[]"
        val kept = repo.lookup(ScanReading(CollectorNumber("125", "197"), "Basic Energy"))
        assertThat((kept as LookupResult.Found).matches.map { it.card.id }).containsExactly("sv03-125")

        // a name that agrees with the number's card needs no extra search
        val before = tcgdex.server.requestCount
        repo.lookup(ScanReading(CollectorNumber("125", "197"), "Flarebeast"))
        assertThat(tcgdex.server.requestCount - before).isAtMost(1)
    }

    @Test
    fun `a total that matches no set still finds the card by the name and number read`() = runTest {
        // "089/084" read as "089/080": no set prints 80 cards
        tcgdex.routes["cards?name=like%3AVoltfang&pagination%3AitemsPerPage=30&localId=like%3A89"] = 200 to "[" +
            brief("me05-089", "089", "Voltfang") + "," + brief("me05-189", "189", "Voltfang") + "]"
        tcgdex.routes["cards/me05-089"] = 200 to card("me05-089", "089", "Voltfang", "me05", "Night Set", 84)
        val result = repo.lookup(ScanReading(CollectorNumber("089", "080"), "Voltfang"))
        assertThat((result as LookupResult.Found).matches.map { it.card.id }).containsExactly("me05-089")
    }

    @Test
    fun `a total one digit off finds the card in that set when the name roughly agrees`() = runTest {
        // the name has the HP glued on, so the name + number search finds nothing
        tcgdex.routes["cards?name=like%3AVoltfangg%20120&pagination%3AitemsPerPage=30&localId=like%3A89"] = 200 to "[]"
        tcgdex.routes["cards?name=like%3AVoltfangg&pagination%3AitemsPerPage=30&localId=like%3A89"] = 200 to "[]"
        tcgdex.routes["cards?name=like%3AVoltfa&pagination%3AitemsPerPage=30&localId=like%3A89"] = 200 to "[]"
        tcgdex.routes["sets/me05/89"] = 200 to card("me05-089", "089", "Voltfang", "me05", "Night Set", 84)
        // a set printing 86 has another card 89: its name disagrees, so it's left out
        tcgdex.routes["sets/me04/89"] = 200 to card("me04-089", "089", "Pebblet", "me04", "Storm Set", 86)
        val result = repo.lookup(ScanReading(CollectorNumber("089", "080"), "Voltfangg 120"))
        assertThat((result as LookupResult.Found).matches.map { it.card.id }).containsExactly("me05-089")
    }

    @Test
    fun `a misread total with nothing near falls back to the name alone, newest sets first`() = runTest {
        tcgdex.routes["cards?name=like%3AVoltfang&pagination%3AitemsPerPage=30&localId=like%3A89"] = 200 to "[]"
        tcgdex.routes["cards?name=like%3AVoltfa&pagination%3AitemsPerPage=30&localId=like%3A89"] = 200 to "[]"
        // TCGdex lists a common name's printings oldest first; the newest must not be cut off
        val old = (1..9).map { brief("ecard1-$it", "$it", "Voltfang") }
        tcgdex.routes["cards?name=like%3AVoltfang&pagination%3AitemsPerPage=100"] = 200 to
            (old + brief("me05-012", "012", "Voltfang")).joinToString(",", "[", "]")
        (1..9).forEach { tcgdex.routes["cards/ecard1-$it"] = 200 to card("ecard1-$it", "$it", "Voltfang", "ecard1", "Old Set", 165) }
        tcgdex.routes["cards/me05-012"] = 200 to card("me05-012", "012", "Voltfang", "me05", "Night Set", 84)
        val result = repo.lookup(ScanReading(CollectorNumber("089", "080"), "Voltfang"))
        val ids = (result as LookupResult.Found).matches.map { it.card.id }
        assertThat(ids.first()).isEqualTo("me05-012")
        assertThat(ids).hasSize(8)
    }

    @Test
    fun `totals one digit off`() {
        assertThat(CardLookupRepository.oneDigitOff("080")).containsAtLeast(84, 86, 81, 89, 10, 90, 180)
        assertThat(CardLookupRepository.oneDigitOff("080")).containsNoneOf(80, 0, 74)
    }

    @Test
    fun `no match anywhere is NotFound`() = runTest {
        assertThat(repo.lookup(ScanReading(CollectorNumber("999", "197"), null))).isEqualTo(LookupResult.NotFound)
        assertThat(repo.lookup(ScanReading(null, null))).isEqualTo(LookupResult.NotFound)
    }

    @Test
    fun `server errors are retryable failures, client errors are not`() = runTest {
        tcgdex.failAll = 503
        assertThat(repo.lookup(ScanReading(CollectorNumber("125", "197"), null)))
            .isEqualTo(LookupResult.Failed(503, retryable = true))
        tcgdex.failAll = 400
        assertThat(repo.lookup(ScanReading(null, "x"))).isEqualTo(LookupResult.Failed(400, retryable = false))
    }

    @Test
    fun `unreachable server is Offline`() = runTest {
        tcgdex.server.close()
        assertThat(repo.lookup(ScanReading(CollectorNumber("125", "197"), null))).isEqualTo(LookupResult.Offline)
    }

    @Test
    fun `cached matches are rebuilt in the given order`() = runTest {
        repo.lookup(ScanReading(CollectorNumber("125", "197"), null))
        repo.lookup(ScanReading(CollectorNumber("025", "165"), null))
        val matches = repo.cachedMatches(listOf("sv03.5-025", "missing", "sv03-125"))
        assertThat(matches.map { it.card.id }).containsExactly("sv03.5-025", "sv03-125").inOrder()
        assertThat(matches[1].cardmarketEurCents).isEqualTo(285)
    }

    @Test
    fun `a later USD-only lookup does not replace a cached EUR price`() = runTest {
        repo.lookup(ScanReading(CollectorNumber("125", "197"), null))
        tcgdex.routes["sets/sv03/125"] = 200 to card(
            "sv03-125", "125", "Flarebeast ex", "sv03", "Ember Crown", 197,
            pricing = """{"tcgplayer":{"unit":"USD","normal":{"marketPrice":9.99}}}""",
        )
        repo.lookup(ScanReading(CollectorNumber("125", "197"), null))
        val cached = db.cardDao().getById("sv03-125")!!
        assertThat(cached.latestPriceSource).isEqualTo(PriceSource.CARDMARKET)
        assertThat(cached.latestPriceCents).isEqualTo(285)
    }

    @Test
    fun `an anniversary reprint that prints the original's number is offered beside the original`() = runTest {
        // the Classic Collection reprints "4/102" from an old set, but TCGdex numbers it 001
        tcgdex.routes["sets"] = 200 to """[
            {"id":"old1","name":"Old Base","cardCount":{"total":102,"official":102}},
            {"id":"anni-c","name":"Party Classic Collection","cardCount":{"total":30,"official":30}}
        ]"""
        fun printed(id: String, localId: String, setId: String, setName: String, official: Int, illustrator: String, picture: Boolean = true) =
            card(id, localId, "Flarebeast", setId, setName, official, image = if (picture) "https://assets.example/en/x/$setId/$localId" else null).replace(
                "\"newField\":\"ignored\"",
                "\"illustrator\":\"$illustrator\",\"hp\":120,\"attacks\":[{\"name\":\"Fire Spin\"}]",
            )
        tcgdex.routes["sets/old1/4"] = 200 to printed("old1-4", "4", "old1", "Old Base", 102, "A. Artist")
        tcgdex.routes["sets/anni-c"] = 200 to """{"id":"anni-c","name":"Party Classic Collection","cardCount":{"official":30,"total":30},
            "cards":[${brief("anni-c-001", "001", "Flarebeast")},${brief("anni-c-002", "002", "Flarebeast")},${brief("anni-c-003", "003", "Leafling")}]}"""
        // TCGdex has no picture of the reprint
        tcgdex.routes["cards/anni-c-001"] = 200 to printed("anni-c-001", "001", "anni-c", "Party Classic Collection", 30, "A. Artist", picture = false)
        // the same name drawn by someone else is another card
        tcgdex.routes["cards/anni-c-002"] = 200 to printed("anni-c-002", "002", "anni-c", "Party Classic Collection", 30, "B. Artist")
        val reprints = ClassicReprints(api, db, app.slabless.data.sets.SetProgressRepository(api, db, app.slabless.data.collection.CollectionRepository(db, clock), clock))
        val withReprints = CardLookupRepository(api, sets, db, CardCache(db, sets, clock), reprints)

        val found = withReprints.lookup(ScanReading(CollectorNumber("4", "102"), "Flarebeast")) as LookupResult.Found

        assertThat(found.matches.map { it.card.id }).containsExactly("old1-4", "anni-c-001")
        // for the picture check: the reprint shares the original's art (its stamp tells them apart)
        assertThat(found.reprintOf).containsExactly("anni-c-001", "old1-4")
        // everything else read agrees with both (same text, the original's number): still both, to pick from
        val seen = ScanEvidence(listOf("Flarebeast", "HP120", "Fire Spin 60", "Illus. A. Artist", "4/102"))
        val withText = (withReprints.lookup(ScanReading(CollectorNumber("4", "102"), "Flarebeast"), seen) as LookupResult.Found)
        assertThat(withText.matches.map { it.card.id }).containsExactly("old1-4", "anni-c-001")
        assertThat(withText.reprintOf).containsExactly("anni-c-001", "old1-4")

        // a misread total finds the original by name and number: the reprint still comes with it
        tcgdex.routes["cards?name=like%3AFlarebeast&pagination%3AitemsPerPage=30&localId=like%3A4"] = 200 to "[" +
            brief("old1-4", "4", "Flarebeast") + "]"
        tcgdex.routes["cards/old1-4"] = 200 to printed("old1-4", "4", "old1", "Old Base", 102, "A. Artist")
        val misread = (withReprints.lookup(ScanReading(CollectorNumber("4", "100"), "Flarebeast"), seen) as LookupResult.Found)
        assertThat(misread.matches.map { it.card.id }).containsExactly("old1-4", "anni-c-001")
    }

    @Test
    fun `the halves of a two-half card are told apart, and each reprint goes with its own half`() = runTest {
        // both halves share name, HP and attacks; the reprint's first half is listed without attacks
        val name = "Sparkmouse & Voltfang LEGEND"
        tcgdex.routes["sets"] = 200 to """[
            {"id":"old4","name":"Old Four","cardCount":{"total":103,"official":102}},
            {"id":"anni-c","name":"Party Classic Collection","cardCount":{"total":30,"official":30}}
        ]"""
        fun half(id: String, localId: String, setId: String, setName: String, official: Int, attacks: String, picture: Boolean) =
            card(id, localId, name, setId, setName, official, image = if (picture) "https://assets.example/en/x/$setId/$localId" else null)
                .replace("\"newField\":\"ignored\"", "\"illustrator\":\"A. Artist\",\"hp\":150,\"attacks\":[$attacks]")
        val attacks = "{\"name\":\"Double Zap\"},{\"name\":\"Storm's End\"}"
        val originals = mapOf(
            "old4-99" to half("old4-99", "99", "old4", "Old Four", 102, attacks, picture = true),
            "old4-100" to half("old4-100", "100", "old4", "Old Four", 102, attacks, picture = true),
        )
        val reprinted = mapOf(
            "anni-c-019" to half("anni-c-019", "019", "anni-c", "Party Classic Collection", 30, "", picture = false),
            "anni-c-020" to half("anni-c-020", "020", "anni-c", "Party Classic Collection", 30, attacks, picture = false),
        )
        (originals + reprinted).forEach { (id, json) -> tcgdex.routes["cards/$id"] = 200 to json }
        tcgdex.routes["sets/old4/99"] = 200 to originals.getValue("old4-99")
        tcgdex.routes["sets/old4/100"] = 200 to originals.getValue("old4-100")
        fun list(id: String, setName: String, official: Int, vararg numbers: String) =
            """{"id":"$id","name":"$setName","cardCount":{"official":$official,"total":$official},
                "cards":[${numbers.joinToString(",") { brief("$id-$it", it, name) }}]}"""
        tcgdex.routes["sets/old4"] = 200 to list("old4", "Old Four", 102, "99", "100")
        tcgdex.routes["sets/anni-c"] = 200 to list("anni-c", "Party Classic Collection", 30, "019", "020")
        val reprints = ClassicReprints(api, db, app.slabless.data.sets.SetProgressRepository(api, db, app.slabless.data.collection.CollectionRepository(db, clock), clock))
        val lookup = CardLookupRepository(api, sets, db, CardCache(db, sets, clock), reprints)

        // a number read: that half and its reprint, not the other half
        for ((number, pair) in mapOf("99" to ("anni-c-019" to "old4-99"), "100" to ("anni-c-020" to "old4-100"))) {
            val seen = ScanEvidence(listOf("Double Zap 100", "attached to $name", "$number/102"))
            val found = lookup.lookup(ScanReading(CollectorNumber(number, "102"), name), seen) as LookupResult.Found
            assertThat(found.matches.map { it.card.id }).containsExactly(pair.first, pair.second)
            assertThat(found.reprintOf).containsExactly(pair.first, pair.second)
        }

        // only the second word of the name read: all four, paired by half for the picture check
        for (search in listOf("Voltfang%20LEGEND", "Sparkmouse%20%26%20Voltfang%20LEGEND")) {
            tcgdex.routes["cards?name=like%3A$search&pagination%3AitemsPerPage=100"] = 200 to
                (originals.keys + reprinted.keys).joinToString(",", "[", "]") { brief(it, it.substringAfterLast('-'), name) }
        }
        tcgdex.routes["cards?name=eq%3ASparkmouse%20%26%20Voltfang%20LEGEND&pagination%3AitemsPerPage=100"] = 200 to "[]"
        val seen = ScanEvidence(listOf("Voltfang LEGEND", "Double Zap 100", "Storm's End"))
        val result = lookup.lookup(ScanReading(null, "Voltfang LEGEND"), seen)
        assertThat(tcgdex.unmapped).isEmpty()
        val found = result as LookupResult.Found
        assertThat(found.matches.map { it.card.id }).containsExactlyElementsIn(originals.keys + reprinted.keys)
        assertThat(found.reprintOf).containsExactly("anni-c-019", "old4-99", "anni-c-020", "old4-100")
    }

    @Test
    fun `when the card found fits the text badly, the name read is searched too`() = runTest {
        // a busy full-art card: "156/" read as "50/", a stray word before the name; card 50 is another card
        tcgdex.routes["sets"] = 200 to """[{"id":"me05","name":"Night Set","cardCount":{"total":160,"official":84}}]"""
        tcgdex.routes["sets/me05"] = 200 to """{"id":"me05","name":"Night Set","abbreviation":{"official":"NIS"}}"""
        tcgdex.routes["sets/me05/150"] = 404 to "{}"
        tcgdex.routes["sets/me05/50"] = 200 to card("me05-050", "050", "Rockling", "me05", "Night Set", 84)
        listOf("SAce%20Velvetail", "Velvetail", "Velvet").forEach {
            tcgdex.routes["cards?name=like%3A$it&pagination%3AitemsPerPage=30&localId=like%3A50"] = 200 to "[]"
        }
        tcgdex.routes["cards?name=like%3ASAce%20Velvetail&pagination%3AitemsPerPage=100"] = 200 to "[]"
        tcgdex.routes["cards?name=like%3AVelvetail&pagination%3AitemsPerPage=100"] = 200 to "[" +
            brief("me05-156", "156", "Velvetail ex") + "]"
        tcgdex.routes["cards?name=like%3AVelvetail%20ex&pagination%3AitemsPerPage=100"] = 200 to "[" +
            brief("me05-156", "156", "Velvetail ex") + "]"
        tcgdex.routes["cards/me05-156"] = 200 to card("me05-156", "156", "Velvetail ex", "me05", "Night Set", 84).replace(
            "\"newField\":\"ignored\"", "\"hp\":320,\"attacks\":[{\"name\":\"Dragon Gale\"}]",
        )
        val seen = ScanEvidence(listOf("SAce Velvetail", "HP320", "Dragon Gale 200", "50/084"))

        val result = repo.lookup(ScanReading(CollectorNumber("50", "084"), "SAce Velvetail"), seen)

        assertThat(unexpected(tcgdex)).isEmpty()
        assertThat((result as LookupResult.Found).matches.map { it.card.id }).containsExactly("me05-156")
    }

    @Test
    fun `the text read picks the printing whose attacks and illustrator it shows`() = runTest {
        // the name alone finds two printings in one set; the number was lost, the attack and illustrator were read
        tcgdex.routes["sets"] = 200 to """[{"id":"me05","name":"Night Set","cardCount":{"total":120,"official":84}}]"""
        fun printed(id: String, localId: String, rarity: String, illustrator: String, attack: String) =
            card(id, localId, "Velvetail ex", "me05", "Night Set", 84, rarity).replace(
                "\"newField\":\"ignored\"",
                "\"illustrator\":\"$illustrator\",\"hp\":240,\"attacks\":[{\"name\":\"$attack\"}]",
            )
        tcgdex.routes["cards?name=like%3AVelvetail%20ex&pagination%3AitemsPerPage=100"] = 200 to "[" +
            brief("me05-050", "050", "Velvetail ex") + "," + brief("me05-115", "115", "Velvetail ex") + "]"
        tcgdex.routes["cards/me05-050"] = 200 to printed("me05-050", "050", "Double rare", "A. Artist", "Night Veil")
        tcgdex.routes["cards/me05-115"] = 200 to printed("me05-115", "115", "Special illustration rare", "B. Painter", "Night Veil")
        val seen = ScanEvidence(listOf("Velvetail ex HP240", "Night Veil 180", "Illus. B. Painter"))

        val ids = (repo.lookup(ScanReading(null, "Velvetail ex"), seen) as LookupResult.Found).matches.map { it.card.id }

        assertThat(ids).containsExactly("me05-115")
    }

    @Test
    fun `with no number, an old printing of a common name is found by the HP read`() = runTest {
        // the name alone finds 8 newer printings first; the old one (70 HP, the attack read) is found by name + HP
        tcgdex.routes["sets"] = 200 to """[{"id":"new1","name":"New Set","cardCount":{"total":200,"official":180}}]"""
        fun printed(id: String, hp: Int, attack: String) = card(id, id.substringAfter('-'), "Sparkmouse", id.substringBefore('-'), "Some Set", 100)
            .replace("\"newField\":\"ignored\"", "\"hp\":$hp,\"attacks\":[{\"name\":\"$attack\"}]")
        val newer = (1..8).map { "new$it-010" }
        tcgdex.routes["cards?name=like%3ASparkmouse&pagination%3AitemsPerPage=100"] = 200 to
            (newer + "old1-020").joinToString(",", "[", "]") { brief(it, it.substringAfter('-'), "Sparkmouse") }
        newer.forEach { tcgdex.routes["cards/$it"] = 200 to printed(it, 90, "Quick Zap") }
        tcgdex.routes["cards?name=like%3ASparkmouse&pagination%3AitemsPerPage=100&hp=eq%3A70"] = 200 to
            "[" + brief("old1-020", "020", "Sparkmouse") + "]"
        tcgdex.routes["cards/old1-020"] = 200 to printed("old1-020", 70, "Thunder Jolt")
        val seen = ScanEvidence(listOf("Sparkmouse 70 HP k", "Thunder Jolt 30"))

        val ids = (repo.lookup(ScanReading(null, "Sparkmouse"), seen) as LookupResult.Found).matches.map { it.card.id }

        assertThat(ids).containsExactly("old1-020")
    }

    @Test
    fun `a set code read before the number finds the card when nothing else does`() = runTest {
        // "CRI EN 119/086" read as "JCRI19/086", no name: the number finds nothing, the set code does
        tcgdex.routes["sets"] = 200 to """[{"id":"me04","name":"Storm Set","cardCount":{"total":122,"official":86}}]"""
        tcgdex.routes["sets?abbreviation.official=eq%3ACRI"] = 200 to """[{"id":"me04","name":"Storm Set"}]"""
        tcgdex.routes["sets?abbreviation.official=eq%3AJCR"] = 200 to "[]"
        tcgdex.routes["cards?set.id=eq%3Ame04&localId=like%3A19&pagination%3AitemsPerPage=30"] = 200 to "[" +
            brief("me04-119", "119", "Velvetail ex") + "," + brief("me04-191", "191", "Rockling") + "]"
        tcgdex.routes["cards/me04-119"] = 200 to card("me04-119", "119", "Velvetail ex", "me04", "Storm Set", 86).replace(
            "\"newField\":\"ignored\"", "\"attacks\":[{\"name\":\"Swift Tail\"}]",
        )
        val seen = ScanEvidence(listOf("Swift Tail 120", "JCRI19/086"))

        val ids = (repo.lookup(ScanReading(CollectorNumber("19", "086"), null), seen) as LookupResult.Found).matches.map { it.card.id }

        assertThat(ids).containsExactly("me04-119")
    }

    @Test
    fun `a number that lost a digit to the set code is found by the name read`() = runTest {
        // printed "CRI EN 119/086", read "CRI19/086" with the name's mark read as junk ("VelvetailCK")
        tcgdex.routes["sets"] = 200 to """[
            {"id":"me04","name":"Storm Set","cardCount":{"total":122,"official":86}},
            {"id":"old2","name":"Older Set","cardCount":{"total":250,"official":230}}
        ]"""
        tcgdex.routes["sets/me04/19"] = 200 to card("me04-019", "019", "Rockling", "me04", "Storm Set", 86)
        tcgdex.routes["cards?name=like%3AVelvetailCK&pagination%3AitemsPerPage=30&localId=like%3A19"] = 200 to "[]"
        // the start of the name finds it; a card in another set ending in 19 is left out by its set's total
        tcgdex.routes["cards?name=like%3AVelvet&pagination%3AitemsPerPage=30&localId=like%3A19"] = 200 to "[" +
            brief("me04-119", "119", "Velvetail ex") + "," + brief("old2-219", "219", "Velvetail") + "," +
            brief("me04-190", "190", "Velvetail ex") + "]"
        tcgdex.routes["cards/me04-119"] = 200 to card("me04-119", "119", "Velvetail ex", "me04", "Storm Set", 86, "Special illustration rare")
        tcgdex.routes["cards/old2-219"] = 200 to card("old2-219", "219", "Velvetail", "old2", "Older Set", 230)

        val ids = (repo.lookup(ScanReading(CollectorNumber("19", "086"), "VelvetailCK")) as LookupResult.Found).matches.map { it.card.id }

        assertThat(ids).containsExactly("me04-119")
    }

    @Test
    fun `cards of other sets with that number and another name are left out`() = runTest {
        tcgdex.routes["sets"] = 200 to """[
            {"id":"s1","name":"First","cardCount":{"total":120,"official":111}},
            {"id":"s2","name":"Second","cardCount":{"total":130,"official":111}}
        ]"""
        tcgdex.routes["sets/s1/57"] = 200 to card("s1-57", "57", "Rockling", "s1", "First", 111)
        tcgdex.routes["sets/s2/57"] = 200 to card("s2-57", "57", "Velvetail GX", "s2", "Second", 111)

        val ids = (repo.lookup(ScanReading(CollectorNumber("57", "111"), "Velvetail X")) as LookupResult.Found).matches.map { it.card.id }

        assertThat(ids).containsExactly("s2-57")
    }

    @Test
    fun `a short name with its mark misread is found by the name the text shows, all its printings`() = runTest {
        // "Zap ex" read as "ZapeX" and no number: "Zap" finds Zap, Zap ex and the older Zap-EX; "Zap ex" and
        // "Zap-EX" read the same, so both are searched, and the attack read picks the printings
        tcgdex.routes["sets"] = 200 to """[{"id":"new1","name":"New Set","cardCount":{"total":200,"official":180}},
            {"id":"old1","name":"Old Set","cardCount":{"total":100,"official":100}}]"""
        tcgdex.routes["sets/new1"] = 200 to """{"id":"new1","name":"New Set","abbreviation":{"official":"NEW"}}"""
        tcgdex.routes["sets/old1"] = 200 to """{"id":"old1","name":"Old Set","abbreviation":{"official":"OLD"}}"""
        listOf("ZapeX", "Zape").forEach { tcgdex.routes["cards?name=like%3A$it&pagination%3AitemsPerPage=100"] = 200 to "[]" }
        tcgdex.routes["cards?name=like%3AZap&pagination%3AitemsPerPage=100"] = 200 to "[" +
            brief("new1-010", "010", "Zap") + "," + brief("new1-066", "066", "Zap ex") + "," + brief("old1-040", "040", "Zap-EX") + "]"
        tcgdex.routes["cards?name=like%3AZap%20ex&pagination%3AitemsPerPage=100"] = 200 to "[" +
            brief("new1-066", "066", "Zap ex") + "," + brief("new1-158", "158", "Zap ex") + "]"
        tcgdex.routes["cards?name=like%3AZap-EX&pagination%3AitemsPerPage=100"] = 200 to "[" + brief("old1-040", "040", "Zap-EX") + "]"
        fun printed(id: String, localId: String, set: String, name: String, attack: String) =
            card(id, localId, name, set, if (set == "new1") "New Set" else "Old Set", if (set == "new1") 180 else 100)
                .replace("\"newField\":\"ignored\"", "\"hp\":180,\"attacks\":[{\"name\":\"$attack\"}]")
        tcgdex.routes["cards/new1-066"] = 200 to printed("new1-066", "066", "new1", "Zap ex", "Static Bolt")
        tcgdex.routes["cards/new1-158"] = 200 to printed("new1-158", "158", "new1", "Zap ex", "Static Bolt")
        tcgdex.routes["cards/old1-040"] = 200 to printed("old1-040", "040", "old1", "Zap-EX", "Old Spark")
        tcgdex.routes["cards/new1-010"] = 200 to printed("new1-010", "010", "new1", "Zap", "Tiny Spark")
        val seen = ScanEvidence(listOf("ZapeX", "Zap ex", "HP180", "Static Bolt 120"))

        val result = repo.lookup(ScanReading(null, "ZapeX"), seen)

        assertThat(unexpected(tcgdex)).isEmpty()
        assertThat((result as LookupResult.Found).matches.map { it.card.id }).containsExactly("new1-066", "new1-158")
    }

    @Test
    fun `a stray word read as the name finds nothing rather than a guess`() = runTest {
        tcgdex.routes["sets"] = 200 to """[{"id":"new1","name":"New Set","cardCount":{"total":200,"official":180}}]"""
        tcgdex.routes["sets/new1"] = 200 to """{"id":"new1","name":"New Set","abbreviation":{"official":"NEW"}}"""
        // "BASIC" read as "RASIG": its shortened spelling finds an unrelated card that nothing read fits
        listOf("RASIG", "RASI").forEach { tcgdex.routes["cards?name=like%3A$it&pagination%3AitemsPerPage=100"] = 200 to "[]" }
        listOf("RAS", "Rascalion").forEach {
            tcgdex.routes["cards?name=like%3A$it&pagination%3AitemsPerPage=100"] = 200 to "[" + brief("new1-020", "020", "Rascalion") + "]"
        }
        tcgdex.routes["cards/new1-020"] = 200 to card("new1-020", "020", "Rascalion", "new1", "New Set", 180)

        val result = repo.lookup(ScanReading(null, "RASIG"), ScanEvidence(listOf("RASIG", "Retreat")))

        assertThat(unexpected(tcgdex)).isEmpty()
        assertThat(result).isEqualTo(LookupResult.NotFound)
    }

    @Test
    fun `a total one digit off finds the card even when the name is garbled, if the text read fits it`() = runTest {
        // "152/129" read for a set of 128, the name read as "dewar": the attack read says it's card 152
        tcgdex.routes["sets"] = 200 to """[{"id":"new1","name":"New Set","cardCount":{"total":161,"official":128}}]"""
        tcgdex.routes["sets/new1"] = 200 to """{"id":"new1","name":"New Set","abbreviation":{"official":"NEW"}}"""
        tcgdex.routes["sets/new1/152"] = 200 to card("new1-152", "152", "Zap ex", "new1", "New Set", 128).replace(
            "\"newField\":\"ignored\"", "\"hp\":180,\"attacks\":[{\"name\":\"Static Bolt\"}]",
        )
        listOf("dewar", "dew", "dewa").forEach {
            tcgdex.routes["cards?name=like%3A$it&pagination%3AitemsPerPage=30&localId=like%3A152"] = 200 to "[]"
            tcgdex.routes["cards?name=like%3A$it&pagination%3AitemsPerPage=100"] = 200 to "[]"
        }
        val seen = ScanEvidence(listOf("dewar", "HP180", "Static Bolt 120", "152/129"))

        val result = repo.lookup(ScanReading(CollectorNumber("152", "129"), "dewar"), seen)

        assertThat(unexpected(tcgdex)).isEmpty()
        assertThat((result as LookupResult.Found).matches.map { it.card.id }).containsExactly("new1-152")
    }

    @Test
    fun `a number one digit short of the total also tries the card above the total, for the text to decide`() = runTest {
        // the special illustration rare "150/128" read as "50/128": card 50 is the same name, card 150 the one shown
        tcgdex.routes["sets"] = 200 to """[{"id":"new1","name":"New Set","cardCount":{"total":161,"official":128}}]"""
        tcgdex.routes["sets/new1"] = 200 to """{"id":"new1","name":"New Set","abbreviation":{"official":"NEW"}}"""
        fun printed(id: String, localId: String, illustrator: String) = card(id, localId, "Zap ex", "new1", "New Set", 128)
            .replace("\"newField\":\"ignored\"", "\"illustrator\":\"$illustrator\",\"hp\":180,\"attacks\":[{\"name\":\"Static Bolt\"}]")
        tcgdex.routes["sets/new1/50"] = 200 to printed("new1-050", "050", "A. Artist")
        tcgdex.routes["sets/new1/150"] = 200 to printed("new1-150", "150", "B. Painter")

        val unclear = repo.lookup(ScanReading(CollectorNumber("50", "128"), "Zap ex"), ScanEvidence(listOf("Zap ex", "Static Bolt")))
        val painter = repo.lookup(ScanReading(CollectorNumber("50", "128"), "Zap ex"), ScanEvidence(listOf("Zap ex", "Static Bolt", "Illus. B. Painter")))

        assertThat(unexpected(tcgdex)).isEmpty()
        assertThat((unclear as LookupResult.Found).matches.map { it.card.id }).containsExactly("new1-050", "new1-150")
        // the illustrator read puts the special illustration rare first (still both: half a point apart)
        assertThat((painter as LookupResult.Found).matches.first().card.id).isEqualTo("new1-150")
    }

    @Test
    fun `a promo number missing its last digit still finds the promo by name`() = runTest {
        // "MEP057" read as "MEP05": the number finds other sets' card 5; the name's printings are ranked by the number
        tcgdex.routes["sets"] = 200 to """[{"id":"mep","name":"Promos","cardCount":{"total":120,"official":0}},
            {"id":"new1","name":"New Set","cardCount":{"total":161,"official":128}}]"""
        tcgdex.routes["sets/mep"] = 200 to """{"id":"mep","name":"Promos","abbreviation":{"official":"MEP"}}"""
        tcgdex.routes["sets/new1"] = 200 to """{"id":"new1","name":"New Set","abbreviation":{"official":"NEW"}}"""
        tcgdex.routes["sets/mep/05"] = 404 to "{}"
        listOf("Drizzle", "Drizzl").forEach {
            tcgdex.routes["cards?name=like%3A$it&pagination%3AitemsPerPage=30&localId=like%3A5"] = 200 to "[]"
        }
        tcgdex.routes["cards?name=like%3ADrizzle&pagination%3AitemsPerPage=100"] = 200 to "[" +
            (1..9).joinToString(",") { brief("new1-0${it}0", "0${it}0", "Drizzle") } + "," + brief("mep-057", "057", "Drizzle") + "]"
        (1..9).forEach { tcgdex.routes["cards/new1-0${it}0"] = 200 to card("new1-0${it}0", "0${it}0", "Drizzle", "new1", "New Set", 128) }
        tcgdex.routes["cards/mep-057"] = 200 to card("mep-057", "057", "Drizzle", "mep", "Promos", 0).replace(
            "\"newField\":\"ignored\"", "\"attacks\":[{\"name\":\"Mud Splash\"}]",
        )

        val result = repo.lookup(ScanReading(CollectorNumber("MEP05", null), "Drizzle"), ScanEvidence(listOf("Drizzle", "Mud Splash", "MEP05")))

        assertThat((result as LookupResult.Found).matches.map { it.card.id }).containsExactly("mep-057")
    }

    @Test
    fun `a misread number that finds the same name in a set with another total looks in the sets printing the total read`() = runTest {
        // "51/64" read as "5/64": the name and number 5 fit another set's printing exactly (6 points), but that set
        // prints "/100", so the name is also searched in the sets printing 64, and the attack read picks card 51
        tcgdex.routes["sets"] = 200 to """[{"id":"old3","name":"Old Set","cardCount":{"total":64,"official":64}},
            {"id":"new1","name":"New Set","cardCount":{"total":110,"official":100}}]"""
        tcgdex.routes["sets/old3"] = 200 to """{"id":"old3","name":"Old Set","abbreviation":{"official":"OLD"}}"""
        tcgdex.routes["sets/new1"] = 200 to """{"id":"new1","name":"New Set","abbreviation":{"official":"NEW"}}"""
        tcgdex.routes["sets/old3/5"] = 200 to card("old3-5", "5", "Ironpod", "old3", "Old Set", 64)
        tcgdex.routes["cards?name=like%3AShellbug&pagination%3AitemsPerPage=30&localId=like%3A5"] = 200 to "[" + brief("new1-005", "005", "Shellbug") + "]"
        tcgdex.routes["cards/new1-005"] = 200 to card("new1-005", "005", "Shellbug", "new1", "New Set", 100)
        tcgdex.routes["cards?name=like%3AShellbug&pagination%3AitemsPerPage=100&set.cardCount.official=eq%3A64"] = 200 to "[" +
            brief("old3-51", "51", "Shellbug") + "]"
        tcgdex.routes["cards/old3-51"] = 200 to card("old3-51", "51", "Shellbug", "old3", "Old Set", 64)
            .replace("\"newField\":\"ignored\"", "\"hp\":60,\"attacks\":[{\"name\":\"Shell Shield\"}]")

        val result = repo.lookup(ScanReading(CollectorNumber("5", "64"), "Shellbug"), ScanEvidence(listOf("Shellbug 60 HP", "Shell Shield", "5/64")))

        assertThat((result as LookupResult.Found).matches.map { it.card.id }).containsExactly("old3-51")
    }

    @Test
    fun `capitals read glued before a name are cut off when nothing else finds it`() = runTest {
        // a label's letters read onto the name of a full-art card, no number read
        tcgdex.routes["sets"] = 200 to """[{"id":"new1","name":"New Set","cardCount":{"total":200,"official":180}}]"""
        tcgdex.routes["sets/new1"] = 200 to """{"id":"new1","name":"New Set","abbreviation":{"official":"NEW"}}"""
        tcgdex.routes["cards?name=like%3AAEGAMVelvetail&pagination%3AitemsPerPage=100"] = 200 to "[]"
        tcgdex.routes["cards?name=like%3AVelvetail&pagination%3AitemsPerPage=100"] = 200 to "[" + brief("new1-190", "190", "Velvetail") + "]"
        tcgdex.routes["cards/new1-190"] = 200 to card("new1-190", "190", "Velvetail", "new1", "New Set", 180)

        val result = repo.lookup(ScanReading(null, "AEGAMVelvetail"), ScanEvidence(listOf("AEGAMVelvetail", "HP90")))

        assertThat((result as LookupResult.Found).matches.map { it.card.id }).containsExactly("new1-190")
    }

    @Test
    fun `with no number read and only the name fitting, every printing of the name is offered, closest first`() = runTest {
        tcgdex.routes["sets"] = 200 to """[{"id":"old1","name":"Old Set","cardCount":{"total":110,"official":102}},
            {"id":"mid1","name":"Mid Set","cardCount":{"total":160,"official":150}},
            {"id":"new1","name":"New Set","cardCount":{"total":200,"official":180}}]"""
        listOf("old1" to "OLD", "mid1" to "MID", "new1" to "NEW").forEach { (id, code) ->
            tcgdex.routes["sets/$id"] = 200 to """{"id":"$id","name":"$id","abbreviation":{"official":"$code"}}"""
        }
        tcgdex.routes["cards?name=like%3AVelvetail&pagination%3AitemsPerPage=100"] = 200 to "[" +
            brief("new1-090", "090", "Velvetail") + "," + brief("mid1-040", "040", "Velvetail") + "]"
        tcgdex.routes["cards/new1-090"] = 200 to card("new1-090", "090", "Velvetail", "new1", "New Set", 180)
        // the HP read fits this one
        tcgdex.routes["cards/mid1-040"] = 200 to card("mid1-040", "040", "Velvetail", "mid1", "Mid Set", 150)
            .replace("\"newField\":\"ignored\"", "\"hp\":90")
        tcgdex.routes["cards?name=eq%3AVelvetail&pagination%3AitemsPerPage=100"] = 200 to "[" +
            brief("old1-012", "12", "Velvetail") + "," + brief("new1-090", "090", "Velvetail") + "," + brief("mid1-040", "040", "Velvetail") + "]"

        val result = repo.lookup(ScanReading(null, "Velvetail"), ScanEvidence(listOf("Velvetail", "HP90"))) as LookupResult.Found

        assertThat(result.closest).isEqualTo(1)
        // the closest, then the rest newest first; the old printing is known only from the search, without a price
        assertThat(result.matches.map { it.card.id }).containsExactly("mid1-040", "new1-090", "old1-012").inOrder()
        assertThat(db.cardDao().getById("old1-012")!!.priceUpdatedAt).isNull()
    }

    @Test
    fun `an i read as l is tried when the name as read finds nothing`() = runTest {
        tcgdex.routes["sets"] = 200 to """[{"id":"new1","name":"New Set","cardCount":{"total":200,"official":180}}]"""
        tcgdex.routes["sets/new1"] = 200 to """{"id":"new1","name":"New Set","abbreviation":{"official":"NEW"}}"""
        tcgdex.routes["cards?name=like%3AVelvetall&pagination%3AitemsPerPage=100"] = 200 to "[]"
        tcgdex.routes["cards?name=like%3AVelvetail&pagination%3AitemsPerPage=100"] = 200 to "[" + brief("new1-190", "190", "Velvetail") + "]"
        tcgdex.routes["cards/new1-190"] = 200 to card("new1-190", "190", "Velvetail", "new1", "New Set", 180)
            .replace("\"newField\":\"ignored\"", "\"attacks\":[{\"name\":\"Night Veil\"}]")

        val result = repo.lookup(ScanReading(null, "Velvetall"), ScanEvidence(listOf("Velvetall", "Night Veil 120")))

        assertThat((result as LookupResult.Found).matches.map { it.card.id }).containsExactly("new1-190")
    }

    /** Requests the fake has no answer for, other than name searches for a spelling that finds nothing (a 404). */
    private fun unexpected(tcgdex: FakeTcgdex) =
        tcgdex.unmapped.filterNot { it.startsWith("cards?name=like%3A") && !it.contains("localId") }
}

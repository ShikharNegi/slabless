package app.slabless.data.cards

import androidx.test.ext.junit.runners.AndroidJUnit4
import app.slabless.data.db.entity.CardLanguage
import app.slabless.data.prices.PriceRefreshRepository
import app.slabless.scan.CollectorNumber
import app.slabless.scan.LanguageDetector
import app.slabless.scan.NameSimilarity
import app.slabless.scan.ScanEvidence
import app.slabless.scan.ScanReading
import app.slabless.testing.FakeTcgdex
import app.slabless.testing.FakeTcgdex.Companion.PRICING
import app.slabless.testing.FakeTcgdex.Companion.card
import app.slabless.testing.MutableClock
import app.slabless.testing.inMemoryDatabase
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Japanese cards: their own TCGdex catalogue, stored as "ja@…". Names, sets and codes are invented (the layout is
 * modelled on real cards: "たね" stage label, kana name, "HP 80", the set code box before "046/063").
 */
@RunWith(AndroidJUnit4::class)
class JapaneseLookupTest {

    private val db = inMemoryDatabase()
    private val clock = MutableClock()
    private val tcgdex = FakeTcgdex()
    private val api = tcgdex.api()
    private val sets = SetRepository(api, db.setDao(), clock)
    private val cache = CardCache(db, sets, clock)
    private val lookup = CardLookupRepository(api, sets, db, cache, null, tcgdex.languages(), CardNames(db, tcgdex.languages()))

    private val number = CollectorNumber("046", "063")
    private fun japaneseText(vararg extra: String) =
        ScanEvidence(listOf("たね", "ズモモ", "HP 80", "とびはねる", "コインを1回投げる。", *extra))

    private fun jaCard(set: String, localId: String, name: String) =
        card("$set-$localId", localId, name, set, "テストセット", 63, pricing = PRICING, image = null)

    @Before
    fun routes() {
        tcgdex.emptySearches = true
        tcgdex.routes["sets"] = 200 to """[{"id":"tst","name":"Test Set","cardCount":{"total":80,"official":60}}]"""
        tcgdex.routes["/v2/ja/sets"] = 200 to """[
            {"id":"Q1L","name":"テストL","cardCount":{"total":92,"official":63}},
            {"id":"Q1S","name":"テストS","cardCount":{"total":92,"official":63}},
            {"id":"Q6","name":"テスト6","cardCount":{"total":113,"official":76}}]"""
        tcgdex.routes["/v2/ja/sets/Q1L/046"] = 200 to jaCard("Q1L", "046", "ズモモ")
        tcgdex.routes["/v2/ja/sets/Q1S/046"] = 200 to jaCard("Q1S", "046", "ポテリス")
        tcgdex.routes["/v2/ja/cards/Q1L-046"] = 200 to jaCard("Q1L", "046", "ズモモ")
        tcgdex.routes["/v2/ja/sets/Q1L"] = 200 to """{"id":"Q1L","name":"テストL","cardCount":{"total":92,"official":63},"releaseDate":"2025-08-01"}"""
        tcgdex.routes["/v2/ja/sets/Q1S"] = 200 to """{"id":"Q1S","name":"テストS","cardCount":{"total":92,"official":63},"releaseDate":"2025-08-01"}"""
    }

    @After fun tearDown() { db.close(); tcgdex.close() }

    private fun requests(): List<String> = List(tcgdex.server.requestCount) { tcgdex.server.takeRequest().target }

    @Test
    fun `kana read means Japanese, kanji alone doesn't`() {
        assertThat(LanguageDetector.detect(japaneseText().lines)).isEqualTo(CardLanguage.JAPANESE)
        assertThat(LanguageDetector.isJapanese(listOf("基础", "火焰屏障", "在下一个对手的回合"))).isFalse()
        assertThat(LanguageDetector.isJapanese(listOf("Flip a coin. If heads, 30 damage", "046/063"))).isFalse()
    }

    @Test
    fun `the set code read picks the set, misread letters and all`() = runTest {
        val found = lookup.lookup(ScanReading(number, "ズモモ"), japaneseText("QIL 046/063 C")) as LookupResult.Found
        assertThat(found.language).isEqualTo(CardLanguage.JAPANESE)
        val card = found.matches.single().card
        assertThat(card.id).isEqualTo("ja@Q1L-046")
        assertThat(card.name).isEqualTo("ズモモ")
        assertThat(db.cardDao().getById("ja@Q1L-046")).isNotNull()
        // never asked in English
        assertThat(requests().filter { it.startsWith("/v2/en/") && !it.startsWith("/v2/en/sets") }).isEmpty()
    }

    @Test
    fun `without a code, every set printing that total offers its card`() = runTest {
        val found = lookup.lookup(ScanReading(number, "ズモモ"), japaneseText("046/063")) as LookupResult.Found
        assertThat(found.matches.map { it.card.id }).containsExactly("ja@Q1L-046", "ja@Q1S-046")
        // the name read ranks the one it fits first
        assertThat(found.matches.first().card.id).isEqualTo("ja@Q1L-046")
    }

    @Test
    fun `a stored Japanese card refreshes from the Japanese catalogue, under the same id`() = runTest {
        lookup.lookup(ScanReading(number, "ズモモ"), japaneseText("Q1L 046/063"))
        clock.advanceDays(2)
        val refresh = PriceRefreshRepository(api, cache, db, clock, 0)
        assertThat(refresh.ensureFresh("ja@Q1L-046")).isEqualTo(PriceRefreshRepository.CardFetch.UPDATED)
        assertThat(requests()).contains("/v2/ja/cards/Q1L-046")
        // one row, under the prefixed id: nothing stored under TCGdex's bare id
        assertThat(db.cardDao().getById("ja@Q1L-046")?.priceUpdatedAt).isNotNull()
        assertThat(db.cardDao().getById("Q1L-046")).isNull()
        assertThat(db.setDao().getById("ja@Q1L")).isNotNull()
    }

    @Test
    fun `an English number never finds a Japanese set`() = runTest {
        lookup.lookup(ScanReading(number, "ズモモ"), japaneseText("Q1L 046/063"))
        assertThat(db.setDao().findByPrintedTotal(63)).isEmpty()
        val english = lookup.lookup(ScanReading(number, "Sparkmouse"), ScanEvidence(listOf("Sparkmouse", "Flip a coin. If heads, then", "046/063")))
        assertThat(english).isEqualTo(LookupResult.NotFound)
    }

    @Test
    fun `set codes fold the letters the reader mixes up with digits`() {
        assertThat(JapaneseLookup.sameCode("QIL", "ja@Q1L")).isTrue()
        assertThat(JapaneseLookup.sameCode("Q1L", "ja@Q1S")).isFalse()
        assertThat(JapaneseLookup.sameCode("q6", "ja@Q6")).isTrue()
        assertThat(JapaneseLookup.codesIn(listOf("Illus. Someone", "J Q6 061/076 C"))).containsAtLeast("Q6", "Illus")
    }

    @Test
    fun `kana names compare, a missed sound mark counts as read`() {
        assertThat(NameSimilarity.score("ズモモ", "ズモモ")).isEqualTo(1.0)
        assertThat(NameSimilarity.score("スモモ", "ズモモ")).isEqualTo(1.0)
        assertThat(NameSimilarity.score("ポテリス", "ズモモ")).isLessThan(0.5)
        // Latin names as before
        assertThat(NameSimilarity.score("Sparkmouse", "Sparkmouse ex")).isGreaterThan(0.8)
    }

    @Test
    fun `the set code as the S24 read it off real cards picks the right set`() {
        fun set(id: String, total: Int) = app.slabless.data.remote.TcgdexSetBrief("ja@$id", id, app.slabless.data.remote.TcgdexCardCount(total + 30, total))
        // the real sets sharing these printed totals
        val of63 = listOf(set("M1L", 63), set("M1S", 63), set("SV9a", 63))
        val of76 = listOf(set("BW9", 76), set("S3a", 76), set("M6", 76))
        fun pick(sets: List<app.slabless.data.remote.TcgdexSetBrief>, line: String, number: String) =
            JapaneseLookup.pickByCode(sets, listOf("Illus. Someone", line), number)?.id
        // number lines exactly as read (Dec 18, M1L and M6 cards)
        for (line in listOf("OL 046/063 RR", "DL 046/063 RR", "OL O46/063) RR", "DL 053/063C")) {
            assertThat(pick(of63, line, line.substringBefore('/').takeLast(3).replace('O', '0'))).isEqualTo("ja@M1L")
        }
        for ((line, n) in listOf("JM6002/076 C" to "002", "JM6 023/076 U" to "023", "JMO 023/076 U" to "023", "JM6 061/076 c" to "061")) {
            assertThat(pick(of76, line, n)).isEqualTo("ja@M6")
        }
        // no code read: no guess
        assertThat(pick(of63, "046/063 RR", "046")).isNull()
        assertThat(pick(of76, "023/076U", "023")).isNull()
    }

    @Test
    fun `the previous card's number line doesn't count`() {
        fun set(id: String, total: Int) = app.slabless.data.remote.TcgdexSetBrief("ja@$id", id, app.slabless.data.remote.TcgdexCardCount(total + 30, total))
        val of63 = listOf(set("M1L", 63), set("M1S", 63), set("SV9a", 63))
        // the S24's window at the 014 card's lookup (Dec 18): its own line, and the 053 card's scanned 4 s before
        val window = listOf("DS o53/063 €", "UL o53/063e", "2025 Pokémon/Nintendo/Creatures/GAME FREAK.", "DL o14/063U", "DL 014/063 U")
        assertThat(JapaneseLookup.pickByCode(of63, window, "014")?.id).isEqualTo("ja@M1L")
    }
}

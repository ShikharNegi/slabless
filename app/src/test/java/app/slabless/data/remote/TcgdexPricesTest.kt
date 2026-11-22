package app.slabless.data.remote

import com.google.common.truth.Truth.assertThat
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import org.junit.Test

class TcgdexPricesTest {

    private fun obj(s: String): JsonObject = Json.parseToJsonElement(s).jsonObject

    @Test
    fun `cardmarket uses trend, then avg, then holo prices`() {
        assertThat(TcgdexPrices.cardmarketEurCents(obj("""{"cardmarket":{"unit":"EUR","trend":0.17,"avg":0.15}}"""))).isEqualTo(17)
        assertThat(TcgdexPrices.cardmarketEurCents(obj("""{"cardmarket":{"unit":"EUR","trend":null,"avg":12.5}}"""))).isEqualTo(1250)
        assertThat(TcgdexPrices.cardmarketEurCents(obj("""{"cardmarket":{"unit":"EUR","trend-holo":4.005}}"""))).isEqualTo(401)
        assertThat(TcgdexPrices.cardmarketEurCents(obj("""{"cardmarket":{"unit":"EUR","trend":0}}"""))).isNull()
        assertThat(TcgdexPrices.cardmarketEurCents(obj("""{"cardmarket":{"unit":"USD","trend":1}}"""))).isNull()
        assertThat(TcgdexPrices.cardmarketEurCents(null)).isNull()
    }

    @Test
    fun `decimal values are exact, not floating point`() {
        // 0.29 * 100 in Double is 28.999999999999996; reading the literal avoids that.
        assertThat(TcgdexPrices.cardmarketEurCents(obj("""{"cardmarket":{"trend":0.29}}"""))).isEqualTo(29)
        assertThat(TcgdexPrices.cardmarketEurCents(obj("""{"cardmarket":{"trend":1234.56}}"""))).isEqualTo(123456)
    }

    @Test
    fun `tcgplayer prefers normal market price and falls back to other variants`() {
        assertThat(
            TcgdexPrices.tcgplayerUsdCents(
                obj("""{"tcgplayer":{"unit":"USD","reverse-holofoil":{"marketPrice":0.85},"normal":{"marketPrice":0.32}}}"""),
            ),
        ).isEqualTo(32)
        assertThat(
            TcgdexPrices.tcgplayerUsdCents(obj("""{"tcgplayer":{"unit":"USD","holofoil":{"marketPrice":null,"midPrice":5}}}""")),
        ).isEqualTo(500)
        assertThat(TcgdexPrices.tcgplayerUsdCents(obj("""{"tcgplayer":{"unit":"USD"}}"""))).isNull()
    }
}

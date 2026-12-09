package app.slabless.data.remote

import app.slabless.di.NetworkModule
import com.google.common.truth.Truth.assertThat
import org.junit.Test

/** Fixtures mirror real TCGdex `variants_detailed` shapes (prices from a live sample). */
class TcgdexVariantsTest {

    private fun variants(json: String): List<TcgdexVariant> =
        NetworkModule.json.decodeFromString("[$json]")

    private val commonWithPatterns = variants(
        """
        {"type":"normal","size":"standard","variantId":"n","pricing":{"cardmarket":{"unit":"EUR","trend":0.03,"trend-holo":0.08},
          "tcgplayer":{"unit":"USD","normal":{"marketPrice":0.06},"reverse-holofoil":{"marketPrice":0.12}}}},
        {"type":"reverse","size":"standard","variantId":"r","pricing":{"cardmarket":{"unit":"EUR","trend":0.03,"trend-holo":0.08},
          "tcgplayer":{"unit":"USD","normal":{"marketPrice":0.06},"reverse-holofoil":{"marketPrice":0.12}}}},
        {"type":"reverse","size":"standard","foil":"starburst","variantId":"sb","pricing":{"cardmarket":{"unit":"EUR","trend":0,"trend-holo":1.9},
          "tcgplayer":{"unit":"USD","holofoil":{"marketPrice":0.97}}}},
        {"type":"reverse","size":"standard","foil":"cosmos","variantId":"co","pricing":{"cardmarket":{"unit":"EUR","trend":0.25,"trend-holo":0.25},
          "tcgplayer":{"unit":"USD","holofoil":{"marketPrice":0.28}}}}
        """,
    )

    @Test
    fun `each variant gets its own price`() {
        val parsed = TcgdexVariants.parse(commonWithPatterns).associateBy { it.key }
        assertThat(parsed.getValue("n").cardmarketEurCents).isEqualTo(3)
        assertThat(parsed.getValue("n").tcgplayerUsdCents).isEqualTo(6)
        assertThat(parsed.getValue("r").cardmarketEurCents).isEqualTo(8)    // trend-holo, not the normal trend
        assertThat(parsed.getValue("r").tcgplayerUsdCents).isEqualTo(12)
        assertThat(parsed.getValue("sb").cardmarketEurCents).isEqualTo(190) // trend is 0, so trend-holo
        assertThat(parsed.getValue("sb").tcgplayerUsdCents).isEqualTo(97)
        assertThat(parsed.getValue("co").cardmarketEurCents).isEqualTo(25)
    }

    @Test
    fun `TCGdex's placeholder printing for a new set is left out`() {
        val parsed = TcgdexVariants.parse(variants("""{"type":"normal","size":"standard","variantId":"generated"}"""))
        assertThat(parsed).isEmpty()
    }

    @Test
    fun `labels are built from API identifiers`() {
        val labels = TcgdexVariants.parse(commonWithPatterns).map { it.label }
        assertThat(labels).containsExactly("Normal", "Reverse holo", "Reverse holo · Starburst pattern", "Reverse holo · Cosmos pattern")
        assertThat(
            TcgdexVariants.label(TcgdexVariant(type = "holo", subtype = "shadowless", stamp = listOf("1st-edition"), variantId = "x")),
        ).isEqualTo("Holo · Shadowless · 1st edition")
        assertThat(TcgdexVariants.label(TcgdexVariant(type = "holo", size = "jumbo", variantId = "j"))).isEqualTo("Holo · Jumbo")
        assertThat(TcgdexVariants.label(TcgdexVariant(type = "normal", stamp = listOf("snowflake"), variantId = "s")))
            .isEqualTo("Normal · Snowflake stamp")
        assertThat(TcgdexVariants.humanize("1999-2000-copyright")).isEqualTo("1999-2000 copyright")
    }

    @Test
    fun `plain variants sort first and the default is the plain normal or holo`() {
        val parsed = TcgdexVariants.parse(commonWithPatterns)
        assertThat(parsed.map { it.key }).containsExactly("n", "r", "sb", "co").inOrder()
        assertThat(TcgdexVariants.default(parsed)!!.key).isEqualTo("n")

        val holoCard = TcgdexVariants.parse(
            variants(
                """
                {"type":"holo","size":"jumbo","variantId":"hj"},
                {"type":"holo","subtype":"shadowless","stamp":["1st-edition"],"variantId":"h1",
                  "pricing":{"cardmarket":{"unit":"EUR","trend":3096.21,"trend-holo":0}}},
                {"type":"holo","subtype":"unlimited","size":"standard","variantId":"hu",
                  "pricing":{"cardmarket":{"unit":"EUR","trend":371.79,"trend-holo":123.63},"tcgplayer":{"unit":"USD","holofoil":{"marketPrice":1001.05}}}}
                """,
            ),
        )
        assertThat(TcgdexVariants.default(holoCard)!!.key).isEqualTo("hu")
        assertThat(holoCard.first { it.key == "hu" }.cardmarketEurCents).isEqualTo(37179)
        assertThat(holoCard.first { it.key == "h1" }.cardmarketEurCents).isEqualTo(309621)
        assertThat(holoCard.first { it.key == "h1" }.tcgplayerUsdCents).isNull()
        assertThat(holoCard.last().key).isEqualTo("hj")
    }

    @Test
    fun `averages follow the same normal-vs-holo field rules`() {
        val v = variants(
            """
            {"type":"normal","variantId":"n","pricing":{"cardmarket":{"avg7":0.2,"avg30":0.3,"avg7-holo":1.2,"avg30-holo":1.3}}},
            {"type":"reverse","variantId":"r","pricing":{"cardmarket":{"avg7":0.2,"avg30":0.3,"avg7-holo":1.2,"avg30-holo":1.3}}}
            """,
        )
        val parsed = TcgdexVariants.parse(v).associateBy { it.key }
        assertThat(parsed.getValue("n").cardmarketAvg7Cents).isEqualTo(20)
        assertThat(parsed.getValue("n").cardmarketAvg30Cents).isEqualTo(30)
        assertThat(parsed.getValue("r").cardmarketAvg7Cents).isEqualTo(120)
        assertThat(parsed.getValue("r").cardmarketAvg30Cents).isEqualTo(130)
    }

    @Test
    fun `plain reverse without holo prices has no Cardmarket price rather than the normal one`() {
        val reverse = variants(
            """{"type":"reverse","variantId":"r","pricing":{"cardmarket":{"unit":"EUR","trend":0.5}}}""",
        ).single()
        assertThat(TcgdexVariants.cardmarketEurCents(reverse)).isNull()
    }

    @Test
    fun `listing numbers come from thirdParty, else from the pricing block the price comes from`() {
        val parsed = TcgdexVariants.parse(
            variants(
                """
                {"type":"normal","variantId":"n","thirdParty":{"cardmarket":733620,"tcgplayer":517033,"cardtrader":1},
                  "pricing":{"cardmarket":{"idProduct":1,"trend":0.18},"tcgplayer":{"normal":{"productId":2,"marketPrice":0.27}}}},
                {"type":"reverse","variantId":"r",
                  "pricing":{"cardmarket":{"idProduct":733620,"trend-holo":0.61},"tcgplayer":{"normal":{"productId":9},"reverse-holofoil":{"productId":517034,"marketPrice":0.65}}}},
                {"type":"holo","variantId":"h"}
                """,
            ),
        ).associateBy { it.key }
        assertThat(parsed.getValue("n").cardmarketProductId).isEqualTo(733620)
        assertThat(parsed.getValue("n").tcgplayerProductId).isEqualTo(517033)
        assertThat(parsed.getValue("r").cardmarketProductId).isEqualTo(733620)
        assertThat(parsed.getValue("r").tcgplayerProductId).isEqualTo(517034) // the reverse's own entry, not "normal"
        assertThat(parsed.getValue("h").cardmarketProductId).isNull()
        assertThat(parsed.getValue("h").tcgplayerProductId).isNull()
    }
}

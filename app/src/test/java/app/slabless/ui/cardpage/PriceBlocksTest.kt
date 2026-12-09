package app.slabless.ui.cardpage

import app.slabless.data.db.entity.CardVariantEntity
import com.google.common.truth.Truth.assertThat
import java.util.Locale
import org.junit.After
import org.junit.Before
import org.junit.Test

class PriceBlocksTest {
    private var saved: Locale = Locale.getDefault()
    @Before fun english() { saved = Locale.getDefault(); Locale.setDefault(Locale.UK) }
    @After fun restore() { Locale.setDefault(saved) }

    private fun variant(id: String, label: String, eur: Long? = null, usd: Long? = null, cm: Long? = null, tp: Long? = null) =
        CardVariantEntity("c", id, "normal", label, 0, eur, usd, cardmarketProductId = cm, tcgplayerProductId = tp)

    @Test
    fun `each printing lists its marketplaces with links where TCGdex gives the product`() {
        val blocks = priceBlocks(
            listOf(
                variant("n", "Normal", eur = 18, usd = 27, cm = 733620, tp = 517033),
                variant("r", "Reverse holo", eur = 61, usd = null, cm = 733620, tp = null),
                variant("x", "Holo · Jumbo"),
            ),
        )
        assertThat(blocks.map { it.label }).containsExactly("Normal", "Reverse holo").inOrder() // nothing to show: left out
        val normal = blocks[0].sources
        assertThat(normal.map { it.site }).containsExactly("Cardmarket", "TCGplayer").inOrder()
        assertThat(normal[0].url).isEqualTo("https://www.cardmarket.com/en/Pokemon/Products?idProduct=733620")
        assertThat(normal[1].url).isEqualTo("https://www.tcgplayer.com/product/517033")
        assertThat(normal[1].price).contains("0.27")
        // TCGplayer has neither a price nor a product for the reverse: no row
        assertThat(blocks[1].sources.map { it.site }).containsExactly("Cardmarket")
    }

    @Test
    fun `a listing without a price still links, a price without a listing doesn't`() {
        val s = priceBlocks(listOf(variant("n", "Normal", usd = 27, cm = 5))).single().sources
        assertThat(s[0].price).isNull()
        assertThat(s[0].url).isNotNull()
        assertThat(s[1].url).isNull()
        assertThat(s[1].price).isNotNull()
    }
}

package app.slabless.data.sets

import app.slabless.data.collection.OwnedCard
import app.slabless.data.db.entity.CardCondition
import app.slabless.data.db.entity.SetCardEntity
import app.slabless.data.db.entity.SetEntity
import com.google.common.truth.Truth.assertThat
import org.junit.Test

class SetProgressTest {

    private var nextId = 1L

    private fun owned(
        setId: String, number: String, total: Int?, quantity: Int = 1, variant: String = "normal", price: Long? = 100,
        setName: String = setId.uppercase(),
    ) = OwnedCard(
        itemId = nextId++, cardId = "$setId-$number", name = "Card $number", setName = setName, setCode = setId.uppercase(),
        displayNumber = "$number/$total", imageUrl = "https://img.invalid/$setId/$number", variantId = variant, variantLabel = null,
        quantity = quantity, condition = CardCondition.NEAR_MINT, purchasePriceCents = null, latestPriceCents = price,
        latestPriceCurrency = price?.let { "EUR" }, dateAdded = 0, setId = setId, number = number, setPrintedTotal = total,
    )

    @Test
    fun `counts different numbers, any version, and keeps numbers above the total apart`() {
        val cards = listOf(
            owned("a", "001", 10), owned("a", "1", 10, variant = "reverse"), // same number, two versions: counts once
            owned("a", "5", 10, quantity = 3), owned("a", "12", 10), owned("a", "TG02", 10, price = null),
            owned("p", "SWSH123", null), owned("p", "SWSH124", null),
        )
        val rows = SetProgress.rows(cards, emptyMap()).associateBy { it.setId }
        val a = rows.getValue("a")
        assertThat(a.owned).isEqualTo(2)
        assertThat(a.extra).isEqualTo(2)
        assertThat(a.percent).isEqualTo(20)
        assertThat(a.complete).isFalse()
        assertThat(a.valueEurCents).isEqualTo(100 + 100 + 300 + 100)
        val promos = rows.getValue("p")
        assertThat(promos.hasTotal).isFalse()
        assertThat(promos.owned).isEqualTo(2)
        assertThat(promos.share).isEqualTo(0f)
    }

    @Test
    fun `complete without the numbers above the total, and percent rounds down`() {
        val full = (1..3).map { owned("c", "$it", 3) }
        assertThat(SetProgress.rows(full, emptyMap()).single().complete).isTrue()
        val almost = (1..196).map { owned("d", "$it", 197) }
        assertThat(SetProgress.rows(almost, emptyMap()).single().percent).isEqualTo(99)
    }

    @Test
    fun `sorts by completeness, name or newest set`() {
        val cards = listOf(owned("x", "1", 10, setName = "Xeno"), owned("y", "1", 2, setName = "Yarrow"), owned("p", "SVP1", null, setName = "Promos"))
        val sets = mapOf(
            "x" to SetEntity("x", "Xeno", 10, 12, 0, releaseDate = "2026-03-14"),
            "y" to SetEntity("y", "Yarrow", 2, 2, 0, releaseDate = "2025-01-01"),
        )
        val rows = SetProgress.rows(cards, sets)
        assertThat(SetProgress.sort(rows, SetSort.COMPLETE).map { it.setId }).containsExactly("y", "x", "p").inOrder()
        assertThat(SetProgress.sort(rows, SetSort.NAME).map { it.setId }).containsExactly("p", "x", "y").inOrder()
        assertThat(SetProgress.sort(rows, SetSort.NEWEST).map { it.setId }).containsExactly("x", "y", "p").inOrder()
    }

    @Test
    fun `labels are padded to the total and starred outside it`() {
        assertThat(SetProgress.label("1", 197)).isEqualTo("001")
        assertThat(SetProgress.label("201", 197)).isEqualTo("201*")
        assertThat(SetProgress.label("TG12", 30)).isEqualTo("TG12*")
        assertThat(SetProgress.label("SWSH123", null)).isEqualTo("SWSH123")
        assertThat(SetProgress.label("7", 1000)).isEqualTo("0007")
    }

    @Test
    fun `the page lists every card of the set, owned ones with their count`() {
        val list = listOf(
            SetCardEntity("a-1", "a", "1", "One", "https://tcgdex.invalid/a/1", 0),
            SetCardEntity("a-2", "a", "2", "Two", null, 1),
            SetCardEntity("a-3", "a", "3", "Three", "https://tcgdex.invalid/a/3", 2),
            SetCardEntity("a-4", "a", "4", "Secret", "https://tcgdex.invalid/a/4", 3),
        )
        val page = SetProgress.page("a", null, list, listOf(owned("a", "1", 3, quantity = 2), owned("a", "4", 3)))
        assertThat(page.tiles.map { it.label to it.owned }).containsExactly("001" to 2, "002" to 0, "003" to 0, "004*" to 1).inOrder()
        assertThat(page.tiles[0].picture).isEqualTo("https://img.invalid/a/1") // yours: your copy's picture
        assertThat(page.tiles[2].picture).isEqualTo("https://tcgdex.invalid/a/3/low.webp")
        assertThat(page.tiles[1].picture).isNull()
        assertThat(page.owned).isEqualTo(1)
        assertThat(page.extraOwned).isEqualTo(1)
        assertThat(page.extraInList).isEqualTo(1)
        assertThat(page.haveCount to page.missingCount).isEqualTo(2 to 2)
        assertThat(page.listKnown).isTrue()
    }

    @Test
    fun `without a list the page shows numbered slots with yours filled in`() {
        val page = SetProgress.page("a", null, emptyList(), listOf(owned("a", "2", 3), owned("a", "9", 3)))
        assertThat(page.tiles.map { Triple(it.label, it.owned, it.cardId) }).containsExactly(
            Triple("001", 0, null), Triple("002", 1, "a-2"), Triple("003", 0, null), Triple("009*", 1, "a-9"),
        ).inOrder()
        assertThat(page.extraInList).isNull()
        assertThat(page.listKnown).isFalse()
    }

    @Test
    fun `a set's own Classic Collection is found by id and name`() {
        fun set(id: String, name: String) = app.slabless.data.db.entity.SetEntity(id, name, 30, 30, listedAt = 0)
        val sets = listOf(set("30th", "30th Celebration"), set("30th-c", "30th Classic Collection"), set("cel25", "Celebrations"), set("cel25cc", "Celebrations Classic Collection"), set("sv01", "Starter"))
        assertThat(SetProgress.classicOf("30th", sets)?.id).isEqualTo("30th-c")
        assertThat(SetProgress.classicOf("cel25", sets)?.id).isEqualTo("cel25cc")
        assertThat(SetProgress.classicOf("sv01", sets)).isNull()
        assertThat(SetProgress.classicOf("30th-c", sets)).isNull()
    }
}

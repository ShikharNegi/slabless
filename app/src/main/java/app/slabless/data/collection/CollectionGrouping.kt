package app.slabless.data.collection

import app.slabless.data.db.entity.CardLanguage

/** How the Collection tab is ordered. Saved in DataStore. */
enum class CollectionSort(val label: String) {
    RECENT("Recently added"),
    VALUE("Value"),
    NAME("Name"),
    SET("Set"),
}

/** All owned copies of one card, e.g. 2× normal near mint + 1× reverse holo played. */
data class CardGroup(
    val cardId: String,
    val name: String,
    val setName: String,
    val setCode: String?,
    val displayNumber: String,
    val imageUrl: String?,
    val entries: List<OwnedCard>,
) {
    val totalQuantity: Int get() = entries.sumOf { it.quantity }

    /** Value in EUR of the copies that have a Cardmarket price. */
    val valueEurCents: Long get() = entries.filter { it.latestPriceCurrency == "EUR" }.sumOf { (it.latestPriceCents ?: 0) * it.quantity }

    /** Languages other than English owned: marked on the tile ("DE"). */
    val otherLanguages: List<CardLanguage> get() = entries.map { it.language }.filter { it != CardLanguage.ENGLISH }.distinct().sorted()

    val hasAnyEurPrice: Boolean get() = entries.any { it.latestPriceCurrency == "EUR" && it.latestPriceCents != null }

    val lastAdded: Long get() = entries.maxOf { it.dateAdded }
}

object CollectionGrouping {

    fun group(cards: List<OwnedCard>, sort: CollectionSort): List<CardGroup> {
        val groups = cards.groupBy { it.cardId }.map { (cardId, entries) ->
            val first = entries.first()
            CardGroup(
                cardId = cardId,
                name = first.name,
                setName = first.setName,
                setCode = first.setCode,
                displayNumber = first.displayNumber,
                imageUrl = first.imageUrl,
                // Inside a card: newest first, so a just-added copy is easy to find.
                entries = entries.sortedWith(compareByDescending<OwnedCard> { it.dateAdded }.thenByDescending { it.itemId }),
            )
        }
        return when (sort) {
            CollectionSort.RECENT -> groups.sortedByDescending { it.lastAdded }
            CollectionSort.VALUE -> groups.sortedWith(compareByDescending<CardGroup> { it.valueEurCents }.thenBy { it.name.lowercase() })
            CollectionSort.NAME -> groups.sortedWith(compareBy<CardGroup> { it.name.lowercase() }.thenBy { it.setName.lowercase() })
            CollectionSort.SET -> groups.sortedWith(
                compareBy<CardGroup> { it.setName.lowercase() }.thenBy { numberSortKey(it.displayNumber) }.thenBy { it.displayNumber },
            )
        }
    }

    /** "TG12/TG30" → 12, "025/165" → 25, so numbers sort numerically within a set. */
    private fun numberSortKey(display: String): Int =
        display.substringBefore('/').filter(Char::isDigit).toIntOrNull() ?: Int.MAX_VALUE
}

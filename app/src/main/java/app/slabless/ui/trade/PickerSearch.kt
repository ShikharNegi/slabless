package app.slabless.ui.trade

import app.slabless.data.collection.OwnedCard
import app.slabless.ui.grades.GradeSearch
import app.slabless.ui.scan.label

/**
 * The trade sheet's "From collection" search (approved mockup, Dec 2026): filters the copies on the phone as you type.
 * Every word typed has to appear in the copy's name, set name or code, number (also without leading zeros, "50"
 * finds 050/128), version, condition or binder; case and accents don't matter (same rules as [GradeSearch]).
 */
object PickerSearch {

    fun filter(cards: List<OwnedCard>, query: String): List<OwnedCard> =
        if (query.isBlank()) cards else cards.filter { GradeSearch.matches(haystack(it), query) }

    private fun haystack(card: OwnedCard): String = GradeSearch.haystack(
        card.name, card.setName, card.setCode, card.displayNumber,
        GradeSearch.numberWithoutZeros(card.displayNumber.substringBefore('/')),
        card.printedName, card.language.takeIf { it.chip != null }?.label, card.variantLabel, card.condition.label, card.binderName ?: "Unsorted",
    )
}

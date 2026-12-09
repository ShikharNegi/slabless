package app.slabless.data.collection

import app.slabless.data.db.entity.BinderEntity

/**
 * The card shown on a binder's tile (approved mockup, Dec 2026): the one the user chose, while it's still in the
 * binder; otherwise ("Automatic") the binder's most valuable card, newest first on a tie. Null for an empty binder.
 */
object BinderCovers {
    fun cover(binder: BinderEntity, cards: List<OwnedCard>): OwnedCard? {
        val inBinder = cards.filter { it.binderId == binder.id }
        binder.coverCardId?.let { chosen -> inBinder.firstOrNull { it.cardId == chosen }?.let { return it } }
        return inBinder.maxWithOrNull(compareBy<OwnedCard> { eurPrice(it) }.thenBy { it.dateAdded })
    }

    /** The automatic choice alone, ignoring what the user chose (shown beside "Automatic" in the picker). */
    fun automatic(binder: BinderEntity, cards: List<OwnedCard>): OwnedCard? = cover(binder.copy(coverCardId = null), cards)

    private fun eurPrice(card: OwnedCard): Long =
        card.latestPriceCents?.takeIf { card.latestPriceCurrency == null || card.latestPriceCurrency == "EUR" } ?: 0L
}

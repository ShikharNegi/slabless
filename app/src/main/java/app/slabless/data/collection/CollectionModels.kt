package app.slabless.data.collection

import app.slabless.data.db.entity.CardCondition

/** Figures for the Home "Collection value" card. Money is in cents of [currency]. */
data class CollectionSummary(
    val totalValueCents: Long,
    val currency: String,
    /** Change versus 7 days ago; null when there is no price history that old yet. */
    val weeklyChangeCents: Long?,
    val cardCount: Int,
    val setCount: Int,
)

/** An owned copy as the UI needs it. */
data class OwnedCard(
    val itemId: Long,
    val cardId: String,
    val name: String,
    val setName: String,
    val setCode: String?,
    /** As printed: "125/197", "TG12/TG30", or just "SWSH123" for promos. */
    val displayNumber: String,
    val imageUrl: String?,
    val quantity: Int,
    val condition: CardCondition,
    val latestPriceCents: Long?,
    val latestPriceCurrency: String?,
    val dateAdded: Long,
)

package app.slabless.data.collection

import app.slabless.data.db.entity.CardCondition
import app.slabless.data.db.entity.CardLanguage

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
    /** "" when no variant was chosen (copies added before variants existed). */
    val variantId: String,
    /** e.g. "Reverse holo"; null when unknown. */
    val variantLabel: String?,
    /** null = Unsorted. */
    val binderId: Long? = null,
    val binderName: String? = null,
    /** Key into BinderColors. */
    val binderColor: String? = null,
    val quantity: Int,
    val condition: CardCondition,
    val purchasePriceCents: Long?,
    /** Price of this copy's variant: Cardmarket EUR if known, else TCGplayer USD. */
    val latestPriceCents: Long?,
    val latestPriceCurrency: String?,
    val dateAdded: Long,
    /** The card's set and its number as stored ("125", "TG12") and the set's printed total, for set progress. */
    val setId: String = "",
    val number: String = "",
    val setPrintedTotal: Int? = null,
    /** The language this copy is printed in, and the card's name in it (null: English, or not known). */
    val language: CardLanguage = CardLanguage.ENGLISH,
    val printedName: String? = null,
)

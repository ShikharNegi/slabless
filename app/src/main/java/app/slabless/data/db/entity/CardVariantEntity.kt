package app.slabless.data.db.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index

/**
 * A printing variant of a card (normal, reverse holo, patterned reverse, stamped…), each
 * with its own prices. Composite primary key: TCGdex's variant id repeats across cards.
 */
@Entity(
    tableName = "card_variants",
    primaryKeys = ["card_id", "variant_id"],
    foreignKeys = [
        ForeignKey(entity = CardEntity::class, parentColumns = ["id"], childColumns = ["card_id"], onDelete = ForeignKey.CASCADE),
    ],
    indices = [Index("card_id")],
)
data class CardVariantEntity(
    @ColumnInfo(name = "card_id") val cardId: String,
    @ColumnInfo(name = "variant_id") val variantId: String,
    /** "normal", "reverse" or "holo". */
    val type: String,
    /** Readable label built from API data, e.g. "Reverse holo · Cosmos pattern". */
    val label: String,
    @ColumnInfo(name = "sort_order") val sortOrder: Int,
    @ColumnInfo(name = "cardmarket_eur_cents") val cardmarketEurCents: Long? = null,
    @ColumnInfo(name = "tcgplayer_usd_cents") val tcgplayerUsdCents: Long? = null,
    @ColumnInfo(name = "prices_updated_at") val pricesUpdatedAt: Long? = null,
    /** Cardmarket 7-/30-day average sale prices (v4). */
    @ColumnInfo(name = "cardmarket_avg7_cents") val cardmarketAvg7Cents: Long? = null,
    @ColumnInfo(name = "cardmarket_avg30_cents") val cardmarketAvg30Cents: Long? = null,
    /** The marketplaces' product numbers, for links to their listings (v20). */
    @ColumnInfo(name = "cardmarket_product_id") val cardmarketProductId: Long? = null,
    @ColumnInfo(name = "tcgplayer_product_id") val tcgplayerProductId: Long? = null,
)

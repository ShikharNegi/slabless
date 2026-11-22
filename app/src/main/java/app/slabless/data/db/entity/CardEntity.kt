package app.slabless.data.db.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * One printing of a card, cached from the TCGdex API. Owned copies live in
 * [CollectionItemEntity] so the same printing can be held in several conditions.
 *
 * Room maps this class to a table much like a JPA @Entity, but the SQL in each DAO is
 * checked when the project compiles.
 */
@Entity(
    tableName = "cards",
    indices = [Index("set_id"), Index("name")],
)
data class CardEntity(
    /** TCGdex id, e.g. "sv03.5-025". */
    @PrimaryKey val id: String,
    val name: String,
    @ColumnInfo(name = "set_id") val setId: String,
    @ColumnInfo(name = "set_name") val setName: String,
    /** Official set abbreviation, e.g. "MEW"; not every set has one. */
    @ColumnInfo(name = "set_code") val setCode: String?,
    /** Collector number as printed (TCGdex `localId`); text because some are like "TG12" or "SV049". */
    val number: String,
    @ColumnInfo(name = "set_printed_total") val setPrintedTotal: Int?,
    val rarity: String?,
    @ColumnInfo(name = "image_small_url") val imageSmallUrl: String?,
    @ColumnInfo(name = "image_large_url") val imageLargeUrl: String?,
    @ColumnInfo(name = "latest_price_cents") val latestPriceCents: Long? = null,
    @ColumnInfo(name = "latest_price_currency") val latestPriceCurrency: String? = null,
    @ColumnInfo(name = "latest_price_source") val latestPriceSource: PriceSource? = null,
    /** Epoch millis of the last successful price refresh; drives the once-a-day rule. */
    @ColumnInfo(name = "price_updated_at") val priceUpdatedAt: Long? = null,
)

/** Catalogue fields only, for refreshing card details without touching price columns. */
data class CardDetails(
    val id: String,
    val name: String,
    @ColumnInfo(name = "set_id") val setId: String,
    @ColumnInfo(name = "set_name") val setName: String,
    @ColumnInfo(name = "set_code") val setCode: String?,
    val number: String,
    @ColumnInfo(name = "set_printed_total") val setPrintedTotal: Int?,
    val rarity: String?,
    @ColumnInfo(name = "image_small_url") val imageSmallUrl: String?,
    @ColumnInfo(name = "image_large_url") val imageLargeUrl: String?,
)

fun CardEntity.details() = CardDetails(
    id, name, setId, setName, setCode, number, setPrintedTotal, rarity, imageSmallUrl, imageLargeUrl,
)

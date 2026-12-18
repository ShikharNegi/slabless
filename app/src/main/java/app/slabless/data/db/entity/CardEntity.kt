package app.slabless.data.db.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import app.slabless.data.cards.OwnCardPictures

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
    /**
     * The user's own picture of the card (a file name under [OwnCardPictures.DIR]), used while TCGdex has none
     * (v15). Not part of [CardDetails], so refreshing a card's details never touches it. "" = the user removed it
     * ([OwnCardPictures.REMOVED]): a pre-grade's picture isn't taken for it again.
     */
    @ColumnInfo(name = "own_picture") val ownPicture: String? = null,
    /**
     * A Classic Collection reprint with no TCGdex picture: its original printing's picture base URL (v21, from
     * [ReprintPictureEntity]). Not part of [CardDetails], so refreshing details keeps it. Shown last, after the user's own.
     */
    @ColumnInfo(name = "stand_in_picture") val standInPicture: String? = null,
) {
    /** The picture for small places (lists, tiles): TCGdex's, else the user's own (see [OwnPictureRef]), else a reprint's original. */
    val smallPicture: String? get() = imageSmallUrl ?: ownPictureFile?.let(OwnPictureRef::of) ?: standInPicture?.let { "$it/low.webp" }

    /** The picture for the card page: TCGdex's large one, else its small one, else the user's own, else the original's. */
    val largePicture: String? get() = imageLargeUrl ?: imageSmallUrl ?: ownPictureFile?.let(OwnPictureRef::of) ?: standInPicture?.let { "$it/high.webp" }

    /** Shows its original printing's picture (a reprint TCGdex has no picture of): named as a reprint. */
    val showsStandIn: Boolean get() = imageSmallUrl == null && imageLargeUrl == null && ownPictureFile == null && standInPicture != null

    /** The name as shown: "(reprint)" added while the original's picture stands in, so the two aren't mistaken. */
    val displayName: String get() = if (showsStandIn && !isJapanese) reprintName(name) else name

    /** From TCGdex's Japanese catalogue (`TcgdexCatalog`): a stand-in picture is the English printing's. */
    val isJapanese: Boolean get() = id.startsWith("ja@")

    /** True while the card shows the user's own picture (TCGdex has none). */
    val showsOwnPicture: Boolean get() = imageSmallUrl == null && imageLargeUrl == null && ownPictureFile != null

    /** The own picture's file name, null when there is none (or it was removed). */
    val ownPictureFile: String? get() = ownPicture?.takeIf { it.isNotEmpty() }
}

/**
 * A card picture's address is a URL from TCGdex or, for the user's own picture, "own-picture:<file name>";
 * `CardPicture` turns the latter into the file under the app's files ([OwnCardPictures.DIR]).
 */
object OwnPictureRef {
    private const val PREFIX = "own-picture:"
    fun of(fileName: String) = PREFIX + fileName
    /** The file name, if [ref] is the user's own picture. */
    fun fileName(ref: String): String? = ref.takeIf { it.startsWith(PREFIX) }?.removePrefix(PREFIX)
}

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

/** "Charizard (reprint)": a reprint shown with its original printing's picture. */
fun reprintName(name: String): String = "$name (reprint)"

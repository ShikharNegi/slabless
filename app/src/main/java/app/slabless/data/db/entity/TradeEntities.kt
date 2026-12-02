package app.slabless.data.db.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.PrimaryKey

/**
 * A copy on the trade sheet's "For trade" list (v17): how many of that row's copies are offered. Removing the copy
 * from the collection takes it off the sheet (CASCADE).
 */
@Entity(
    tableName = "trade_offers",
    foreignKeys = [
        ForeignKey(entity = CollectionItemEntity::class, parentColumns = ["id"], childColumns = ["collection_item_id"], onDelete = ForeignKey.CASCADE),
    ],
)
data class TradeOfferEntity(
    @PrimaryKey @ColumnInfo(name = "collection_item_id") val collectionItemId: Long,
    /** Copies offered, 1..the row's quantity (clamped when shown, as the row may shrink). */
    val quantity: Int,
    @ColumnInfo(name = "added_at") val addedAt: Long,
)

/**
 * A card on the trade sheet's "Looking for" list (v17). Kept with its own name, number and picture (from search or the
 * card page) so a card found online needn't be stored in `cards`; it doubles as a simple wishlist.
 */
@Entity(tableName = "trade_wants", primaryKeys = ["card_id", "variant_id"])
data class TradeWantEntity(
    @ColumnInfo(name = "card_id") val cardId: String,
    /** "" = any version. */
    @ColumnInfo(name = "variant_id") val variantId: String = "",
    @ColumnInfo(name = "variant_label") val variantLabel: String? = null,
    val name: String,
    @ColumnInfo(name = "set_code") val setCode: String?,
    /** As printed: "125/197". */
    val number: String,
    val picture: String?,
    @ColumnInfo(name = "added_at") val addedAt: Long,
)

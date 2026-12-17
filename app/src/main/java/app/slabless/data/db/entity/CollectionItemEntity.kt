package app.slabless.data.db.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/** Card condition on Cardmarket's scale. Room stores enums as their name (TEXT). */
enum class CardCondition { MINT, NEAR_MINT, EXCELLENT, GOOD, LIGHT_PLAYED, PLAYED, POOR }

@Entity(
    tableName = "collection_items",
    foreignKeys = [
        ForeignKey(
            entity = CardEntity::class,
            parentColumns = ["id"],
            childColumns = ["card_id"],
            // A card that is still owned can't be deleted from the cache by accident.
            onDelete = ForeignKey.RESTRICT,
        ),
        ForeignKey(
            entity = BinderEntity::class,
            parentColumns = ["id"],
            childColumns = ["binder_id"],
            // Deleting a binder never deletes cards: they become Unsorted.
            onDelete = ForeignKey.SET_NULL,
        ),
    ],
    indices = [
        Index("card_id"), Index("date_added"), Index("binder_id"),
        Index(value = ["card_id", "variant_id", "condition"]),
    ],
)
data class CollectionItemEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "card_id") val cardId: String,
    /** Printing variant (see `card_variants`); "" = not chosen (copies added before v3). */
    @ColumnInfo(name = "variant_id", defaultValue = "") val variantId: String = "",
    val quantity: Int = 1,
    val condition: CardCondition = CardCondition.NEAR_MINT,
    /** Price paid per copy in minor units (cents). */
    @ColumnInfo(name = "purchase_price_cents") val purchasePriceCents: Long? = null,
    @ColumnInfo(name = "purchase_currency") val purchaseCurrency: String = "EUR",
    /** Epoch millis. */
    @ColumnInfo(name = "date_added") val dateAdded: Long,
    /** null = Unsorted (v5). */
    @ColumnInfo(name = "binder_id") val binderId: Long? = null,
    /** The language this copy is printed in (v22). */
    @ColumnInfo(defaultValue = "ENGLISH") val language: CardLanguage = CardLanguage.ENGLISH,
) {
    init {
        require(quantity >= 1) { "quantity must be at least 1" }
    }
}

package app.slabless.data.db.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/** Cardmarket (EUR, primary) or TCGplayer (USD, secondary), both via TCGdex. */
enum class PriceSource { CARDMARKET, TCGPLAYER }

@Entity(
    tableName = "price_history",
    foreignKeys = [
        ForeignKey(
            entity = CardEntity::class,
            parentColumns = ["id"],
            childColumns = ["card_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    // At most one price per card variant, source and day.
    indices = [Index(value = ["card_id", "variant_id", "source", "recorded_day"], unique = true)],
)
data class PriceHistoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "card_id") val cardId: String,
    /** "" = card-level price (no specific variant), as recorded before v3. */
    @ColumnInfo(name = "variant_id", defaultValue = "") val variantId: String = "",
    val source: PriceSource,
    @ColumnInfo(name = "price_cents") val priceCents: Long,
    val currency: String,
    /** Days since 1970-01-01 (LocalDate.toEpochDay()). */
    @ColumnInfo(name = "recorded_day") val recordedDay: Long,
)

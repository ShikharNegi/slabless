package app.slabless.data.db.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * A Classic Collection reprint TCGdex has no picture for, and the original printing whose picture stands in for it
 * (v21; see [app.slabless.data.cards.ReprintPictures]). The reprint keeps the original's art, so its picture is a fair
 * stand-in; the app says so by calling the card a reprint. [image] null = looked, no original found. Mirrored into
 * `cards.stand_in_picture` and `set_cards.stand_in_picture`, which are what the screens read. Not in backups.
 */
@Entity(tableName = "reprint_pictures")
data class ReprintPictureEntity(
    @PrimaryKey @ColumnInfo(name = "card_id") val cardId: String,
    @ColumnInfo(name = "original_id") val originalId: String?,
    /** The original's TCGdex picture base URL (append "/low.webp" or "/high.webp"). */
    val image: String?,
    @ColumnInfo(name = "checked_at") val checkedAt: Long,
)

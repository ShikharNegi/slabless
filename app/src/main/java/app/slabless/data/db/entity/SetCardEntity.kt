package app.slabless.data.db.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * One card of a set's card list (TCGdex `sets/{id}` → `cards`), saved for the set page (v16): every number, owned or
 * not, so the page can show what's missing. Fetched once per set when its page is first opened, refreshed weekly
 * ([SetEntity.cardsFetchedAt]). Separate from `cards`, which holds the full details of cards the app has looked up.
 */
@Entity(tableName = "set_cards", indices = [Index("set_id")])
data class SetCardEntity(
    /** TCGdex card id, e.g. "sv03.5-025". */
    @PrimaryKey @ColumnInfo(name = "card_id") val cardId: String,
    @ColumnInfo(name = "set_id") val setId: String,
    /** The collector number as printed (TCGdex `localId`): "025", "TG12". */
    @ColumnInfo(name = "local_id") val localId: String,
    val name: String,
    /** TCGdex picture base URL (append "/low.webp"); missing for some sets. */
    val image: String?,
    /** Order in TCGdex's list (by number). */
    val position: Int,
    /** A reprint's stand-in: its original printing's picture base URL ([ReprintPictureEntity], v21). */
    @ColumnInfo(name = "stand_in_picture") val standInPicture: String? = null,
) {
    /** The picture to show: TCGdex's, else the original printing's for a reprint. */
    val picture: String? get() = (image ?: standInPicture)?.let { "$it/low.webp" }

    /** Shown with its original printing's picture (named as a reprint). */
    val showsStandIn: Boolean get() = image == null && standInPicture != null
}

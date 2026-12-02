package app.slabless.data.db.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * A card set from TCGdex's set list. Kept locally so a scanned "125/197" can be narrowed
 * to the few sets with 197 cards without a network round-trip per set.
 */
@Entity(tableName = "sets", indices = [Index("printed_total")])
data class SetEntity(
    @PrimaryKey val id: String,
    val name: String,
    /** The "197" in "125/197" (TCGdex `cardCount.official`). */
    @ColumnInfo(name = "printed_total") val printedTotal: Int?,
    /** Including secret rares (TCGdex `cardCount.total`). */
    @ColumnInfo(name = "total") val total: Int?,
    /** When this row was last seen in the set list (epoch millis). */
    @ColumnInfo(name = "listed_at") val listedAt: Long,
    // The fields below come from the per-set detail call, fetched lazily and kept.
    @ColumnInfo(name = "serie_id") val serieId: String? = null,
    @ColumnInfo(name = "serie_name") val serieName: String? = null,
    /** Official set code, e.g. "MEW". */
    val abbreviation: String? = null,
    @ColumnInfo(name = "release_date") val releaseDate: String? = null,
    @ColumnInfo(name = "details_fetched_at") val detailsFetchedAt: Long? = null,
    /** When the set's card list (`set_cards`, v16) was last fetched; null = never. */
    @ColumnInfo(name = "cards_fetched_at") val cardsFetchedAt: Long? = null,
)

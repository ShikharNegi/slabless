package app.slabless.data.db.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * A named group of copies ("Trade binder"). A copy is in at most one binder; copies with
 * no binder are "Unsorted". Names are unique ignoring case (checked in BinderRepository).
 */
@Entity(tableName = "binders")
data class BinderEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    /** Key into [BinderColors] (e.g. "teal"); stored by name so the palette can be tuned. */
    val color: String,
    @ColumnInfo(name = "sort_order") val sortOrder: Int,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    /**
     * The card shown on the binder's tile (v19, "Choose cover card"); null = automatic, the binder's most valuable
     * card. A card no longer in the binder falls back to automatic too (`BinderCovers`).
     */
    @ColumnInfo(name = "cover_card_id") val coverCardId: String? = null,
)

/**
 * Fixed binder palette, independent of the app theme (a binder keeps its colour when the
 * theme changes). Colours are only ever shown next to the binder's name, with an outline,
 * so they never carry meaning on their own.
 */
object BinderColors {
    val all: List<Pair<String, Int>> = listOf(
        "red" to 0xE5484D, "orange" to 0xF76B15, "amber" to 0xFFB224, "yellow" to 0xF5D90A,
        "lime" to 0x99D52A, "green" to 0x30A46C, "teal" to 0x12A594, "cyan" to 0x05A2C2,
        "blue" to 0x0090FF, "indigo" to 0x3E63DD, "violet" to 0x8E4EC6, "pink" to 0xD6409F,
        "brown" to 0xAD7F58, "gray" to 0x8B8D98,
    )
    const val DEFAULT = "blue"

    fun rgb(key: String): Int = all.firstOrNull { it.first == key }?.second ?: all.first { it.first == DEFAULT }.second

    fun isValid(key: String) = all.any { it.first == key }
}

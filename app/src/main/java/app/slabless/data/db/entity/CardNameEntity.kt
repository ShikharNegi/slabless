package app.slabless.data.db.entity

import androidx.room.ColumnInfo
import androidx.room.Entity

/**
 * A card's name as printed in another language (v22), shown under the English one and found by search.
 * [name] "" = TCGdex doesn't list the card in that language (so it isn't asked again).
 */
@Entity(tableName = "card_names", primaryKeys = ["card_id", "language"])
data class CardNameEntity(
    @ColumnInfo(name = "card_id") val cardId: String,
    val language: CardLanguage,
    val name: String,
)

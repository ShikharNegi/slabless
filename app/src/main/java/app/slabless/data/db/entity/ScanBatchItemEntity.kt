package app.slabless.data.db.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * One card in the scan tray: scanned, not yet added to the collection (v9). Stored in the
 * database rather than in memory so a long batch survives the app being closed.
 *
 * - looked up, one printing: [cardId] set;
 * - looked up, several printings: [candidateIds] set, [cardId] null until the user picks one;
 * - not looked up (offline / card database down): only the reading; goes to Waiting when the
 *   batch is added.
 */
@Entity(
    tableName = "scan_batch",
    foreignKeys = [
        ForeignKey(
            entity = BinderEntity::class,
            parentColumns = ["id"],
            childColumns = ["binder_id"],
            onDelete = ForeignKey.SET_NULL,
        ),
    ],
    indices = [Index("binder_id")],
)
data class ScanBatchItemEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    /** Epoch millis of the first scan; the tray shows the newest first. */
    @ColumnInfo(name = "scanned_at") val scannedAt: Long,
    @ColumnInfo(name = "collector_number") val collectorNumber: String?,
    @ColumnInfo(name = "printed_total") val printedTotal: String?,
    @ColumnInfo(name = "name_guess") val nameGuess: String?,
    /** Comma-separated card ids (cached in `cards`), best first; null = not looked up yet. */
    @ColumnInfo(name = "candidate_ids") val candidateIds: String?,
    /** The chosen printing; null while a version still has to be picked. */
    @ColumnInfo(name = "card_id") val cardId: String?,
    /** null = the card's usual variant. */
    @ColumnInfo(name = "variant_id") val variantId: String? = null,
    val quantity: Int = 1,
    val condition: CardCondition = CardCondition.NEAR_MINT,
    @ColumnInfo(name = "purchase_price_cents") val purchasePriceCents: Long? = null,
    /** null = Unsorted. Set for the whole batch at once. */
    @ColumnInfo(name = "binder_id") val binderId: Long? = null,
    /** The language the card is printed in, as worked out from its text (v22); changed in review. */
    @ColumnInfo(defaultValue = "ENGLISH") val language: CardLanguage = CardLanguage.ENGLISH,
) {
    init {
        require(quantity >= 1) { "quantity must be at least 1" }
    }

    val candidates: List<String> get() = candidateIds?.split(',')?.filter { it.isNotBlank() && it != REST_MARKER }.orEmpty()

    /**
     * When every printing of a name was offered (no number read, nothing else told them apart): how many of
     * [candidates] fit something besides the name (shown first, as the closest); null otherwise.
     */
    val closestCount: Int? get() = candidateIds?.split(',')?.filter { it.isNotBlank() }?.indexOf(REST_MARKER)?.takeIf { it >= 0 }

    companion object {
        /** Separates the closest candidates from the rest of a name's printings in [candidateIds]. */
        const val REST_MARKER = "~"

        /** [candidateIds] for a lookup's cards, with [REST_MARKER] after the first [closest] when given. */
        fun idsOf(ids: List<String>, closest: Int?): String =
            if (closest == null) ids.joinToString(",") else (ids.take(closest) + REST_MARKER + ids.drop(closest)).joinToString(",")
    }
    val lookedUp: Boolean get() = candidateIds != null
    val needsPick: Boolean get() = lookedUp && cardId == null
}

package app.slabless.data.db.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey

enum class PendingScanStatus {
    /** Waiting for the network. */
    PENDING,
    /** Looked up; candidates cached in `cards`, waiting for the user to pick one. */
    READY,
    /** Looked up, but TCGdex had no matching card. */
    NO_MATCH,
}

/** A scan made offline (or while TCGdex was unreachable), resolved later. */
@Entity(tableName = "pending_scans")
data class PendingScanEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    /** e.g. "125", "TG12", "SWSH123"; null if only a name was read. */
    @ColumnInfo(name = "collector_number") val collectorNumber: String?,
    /** e.g. "197", "TG30"; null for promos. */
    @ColumnInfo(name = "printed_total") val printedTotal: String?,
    @ColumnInfo(name = "name_guess") val nameGuess: String?,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    val status: PendingScanStatus = PendingScanStatus.PENDING,
    /** Comma-separated card ids, best match first (status READY). */
    @ColumnInfo(name = "candidate_ids") val candidateIds: String? = null,
    val attempts: Int = 0,
    @ColumnInfo(name = "last_attempt_at") val lastAttemptAt: Long? = null,
    /** The language the card is printed in, worked out when it was scanned (v22). */
    @ColumnInfo(defaultValue = "ENGLISH") val language: CardLanguage = CardLanguage.ENGLISH,
) {
    val candidates: List<String> get() = candidateIds?.split(',')?.filter { it.isNotBlank() }.orEmpty()
}

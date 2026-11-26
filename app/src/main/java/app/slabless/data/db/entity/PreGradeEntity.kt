package app.slabless.data.db.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/** Where a pre-grade's analysis is (v11). Older rows are all [READY]. */
enum class PreGradeStatus {
    /** Measured and estimated. */
    READY,
    /** The detailed check's close-ups are being analysed in the background. */
    ANALYSING,
    /** The background analysis failed 3 times; its videos are kept for 2 days so it can be tried again. */
    FAILED,
}

/**
 * One pre-grade (an estimate, never an official grade). Border widths are whole hundredths
 * of a millimetre (like money in cents: exact, no floating point in the database). The back
 * side is optional. Images live in `filesDir/pregrades/<imageKey>/`; the random key (not the
 * row id) keeps images correct when backups are restored on another phone.
 */
@Entity(
    tableName = "pre_grades",
    foreignKeys = [
        ForeignKey(entity = CardEntity::class, parentColumns = ["id"], childColumns = ["card_id"], onDelete = ForeignKey.SET_NULL),
    ],
    indices = [Index("card_id"), Index("created_at")],
)
data class PreGradeEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "image_key") val imageKey: String,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    /** Linked card (optional). */
    @ColumnInfo(name = "card_id") val cardId: String? = null,
    @ColumnInfo(name = "front_left") val frontLeft: Int?,
    @ColumnInfo(name = "front_right") val frontRight: Int?,
    @ColumnInfo(name = "front_top") val frontTop: Int?,
    @ColumnInfo(name = "front_bottom") val frontBottom: Int?,
    @ColumnInfo(name = "back_left") val backLeft: Int? = null,
    @ColumnInfo(name = "back_right") val backRight: Int? = null,
    @ColumnInfo(name = "back_top") val backTop: Int? = null,
    @ColumnInfo(name = "back_bottom") val backBottom: Int? = null,
    @ColumnInfo(name = "has_back") val hasBack: Boolean = false,
    /** Estimated range (filled in by scoring); whole numbers 1–10. */
    @ColumnInfo(name = "grade_low") val gradeLow: Int? = null,
    @ColumnInfo(name = "grade_high") val gradeHigh: Int? = null,
    /** v7: the most likely whole grade within the range. */
    @ColumnInfo(name = "grade_likely") val gradeLikely: Int? = null,
    /**
     * v7: what the detailed check's close-ups found, as JSON (`StoredCloseUps`): the raw marks,
     * not grades, so the estimate is worked out again when shown (after "Adjust lines", or when
     * the scoring rules change). Null for a quick check.
     */
    @ColumnInfo(name = "close_ups") val closeUps: String? = null,
    /** v8: flaws the user added and marks they dismissed, as JSON (`StoredUserEdits`). */
    @ColumnInfo(name = "user_edits") val userEdits: String? = null,
    /**
     * v10: the outline check of each side ([app.slabless.grading.OutlineCheck]): views whose print
     * lined up, and how many of those agree on where the card's edges are. Few agreeing = the
     * surface has lines that look like a card edge, so that side's centering isn't trusted.
     * Null for older rows, and once the user has checked the lines by hand ("Adjust lines").
     */
    @ColumnInfo(name = "front_outline_views") val frontOutlineViews: Int? = null,
    @ColumnInfo(name = "front_outline_agree") val frontOutlineAgree: Int? = null,
    @ColumnInfo(name = "back_outline_views") val backOutlineViews: Int? = null,
    @ColumnInfo(name = "back_outline_agree") val backOutlineAgree: Int? = null,
    /** v11: background analysis of a detailed check's close-ups. */
    @ColumnInfo(name = "status", defaultValue = "READY") val status: PreGradeStatus = PreGradeStatus.READY,
    /** v11: false until the user has opened a result that finished in the background ("NEW" badge). */
    @ColumnInfo(name = "seen", defaultValue = "1") val seen: Boolean = true,
    /** v11: close-ups analysed so far, of [analysisTotal], while [status] is ANALYSING. */
    @ColumnInfo(name = "analysis_done", defaultValue = "0") val analysisDone: Int = 0,
    @ColumnInfo(name = "analysis_total", defaultValue = "0") val analysisTotal: Int = 0,
    /** v11: when the current analysis attempt started (for "about N min left"). */
    @ColumnInfo(name = "analysis_started_at") val analysisStartedAt: Long? = null,
    /**
     * v12: the surface check's possible marks per side and what it couldn't check, as JSON
     * (`StoredSurface`). Null for older rows: then Surface is graded only from flaws added by hand.
     */
    @ColumnInfo(name = "surface") val surface: String? = null,
)

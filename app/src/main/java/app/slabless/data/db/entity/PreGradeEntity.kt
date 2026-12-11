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
 * How a pre-grade got (or didn't get) its card (v13). Null: no reading was taken (older rows), or the
 * user removed the link.
 */
enum class CardLinkStatus {
    /** The number was read; looking it up waits for the internet. */
    WAITING,
    /** Exactly one card fitted the number read on it: linked straight away. */
    FOUND,
    /** Linked by the user (picked from several, or searched). */
    CHOSEN,
    /** Several cards fit: the user picks one of [PreGradeEntity.linkCandidates]. */
    PICK,
    /** Something was read, but no card fits it. */
    NOT_FOUND,
    /** Nothing could be read on the front (glare, or a card without a number). */
    UNREAD,
    ;

    /** The user has to say which card it is (the result page asks at the top, Grades on the tile). */
    val needsCard: Boolean get() = this == PICK || this == NOT_FOUND || this == UNREAD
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
        // removing the copy keeps the pre-grade, linked to the card only
        ForeignKey(
            entity = CollectionItemEntity::class, parentColumns = ["id"], childColumns = ["collection_item_id"],
            onDelete = ForeignKey.SET_NULL,
        ),
    ],
    indices = [Index("card_id"), Index("created_at"), Index("collection_item_id")],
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
    /** v13: how [cardId] was found ([CardLinkStatus]); null for older rows and after "Remove the link". */
    @ColumnInfo(name = "link_status") val linkStatus: CardLinkStatus? = null,
    /** v13: what was read on the front ("7" and "100" of "7/100", and the name), kept to look it up again. */
    @ColumnInfo(name = "link_number") val linkNumber: String? = null,
    @ColumnInfo(name = "link_total") val linkTotal: String? = null,
    @ColumnInfo(name = "link_name") val linkName: String? = null,
    /** v13: comma-separated card ids to pick from while [linkStatus] is PICK (best first). */
    @ColumnInfo(name = "link_candidates") val linkCandidates: String? = null,
    /**
     * v13: which of the user's copies this is (a `collection_items` row), when they own the card. A copy
     * with a pre-grade keeps its own row: adding or moving copies never merges into it.
     */
    @ColumnInfo(name = "collection_item_id") val collectionItemId: Long? = null,
    /**
     * v14: measured from gallery photos ("Check a photo"), not a video: centering only, one view per side, so
     * corners, edges and surface aren't graded and the estimate is the centering grade alone.
     */
    @ColumnInfo(name = "from_photo", defaultValue = "0") val fromPhoto: Boolean = false,
    /**
     * v18: the front's print layout as recognised in its picture ([app.slabless.grading.ECardLayout]); null = not
     * looked at yet (older rows: looked at when the result is opened). The user's own choice is in [userEdits].
     */
    @ColumnInfo(name = "front_layout") val frontLayout: FrontLayout? = null,
)

/** How a front's borders are printed, as far as centering is concerned. */
enum class FrontLayout {
    /** Equal borders by design: the usual card. */
    STANDARD,
    /** The e-Card era's: wider left (and bottom) borders holding the e-Reader strip. */
    ECARD,
}

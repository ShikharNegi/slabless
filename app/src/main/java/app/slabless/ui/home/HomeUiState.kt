package app.slabless.ui.home

import app.slabless.data.db.dao.PreGradeWithCard
import app.slabless.data.db.entity.PreGradeStatus
import app.slabless.data.grading.frontCenteringGraded
import app.slabless.grading.GradeEstimate
import app.slabless.grading.ReportContent
import app.slabless.ui.grades.ratioText

data class HomeUiState(
    val summary: SummaryUi,
    val recentlyAdded: List<RecentCardUi>,
    val lastPreGrade: PreGradeUi?,
)

data class SummaryUi(
    val totalValueCents: Long,
    val currency: String,
    val weeklyChangeCents: Long?,
    val cardCount: Int,
    val setCount: Int,
    /** Most recent price refresh of an owned card. */
    val pricesUpdatedAt: Long? = null,
    /** The last 30 days of the value line (one value per day); empty or flat until prices go back a day. */
    val valueLine: List<Long> = emptyList(),
)

data class RecentCardUi(
    val id: String,
    val name: String,
    val setCode: String,
    val number: String,
    val imageUrl: String?,
    val priceCents: Long?,
    val currency: String,
    /** Card id for opening its page; null for placeholder data. */
    val cardId: String? = null,
)

/** What Home's "Last pre-grade" card shows: the most recent pre-grade, finished or still being analysed. */
data class PreGradeUi(
    /** Which pre-grade the card opens. */
    val id: Long,
    /** In the ring: "8–9" (always a range, never an official grade), "…" while analysing, "–" without one. */
    val gradeRange: String,
    /** 0..1, how far round the ring is filled (upper bound / 10). */
    val ringFraction: Float,
    /** The small heading next to the ring: "Estimated range", "Analysing close-ups", … */
    val label: String,
    /** The front's centering, e.g. "55/45 L/R · 52/48 T/B"; null if it couldn't be measured. */
    val centering: String?,
    /** The main thing holding the grade back (shown with a warning icon). */
    val flaggedIssue: String? = null,
    /** A plain extra line: progress, or what to do next. */
    val note: String? = null,
    /** Still being analysed or failed: the card opens the progress screen instead of the result. */
    val inProgress: Boolean = false,
    /** Finished in the background and not opened yet ("NEW", as on the Grades tab). */
    val isNew: Boolean = false,
)

/**
 * Turns a stored pre-grade (and its estimate, worked out by [app.slabless.data.grading.estimateOf]) into
 * what the Home card shows. A plain function, so it's tested without a screen or a database.
 */
fun PreGradeWithCard.toHomeUi(estimate: GradeEstimate?): PreGradeUi {
    val p = preGrade
    val centering = p.frontCenteringGraded()?.let { "${ratioText(it.leftRightPercent)} L/R · ${ratioText(it.topBottomPercent)} T/B" }
    return when (p.status) {
        PreGradeStatus.ANALYSING -> PreGradeUi(
            p.id, "…", 0f, "Analysing close-ups", centering,
            note = "${p.analysisDone} of ${p.analysisTotal} close-ups done", inProgress = true,
        )
        PreGradeStatus.FAILED -> PreGradeUi(p.id, "–", 0f, "Couldn't finish", centering, note = "Tap to try again", inProgress = true)
        PreGradeStatus.READY -> if (estimate == null) {
            PreGradeUi(p.id, "–", 0f, "No estimate", centering, note = "Open it to see why", isNew = !p.seen)
        } else {
            PreGradeUi(
                p.id, ReportContent.range(estimate), estimate.high / 10f, if (p.fromPhoto) "Centering from a photo" else "Estimated range", centering,
                // the first reason below 10 is the one holding it back most (they're sorted worst first)
                flaggedIssue = estimate.reasons.firstOrNull { it.grade < 10 }?.text,
                isNew = !p.seen,
            )
        }
    }
}

/**
 * Phase 1 placeholder content. Phases 2–4 replace this with CollectionRepository and
 * grading data; the screen only depends on [HomeUiState], so it won't need to change.
 */
object PlaceholderHomeData {
    val state = HomeUiState(
        summary = SummaryUi(
            totalValueCents = 128_450,
            currency = "EUR",
            weeklyChangeCents = 3_215,
            cardCount = 214,
            setCount = 9,
        ),
        recentlyAdded = listOf(
            RecentCardUi("p1", "Sample Card A", "SMP", "125/197", null, 1_850, "EUR"),
            RecentCardUi("p2", "Sample Card B", "DEM", "064/165", null, 420, "EUR"),
            RecentCardUi("p3", "Sample Card C", "TST", "201/198", null, 7_499, "EUR"),
        ),
        lastPreGrade = PreGradeUi(
            id = 0,
            gradeRange = "8–9",
            ringFraction = 0.9f,
            label = "Estimated range",
            centering = "55/45 L/R · 52/48 T/B",
            flaggedIssue = "Light whitening on the top-left corner",
        ),
    )
}

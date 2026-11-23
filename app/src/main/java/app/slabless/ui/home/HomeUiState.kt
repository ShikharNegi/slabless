package app.slabless.ui.home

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

data class PreGradeUi(
    /** e.g. "8–9": always a range, never an official grade. */
    val gradeRange: String,
    /** 0..1, how far round the ring is filled (upper bound / 10). */
    val ringFraction: Float,
    val centering: String,
    val flaggedIssue: String?,
)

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
            gradeRange = "8–9",
            ringFraction = 0.9f,
            centering = "55/45 L/R · 52/48 T/B",
            flaggedIssue = "Light whitening on the top-left corner",
        ),
    )
}

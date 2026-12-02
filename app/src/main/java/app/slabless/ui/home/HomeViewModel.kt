package app.slabless.ui.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.slabless.data.collection.CollectionRepository
import app.slabless.data.grading.PreGradeRepository
import app.slabless.data.value.ValueHistoryRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn

/**
 * Combines the collection summary, the latest additions and the most recent pre-grade into one
 * screen state. `stateIn(WhileSubscribed)` keeps the database queries running only while Home is
 * visible (plus 5 s, so a rotation doesn't restart them).
 */
@HiltViewModel
class HomeViewModel @Inject constructor(
    collection: CollectionRepository,
    preGrades: PreGradeRepository,
    valueHistory: ValueHistoryRepository,
) : ViewModel() {

    val state: StateFlow<HomeUiState?> = combine(
        collection.observeSummary(),
        collection.observeRecentlyAdded(limit = 3),
        collection.observeLastPriceUpdate(),
        preGrades.observeLatest(),
        valueHistory.observe(days = 30),
    ) { summary, recent, updated, latest, line ->
        HomeUiState(
            summary = SummaryUi(
                totalValueCents = summary.totalValueCents,
                currency = summary.currency,
                weeklyChangeCents = summary.weeklyChangeCents,
                cardCount = summary.cardCount,
                setCount = summary.setCount,
                pricesUpdatedAt = updated,
                valueLine = if (line.hasLine) line.values else emptyList(),
            ),
            recentlyAdded = recent.map {
                RecentCardUi(
                    id = it.itemId.toString(),
                    cardId = it.cardId,
                    name = it.name,
                    setCode = it.setCode.orEmpty(),
                    number = it.displayNumber,
                    imageUrl = it.imageUrl,
                    priceCents = it.latestPriceCents,
                    currency = it.latestPriceCurrency ?: summary.currency,
                )
            },
            lastPreGrade = latest?.let { it.toHomeUi(preGrades.estimate(it.preGrade)) },
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
}

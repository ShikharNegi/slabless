package app.slabless.ui.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.slabless.data.collection.CollectionRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn

/**
 * Combines the collection summary and the latest additions into one screen state.
 * `stateIn(WhileSubscribed)` keeps the database queries running only while Home is visible
 * (plus 5 s, so a rotation doesn't restart them).
 */
@HiltViewModel
class HomeViewModel @Inject constructor(collection: CollectionRepository) : ViewModel() {

    val state: StateFlow<HomeUiState?> = combine(
        collection.observeSummary(),
        collection.observeRecentlyAdded(limit = 3),
        collection.observeLastPriceUpdate(),
    ) { summary, recent, updated ->
        HomeUiState(
            summary = SummaryUi(
                totalValueCents = summary.totalValueCents,
                currency = summary.currency,
                weeklyChangeCents = summary.weeklyChangeCents,
                cardCount = summary.cardCount,
                setCount = summary.setCount,
                pricesUpdatedAt = updated,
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
            lastPreGrade = null, // Pre-grading arrives in Phase 4.
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
}

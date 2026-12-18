package app.slabless.ui.cardpage

import app.slabless.data.trade.TradeRepository
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import android.net.Uri
import app.slabless.data.cards.CardNames
import app.slabless.data.cards.OwnCardPictures
import app.slabless.data.cards.PreparedPicture
import app.slabless.data.collection.CardPageData
import app.slabless.data.collection.CardPageRepository
import app.slabless.data.cards.ReprintPictures
import app.slabless.data.collection.CollectionRepository
import app.slabless.data.collection.RecentlyRemoved
import app.slabless.data.collection.RemovedCopy
import app.slabless.data.db.dao.PreGradeWithCard
import app.slabless.data.db.entity.CardCondition
import app.slabless.data.db.entity.CardLanguage
import app.slabless.data.db.entity.PreGradeEntity
import app.slabless.data.grading.PreGradeRepository
import app.slabless.grading.GradeEstimate
import app.slabless.ui.binders.UNSORTED_LABEL
import app.slabless.ui.home.PreGradeUi
import app.slabless.ui.home.toHomeUi
import java.io.File
import app.slabless.data.prices.PriceRefreshRepository
import app.slabless.data.prices.PriceRefreshRepository.CardFetch
import app.slabless.ui.navigation.CardPageRoute
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * One line in "Your copies". Owned copies have an [itemId]; each variant the user doesn't own
 * yet gets one row with quantity 0 so it can be added with +.
 */
data class CopyRow(
    val itemId: Long?,
    val variantId: String,
    val variantLabel: String,
    val condition: CardCondition?,
    val purchasePriceCents: Long?,
    val quantity: Int,
    val eurCents: Long?,
    val usdCents: Long?,
    val binderId: Long? = null,
    val binderName: String? = null,
    val binderColor: String? = null,
    /** This copy's latest pre-grade: its range ("8–9") and id, shown as a chip that opens it. */
    val preGradeRange: String? = null,
    val preGradeId: Long? = null,
    val language: CardLanguage = CardLanguage.ENGLISH,
)

/** One row of the card page's "Pre-grades" list. */
data class CardPreGrade(
    /** Range, main reason and status, worked out as for Home's "Last pre-grade" card. */
    val summary: PreGradeUi,
    val createdAt: Long,
    /** Detailed check (close-ups) or quick check. */
    val detailed: Boolean,
    /** "Your copy in Trades", "Earlier check of your copy in Trades", "Copy not chosen"; null when you own none. */
    val copy: String?,
    /** An older check of a copy that was pre-graded again since (shown muted). */
    val earlier: Boolean,
    /** Your own photo of the card from this pre-grade. */
    val photo: File?,
    /** Measured from a gallery photo ("Check a photo"), centering only. */
    val fromPhoto: Boolean = false,
)

sealed interface CardPageUiState {
    data object Loading : CardPageUiState
    /** Not stored on the phone and couldn't be fetched. */
    data class Unavailable(val offline: Boolean) : CardPageUiState
    data class Loaded(
        val data: CardPageData,
        val rows: List<CopyRow>,
        val fetch: CardFetch?,
        val preGrades: List<CardPreGrade> = emptyList(),
    ) : CardPageUiState
}

@HiltViewModel
class CardPageViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    pages: CardPageRepository,
    private val collection: CollectionRepository,
    private val refresh: PriceRefreshRepository,
    private val recentlyRemoved: RecentlyRemoved,
    private val preGradeRepository: PreGradeRepository,
    private val pictures: OwnCardPictures,
    private val trades: TradeRepository,
    private val reprintPictures: ReprintPictures,
    private val japanesePictures: app.slabless.data.cards.JapanesePictures,
    private val names: CardNames,
) : ViewModel() {

    private val cardId = savedStateHandle.toRoute<CardPageRoute>().cardId

    /** null while the on-open refresh is running. */
    private val fetch = MutableStateFlow<CardFetch?>(null)

    val state: StateFlow<CardPageUiState> = combine(pages.observe(cardId), fetch, preGradeRepository.observeForCard(cardId)) { data, fetchResult, grades ->
        when {
            data != null -> {
                val list = preGradesOf(data, grades.map { it.preGrade }, preGradeRepository::estimate) { preGradeRepository.sideImage(it, back = false)?.file }
                CardPageUiState.Loaded(data, withPreGrades(buildRows(data), list), fetchResult, list.map { it.second })
            }
            fetchResult == null || fetchResult == CardFetch.UPDATED -> CardPageUiState.Loading
            else -> CardPageUiState.Unavailable(offline = fetchResult == CardFetch.OFFLINE)
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), CardPageUiState.Loading)

    /** Adding the user's own picture of the card (null: nothing open). */
    private val _pictureStep = MutableStateFlow<PictureStep?>(null)
    val pictureStep: StateFlow<PictureStep?> = _pictureStep

    /** On the trade sheet's "Looking for" list. */
    val wanted: StateFlow<Boolean> = trades.observeWanted(cardId).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    fun toggleWant() {
        val card = (state.value as? CardPageUiState.Loaded)?.data?.card ?: return
        viewModelScope.launch { trades.toggleWant(card) }
    }

    fun choosePicture() { discardPrepared(); _pictureStep.value = PictureStep.Choosing }

    fun closePicture() { discardPrepared(); _pictureStep.value = null }

    /** A photo was taken or picked: find the card in it and straighten it. */
    fun photoPicked(uri: Uri) {
        _pictureStep.value = PictureStep.Working
        viewModelScope.launch {
            val prepared = runCatching { pictures.prepare(uri) }.getOrElse { PreparedPicture.Unreadable }
            if (_pictureStep.value != PictureStep.Working) { (prepared as? PreparedPicture.Ready)?.file?.delete(); return@launch }
            _pictureStep.value = when (prepared) {
                is PreparedPicture.Ready -> PictureStep.Ready(prepared.file)
                PreparedPicture.CardNotFound -> PictureStep.CardNotFound
                PreparedPicture.Unreadable -> PictureStep.Unreadable
            }
        }
    }

    fun usePrepared() {
        val file = (_pictureStep.value as? PictureStep.Ready)?.file ?: return
        _pictureStep.value = null
        viewModelScope.launch { pictures.use(cardId, file) }
    }

    fun usePreGradePicture(preGradeId: Long) {
        _pictureStep.value = null
        viewModelScope.launch { pictures.useFromPreGrade(cardId, preGradeId) }
    }

    fun removePicture() {
        _pictureStep.value = null
        viewModelScope.launch { pictures.remove(cardId) }
    }

    private fun discardPrepared() { (_pictureStep.value as? PictureStep.Ready)?.file?.delete() }

    init {
        // Loads the card if it came from search, and refreshes prices older than a day.
        viewModelScope.launch {
            fetch.value = refresh.ensureFresh(cardId)
            // a Classic Collection reprint with no picture: its original's stands in (looked up once)
            reprintPictures.resolveCard(cardId)
            // a Japanese card with no picture: its English printing's
            japanesePictures.resolveCard(cardId)
        }
    }

    fun plus(row: CopyRow) {
        viewModelScope.launch {
            if (row.itemId == null) collection.addOneOfVariant(cardId, row.variantId) else collection.increment(row.itemId)
        }
    }

    fun minus(row: CopyRow) {
        val itemId = row.itemId ?: return
        viewModelScope.launch {
            collection.decrement(itemId)?.let { recentlyRemoved.set(RemovedCopy(it, nameOrCard())) }
        }
    }

    fun save(itemId: Long, variantId: String, quantity: Int, condition: CardCondition, purchasePriceCents: Long?, language: CardLanguage) {
        viewModelScope.launch {
            collection.updateCopy(itemId, variantId, quantity, condition, purchasePriceCents, language)
            names.ensure(cardId, language) // its printed name, for the line under the title and for search
        }
    }

    /** Moves [quantity] copies of a row to another binder (null = Unsorted). */
    fun move(itemId: Long, quantity: Int, binderId: Long?) {
        viewModelScope.launch { collection.moveCopies(itemId, quantity, binderId) }
    }

    fun remove(itemId: Long) {
        viewModelScope.launch {
            collection.removeItem(itemId)?.let { recentlyRemoved.set(RemovedCopy(it, nameOrCard())) }
        }
    }

    private fun nameOrCard(): String = (state.value as? CardPageUiState.Loaded)?.data?.card?.name ?: "card"

    companion object {
        const val NO_VARIANT_LABEL = "Variant not set"

        /**
         * The card's pre-grades, newest first, each with the copy it is (a pre-grade of a copy that was checked
         * again since is "earlier"). Paired with its copy's id, for the chips on "Your copies".
         */
        fun preGradesOf(
            data: CardPageData,
            grades: List<PreGradeEntity>,
            estimate: (PreGradeEntity) -> GradeEstimate?,
            photo: (PreGradeEntity) -> File?,
        ): List<Pair<Long?, CardPreGrade>> {
            val seen = mutableSetOf<Long>()
            return grades.sortedWith(compareByDescending<PreGradeEntity> { it.createdAt }.thenByDescending { it.id }).map { p ->
                val item = p.collectionItemId?.let { id -> data.copies.firstOrNull { it.id == id } }
                val earlier = item != null && !seen.add(item.id)
                val where = item?.let { "your copy in ${data.binder(it.binderId)?.name ?: UNSORTED_LABEL}" }
                val copy = when {
                    where != null && earlier -> "Earlier check of $where"
                    where != null -> where.replaceFirstChar { it.uppercase() }
                    data.totalCopies > 0 -> "Copy not chosen"
                    else -> null
                }
                item?.id to CardPreGrade(
                    PreGradeWithCard(p, data.card).toHomeUi(estimate(p)), p.createdAt, p.closeUps != null, copy, earlier, photo(p),
                    fromPhoto = p.fromPhoto,
                )
            }
        }

        /** Puts each copy's latest pre-grade on its row. */
        fun withPreGrades(rows: List<CopyRow>, grades: List<Pair<Long?, CardPreGrade>>): List<CopyRow> = rows.map { row ->
            val latest = grades.firstOrNull { (item, g) -> item != null && item == row.itemId && !g.earlier }?.second
            if (latest == null) row else row.copy(preGradeRange = latest.summary.gradeRange, preGradeId = latest.summary.id)
        }

        fun buildRows(data: CardPageData): List<CopyRow> {
            val rows = mutableListOf<CopyRow>()
            fun copyRow(copy: app.slabless.data.db.entity.CollectionItemEntity, label: String) = CopyRow(
                itemId = copy.id,
                variantId = copy.variantId,
                variantLabel = label,
                condition = copy.condition,
                purchasePriceCents = copy.purchasePriceCents,
                quantity = copy.quantity,
                eurCents = data.eurPriceOf(copy),
                usdCents = if (copy.variantId.isEmpty()) {
                    data.card.latestPriceCents.takeIf { data.card.latestPriceCurrency == "USD" }
                } else {
                    data.variant(copy.variantId)?.tcgplayerUsdCents
                },
                binderId = copy.binderId,
                binderName = data.binder(copy.binderId)?.name,
                binderColor = data.binder(copy.binderId)?.color,
                language = copy.language,
            )
            data.variants.forEach { v ->
                val owned = data.copies.filter { it.variantId == v.variantId }
                if (owned.isEmpty()) {
                    rows += CopyRow(null, v.variantId, v.label, null, null, 0, v.cardmarketEurCents, v.tcgplayerUsdCents)
                } else {
                    owned.forEach { rows += copyRow(it, v.label) }
                }
            }
            // Copies without a (known) variant, e.g. added before variants existed.
            val known = data.variants.map { it.variantId }.toSet()
            data.copies.filter { it.variantId !in known }.forEach { rows += copyRow(it, NO_VARIANT_LABEL) }
            // Card without any variant data from TCGdex: still allow adding it.
            if (rows.isEmpty()) {
                val c = data.card
                rows += CopyRow(
                    null, "", "Standard", null, null, 0,
                    c.latestPriceCents.takeIf { c.latestPriceCurrency == "EUR" },
                    c.latestPriceCents.takeIf { c.latestPriceCurrency == "USD" },
                )
            }
            return rows
        }
    }
}

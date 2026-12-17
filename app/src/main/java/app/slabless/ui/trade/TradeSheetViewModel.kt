package app.slabless.ui.trade

import android.content.Intent
import android.graphics.Bitmap
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.slabless.data.collection.CollectionRepository
import app.slabless.data.collection.OwnedCard
import app.slabless.data.db.dao.CardDao
import app.slabless.data.db.entity.CardCondition
import app.slabless.data.db.entity.CardEntity
import app.slabless.data.settings.SettingsRepository
import app.slabless.data.trade.TradeLook
import app.slabless.data.trade.TradeRepository
import app.slabless.data.trade.TradeSheet
import app.slabless.ui.components.formatMoney
import app.slabless.ui.scan.label
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.Clock
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class TradeSheetUi(
    val sheet: TradeSheet,
    val look: TradeLook,
    /** Every copy row owned, for "From collection". */
    val owned: List<OwnedCard>,
)

/** The first picture, small, for the editor's preview, and how many pictures the sheet makes. */
data class TradePreview(val picture: Bitmap, val count: Int)

/** Turns the sheet into what's drawn: number with the set code, version and condition, Cardmarket EUR price. */
object TradeFaces {
    fun of(sheet: TradeSheet, look: TradeLook, date: String, wantCards: Map<String, CardEntity>, locale: Locale = Locale.getDefault()): TradePictureContent {
        fun eur(cents: Long?, currency: String?) = cents?.takeIf { currency == "EUR" }?.let { formatMoney(it, "EUR", locale) }
        return TradePictureContent(
            look = look,
            date = date,
            have = sheet.offers.map { (card, quantity) ->
                TradeCardFace(
                    name = card.name,
                    number = listOfNotNull(card.setCode, card.displayNumber).joinToString(" "),
                    // with a version beside it the condition is the short trading code, so the line fits a tile
                    detail = listOfNotNull(card.variantLabel?.let { "$it · ${short(card.condition)}" } ?: card.condition.label, card.language.chip).joinToString(" · "),
                    quantity = quantity,
                    price = eur(card.latestPriceCents, card.latestPriceCurrency),
                    picture = card.imageUrl,
                )
            },
            want = sheet.wants.map { w ->
                val known = wantCards[w.cardId]
                TradeCardFace(
                    name = w.name,
                    number = listOfNotNull(w.setCode, w.number).joinToString(" "),
                    detail = w.variantLabel ?: "Any version",
                    price = known?.let { eur(it.latestPriceCents, it.latestPriceCurrency) },
                    picture = w.picture ?: known?.smallPicture,
                )
            },
        )
    }

    /** The same faces with TCGdex's large pictures instead of the small ones (own pictures are already large). */
    fun withLargePictures(content: TradePictureContent): TradePictureContent {
        fun large(face: TradeCardFace) = face.copy(picture = face.picture?.let(::largePicture))
        return content.copy(have = content.have.map(::large), want = content.want.map(::large))
    }

    /** ".../low.webp" → ".../high.webp" (how `CardCache` builds TCGdex's two sizes); anything else unchanged. */
    fun largePicture(address: String): String =
        if (address.endsWith(SMALL_SUFFIX)) address.removeSuffix(SMALL_SUFFIX) + LARGE_SUFFIX else address

    private const val SMALL_SUFFIX = "/low.webp"
    private const val LARGE_SUFFIX = "/high.webp"

    /** Trading shorthand for conditions: NM, EX, … */
    fun short(c: CardCondition): String = when (c) {
        CardCondition.MINT -> "M"
        CardCondition.NEAR_MINT -> "NM"
        CardCondition.EXCELLENT -> "EX"
        CardCondition.GOOD -> "GD"
        CardCondition.LIGHT_PLAYED -> "LP"
        CardCondition.PLAYED -> "PL"
        CardCondition.POOR -> "PO"
    }

    fun date(clock: Clock, locale: Locale = Locale.getDefault()): String =
        LocalDate.now(clock).format(DateTimeFormatter.ofPattern("d MMM yyyy", locale))
}

@OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
@HiltViewModel
class TradeSheetViewModel @Inject constructor(
    private val trades: TradeRepository,
    private val settings: SettingsRepository,
    collection: CollectionRepository,
    private val cards: CardDao,
    private val sharer: TradeSharer,
    private val clock: Clock,
) : ViewModel() {

    /** Edited here and written through, so typing a title never waits for DataStore. */
    private val look = MutableStateFlow<TradeLook?>(null)

    init {
        viewModelScope.launch { look.value = settings.tradeLook.first() }
    }

    val state: StateFlow<TradeSheetUi?> = combine(trades.observeSheet(), look.filterNotNull(), collection.observeCollection()) { sheet, l, owned ->
        TradeSheetUi(sheet, l, owned)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** Card pictures loaded so far (by address), kept while the screen is open. */
    private val pictures = mutableMapOf<String, Bitmap?>()

    val preview: StateFlow<TradePreview?> = combine(trades.observeSheet(), look.filterNotNull()) { sheet, l -> sheet to l }
        .debounce(200)
        .mapLatest { (sheet, l) -> if (sheet.isEmpty) null else render(sheet, l, all = false).let { (pics, count) -> TradePreview(pics.single(), count) } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private val _sharing = MutableStateFlow(false)
    val sharing: StateFlow<Boolean> = _sharing

    private val _shareIntents = Channel<Intent>(Channel.BUFFERED)
    val shareIntents: Flow<Intent> = _shareIntents.receiveAsFlow()

    fun setLook(new: TradeLook) {
        look.value = new
        viewModelScope.launch { settings.setTradeLook(new) }
    }

    fun setOfferQuantity(itemId: Long, quantity: Int) { viewModelScope.launch { trades.setOfferQuantity(itemId, quantity) } }
    fun removeOffer(itemId: Long) { viewModelScope.launch { trades.removeOffer(itemId) } }
    fun removeWant(cardId: String, variantId: String) { viewModelScope.launch { trades.removeWant(cardId, variantId) } }
    fun addOffers(itemIds: Collection<Long>) { viewModelScope.launch { trades.addOffers(itemIds) } }

    fun share() {
        val l = look.value ?: return
        if (_sharing.value) return
        _sharing.value = true
        viewModelScope.launch {
            try {
                val sheet = trades.observeSheet().first()
                if (sheet.isEmpty) return@launch
                val (bitmaps, _) = render(sheet, l, all = true)
                val uris = sharer.write(bitmaps, l.title)
                bitmaps.forEach { it.recycle() }
                _shareIntents.send(sharer.chooser(uris))
            } finally {
                _sharing.value = false
            }
        }
    }

    /** Renders the pictures ([all]) or the first, scaled down for the preview; returns them and the page count. */
    private suspend fun render(sheet: TradeSheet, l: TradeLook, all: Boolean): Pair<List<Bitmap>, Int> {
        val wantCards = cards.getByIds(sheet.wants.map { it.cardId }).associateBy { it.id }
        var content = TradeFaces.of(sheet, l, TradeFaces.date(clock), wantCards)
        // few cards are drawn large: TCGdex's small pictures (245 px) would look soft there
        if (l.pictures && TradePicture.plan(content, sharer.fonts).wantsLargePictures) content = TradeFaces.withLargePictures(content)
        if (l.pictures) {
            val missing = (content.have + content.want).mapNotNull { it.picture }.filter { it !in pictures }
            if (missing.isNotEmpty()) pictures += sharer.loadPictures(missing)
        }
        return withContext(Dispatchers.Default) {
            val rendered = TradePicture.render(content, sharer.fonts) { pictures[it] }
            if (all) {
                rendered to rendered.size
            } else {
                val first = rendered.first()
                val small = Bitmap.createScaledBitmap(first, PREVIEW_WIDTH, first.height * PREVIEW_WIDTH / first.width, true)
                rendered.forEach { it.recycle() }
                listOf(small) to rendered.size
            }
        }
    }

    private companion object {
        const val PREVIEW_WIDTH = 540
    }
}

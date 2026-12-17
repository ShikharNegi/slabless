package app.slabless.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.slabless.data.batch.BatchEntry
import app.slabless.data.batch.BatchScanOutcome
import app.slabless.data.cards.CardMatch
import app.slabless.data.collection.CardPageData
import app.slabless.data.collection.CollectionGrouping
import app.slabless.data.collection.CollectionSort
import app.slabless.data.collection.OwnedCard
import app.slabless.data.db.entity.CardCondition
import app.slabless.data.db.entity.CardLanguage
import app.slabless.data.db.entity.CardVariantEntity
import app.slabless.data.db.entity.CollectionItemEntity
import app.slabless.data.db.entity.ScanBatchItemEntity
import app.slabless.data.prices.PriceRefreshRepository
import app.slabless.scan.CollectorNumber
import app.slabless.scan.ScanReading
import app.slabless.testing.card
import app.slabless.theme.SlablessTheme
import app.slabless.theme.ThemeCatalogParser
import app.slabless.ui.cardpage.CardPageContent
import app.slabless.ui.cardpage.CardPageViewModel
import app.slabless.ui.collection.CollectionContent
import app.slabless.ui.collection.CollectionUiState
import app.slabless.ui.scan.ReviewActions
import app.slabless.ui.scan.ScanBanner
import app.slabless.ui.scan.ScanContent
import app.slabless.ui.scan.ScanReviewContent
import app.slabless.ui.scan.ScanUiState
import com.github.takahirom.roborazzi.captureRoboImage
import com.google.common.truth.Truth.assertThat
import java.io.File
import java.util.Locale
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Cards in other languages on the scan, review, card page and collection screens (mockup approved Dec 2026). */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp-xxhdpi")
class LanguageScreensTest {

    @get:Rule val compose = createComposeRule()
    private val catalog = ThemeCatalogParser.parse(File("src/main/assets/themes.json").readText())

    @Before fun pinLocale() = Locale.setDefault(Locale.UK)

    private val holo = CardVariantEntity("emc-125", "holo", "holo", "Holo", 0, cardmarketEurCents = 4850)
    private val cinderhorn = card("emc-125", name = "Cinderhorn", number = "125", total = 197)
        .copy(setName = "Ember Crown", setCode = "EMC", rarity = "Rare", imageSmallUrl = null, imageLargeUrl = null)
    private val match = CardMatch(cinderhorn, 4850, null, listOf(holo, holo.copy(variantId = "reverse", label = "Reverse holo", sortOrder = 1)))

    private fun entry(id: Long, language: CardLanguage, names: Map<String, String> = emptyMap()) = BatchEntry(
        ScanBatchItemEntity(
            id = id, scannedAt = id, collectorNumber = "125", printedTotal = "197", nameGuess = null,
            candidateIds = "emc-125", cardId = "emc-125", language = language,
        ),
        listOf(match), names,
    )
    private val german = entry(1, CardLanguage.GERMAN, mapOf("emc-125" to "Glutgeweih"))

    private fun show(dark: Boolean = true, content: @Composable () -> Unit) = compose.setContent {
        SlablessTheme(if (dark) catalog.default.dark!! else catalog.default.light!!) {
            Box(Modifier.fillMaxSize().background(SlablessTheme.colors.background)) { content() }
        }
    }

    @Test
    fun `the scan result marks the language and gives the printed name`() {
        val outcome = BatchScanOutcome.Added(ScanReading(CollectorNumber("125", "197"), "Glutgeweih"), german)
        show {
            ScanContent(
                state = ScanUiState(banner = ScanBanner(1, outcome), entries = listOf(german)),
                hasCameraPermission = true, permissionAsked = true, snackbar = SnackbarHostState(),
                onBack = {}, onRequestPermission = {}, onOpenSettings = {}, onFrame = {}, onShutter = {}, onTypeIt = {},
                onReview = {}, onOpenEntry = {},
                camera = { _, _ -> Box(Modifier.fillMaxSize().background(Color(0xFF55606E))) },
            )
        }
        compose.onNodeWithText("Glutgeweih 125/197", substring = true).assertIsDisplayed()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/language_scan_dark.png")
    }

    @Test
    fun `review names the language and lets it be corrected`() {
        var picked: CardLanguage? = null
        show {
            ScanReviewContent(
                entries = listOf(german, entry(2, CardLanguage.ENGLISH)), snackbar = SnackbarHostState(), onBack = {},
                actions = ReviewActions(onLanguage = { e, l -> if (e.id == 1L) picked = l }),
            )
        }
        compose.onNodeWithText("Glutgeweih · Ember Crown", substring = true).assertIsDisplayed()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/language_review_dark.png")
        compose.onNodeWithText("German").performClick()
        compose.onNodeWithText("Portuguese").performClick()
        assertThat(picked).isEqualTo(CardLanguage.PORTUGUESE)
    }

    @Test
    fun `the card page gives each language its own row and explains the price`() {
        val data = CardPageData(
            cinderhorn, match.variants,
            copies = listOf(
                CollectionItemEntity(id = 1, cardId = "emc-125", variantId = "holo", quantity = 2, dateAdded = 0),
                CollectionItemEntity(id = 2, cardId = "emc-125", variantId = "holo", quantity = 1, dateAdded = 1, language = CardLanguage.GERMAN),
            ),
            history = emptyMap(), printedNames = mapOf(CardLanguage.GERMAN to "Glutgeweih", CardLanguage.FRENCH to "Braisecorne"),
        )
        show(dark = false) {
            CardPageContent(
                data = data, rows = CardPageViewModel.buildRows(data), fetch = PriceRefreshRepository.CardFetch.FRESH,
                onPlus = {}, onMinus = {}, onSave = { _, _, _, _, _, _ -> }, onRemove = {}, onMove = { _, _, _ -> }, now = 0,
            )
        }
        compose.onNodeWithText("German: Glutgeweih").assertIsDisplayed()
        assertThat(compose.onAllNodesWithText("French", substring = true).fetchSemanticsNodes()).isEmpty() // none owned
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/language_card_page_light.png")
        compose.onAllNodes(hasScrollAction()).onFirst().performScrollToNode(hasText("There's one Cardmarket price for all languages, so a German copy may sell for more or less."))
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/language_card_page_rows_light.png")
    }

    @Test
    fun `the collection marks tiles owned in another language, and only those`() {
        fun owned(id: Long, cardId: String, name: String, quantity: Int, language: CardLanguage) = OwnedCard(
            itemId = id, cardId = cardId, name = name, setName = "Ember Crown", setCode = "EMC", displayNumber = "125/197", imageUrl = null,
            variantId = "", variantLabel = "Holo", quantity = quantity, condition = CardCondition.NEAR_MINT, purchasePriceCents = null,
            latestPriceCents = 4850, latestPriceCurrency = "EUR", dateAdded = 0, language = language,
        )
        val cards = listOf(
            owned(1, "a", "Cinderhorn", 2, CardLanguage.ENGLISH), owned(2, "a", "Cinderhorn", 1, CardLanguage.GERMAN),
            owned(3, "b", "Duskclaw", 1, CardLanguage.ENGLISH), owned(4, "c", "Tidewhisker", 1, CardLanguage.FRENCH),
        )
        show {
            CollectionContent(
                CollectionUiState(CollectionGrouping.group(cards, CollectionSort.NAME), emptyList()),
                onScan = {}, onSearch = {}, onOpenPending = {}, onOpenCard = {}, onSort = {}, onRetry = {}, onDiscard = {},
            )
        }
        compose.onNodeWithText("DE").assertIsDisplayed()
        compose.onNodeWithText("FR").assertIsDisplayed()
        assertThat(compose.onAllNodesWithText("EN").fetchSemanticsNodes()).isEmpty()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/language_collection_dark.png")
    }
}

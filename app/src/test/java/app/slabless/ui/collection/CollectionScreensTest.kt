package app.slabless.ui.collection

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.slabless.data.collection.CollectionGrouping
import app.slabless.data.collection.CollectionSort
import app.slabless.data.collection.OwnedCard
import app.slabless.data.db.entity.CardCondition
import app.slabless.data.db.entity.PendingScanEntity
import app.slabless.data.db.entity.PendingScanStatus
import app.slabless.theme.SlablessTheme
import app.slabless.theme.ThemeCatalogParser
import app.slabless.ui.home.HomeContent
import app.slabless.ui.home.HomeUiState
import app.slabless.ui.home.SummaryUi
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

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp-xxhdpi")
class CollectionScreensTest {

    @get:Rule val compose = createComposeRule()
    private val catalog = ThemeCatalogParser.parse(File("src/main/assets/themes.json").readText())

    @Before fun pinLocale() = Locale.setDefault(Locale.UK)

    private val cards = listOf(
        owned(1, "a-1", "Flarebeast ex", "Ember Crown", "OBF", "125/197", 2, CardCondition.NEAR_MINT, 388, "EUR", "Reverse holo"),
        owned(2, "b-1", "Mossling", "Gallery A", "ASR:TG", "TG12/TG30", 1, CardCondition.PLAYED, null, null),
    )
    private val pending = listOf(
        PendingScanEntity(10, "7", "100", "Leafling", 5, PendingScanStatus.READY, "a,b"),
        PendingScanEntity(11, "88", "198", null, 4, PendingScanStatus.PENDING),
        PendingScanEntity(12, null, null, "Blurry", 3, PendingScanStatus.NO_MATCH),
    )

    private fun owned(
        id: Long, cardId: String, name: String, setName: String, setCode: String?, number: String,
        quantity: Int, condition: CardCondition, price: Long?, currency: String?,
        variantLabel: String? = null,
    ) = OwnedCard(
        itemId = id, cardId = cardId, name = name, setName = setName, setCode = setCode, displayNumber = number,
        imageUrl = null, variantId = "", variantLabel = variantLabel, quantity = quantity, condition = condition,
        purchasePriceCents = null, latestPriceCents = price, latestPriceCurrency = currency, dateAdded = 0,
    )

    @Test
    fun `lists waiting scans and owned cards`() {
        val opened = mutableListOf<Long>()
        val retried = mutableListOf<Long>()
        val cards2 = mutableListOf<String>()
        compose.setContent {
            SlablessTheme(catalog.default.light!!) {
                Box(Modifier.background(SlablessTheme.colors.background)) {
                    CollectionContent(
                        CollectionUiState(CollectionGrouping.group(cards, CollectionSort.RECENT), pending),
                        onScan = {}, onSearch = {}, onOpenPending = { opened += it }, onOpenCard = { cards2 += it },
                        onSort = {}, onRetry = { retried += it }, onDiscard = {},
                    )
                }
            }
        }
        compose.onNodeWithText("3 cards ·", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Waiting (3)").assertIsDisplayed()
        compose.onNodeWithText("Found 2 matches · tap to choose").performClick()
        compose.onNodeWithText("Waiting for a connection").assertIsDisplayed()
        compose.onNodeWithText("Try again").performClick()
        compose.onNodeWithText("OBF 125/197").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Reverse holo · Near mint").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Flarebeast ex").performClick()
        compose.onNodeWithText("×2 · €3.88 each").assertIsDisplayed()
        compose.onNodeWithText("Variant not set · Played").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("No price").assertIsDisplayed()
        assertThat(cards2).containsExactly("a-1")
        assertThat(opened).containsExactly(10L)
        assertThat(retried).containsExactly(12L)
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/collection_light.png")
    }

    @Test
    fun `the grid shows each card's picture, name and value, with copies on the picture, and switches back to the list`() {
        val opened = mutableListOf<String>()
        val views = mutableListOf<app.slabless.data.collection.CollectionView>()
        var trades = 0
        compose.setContent {
            SlablessTheme(catalog.default.dark!!) {
                Box(Modifier.background(SlablessTheme.colors.background)) {
                    CollectionContent(
                        CollectionUiState(CollectionGrouping.group(cards, CollectionSort.RECENT), emptyList(), view = app.slabless.data.collection.CollectionView.GRID, tradeCount = 9),
                        onScan = {}, onSearch = {}, onOpenPending = {}, onOpenCard = { opened += it },
                        onSort = {}, onRetry = {}, onDiscard = {}, onView = { views += it }, onOpenTrade = { trades++ },
                    )
                }
            }
        }
        compose.onNodeWithText("Flarebeast ex").assertIsDisplayed()
        compose.onNodeWithText("×2").assertIsDisplayed() // the card owned twice
        compose.onNodeWithText("No price").assertIsDisplayed()
        compose.onNodeWithText("Reverse holo · Near mint").assertDoesNotExist() // copies are on the card page
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/collection_grid_dark.png")
        compose.onNodeWithText("Flarebeast ex").performClick()
        assertThat(opened).containsExactly("a-1")
        compose.onNodeWithContentDescription("Show as a list").performClick()
        assertThat(views).containsExactly(app.slabless.data.collection.CollectionView.LIST)
        // the labelled Trade button, with the count of cards on the sheet
        compose.onNodeWithContentDescription("Trade sheet, 9 cards on it").performClick()
        assertThat(trades).isEqualTo(1)
    }

    @Test
    fun `empty collection offers to scan`() {
        var scans = 0
        compose.setContent {
            SlablessTheme(catalog.byId("tidepool")!!.dark!!) {
                Box(Modifier.background(SlablessTheme.colors.background)) {
                    CollectionContent(
                        CollectionUiState(emptyList(), emptyList()),
                        onScan = { scans++ }, onSearch = {}, onOpenPending = {}, onOpenCard = {}, onSort = {}, onRetry = {}, onDiscard = {},
                    )
                }
            }
        }
        compose.onNodeWithText("Your collection is empty").assertIsDisplayed()
        compose.onNodeWithText("Scan a card").performClick()
        assertThat(scans).isEqualTo(1)
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/collection_empty_tidepool_dark.png")
    }

    @Test
    fun `home for a new user shows the start hint and no pre-grade`() {
        compose.setContent {
            SlablessTheme(catalog.default.light!!) {
                Box(Modifier.background(SlablessTheme.colors.background)) {
                    HomeContent(HomeUiState(SummaryUi(0, "EUR", null, 0, 0), emptyList(), null))
                }
            }
        }
        compose.onNodeWithText("€0.00").assertIsDisplayed()
        compose.onNodeWithText("0 cards · 0 sets").assertIsDisplayed()
        compose.onNodeWithText("Start your collection").assertIsDisplayed()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/home_empty_light.png")
    }
}

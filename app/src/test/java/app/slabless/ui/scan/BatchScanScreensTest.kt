package app.slabless.ui.scan

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.slabless.data.batch.BatchEntry
import app.slabless.data.batch.BatchScanOutcome
import app.slabless.data.cards.CardMatch
import app.slabless.data.db.entity.BinderEntity
import app.slabless.data.db.entity.CardCondition
import app.slabless.data.db.entity.CardVariantEntity
import app.slabless.data.db.entity.ScanBatchItemEntity
import app.slabless.scan.CollectorNumber
import app.slabless.scan.ScanReading
import app.slabless.testing.card
import app.slabless.theme.SlablessTheme
import app.slabless.theme.ThemeCatalogParser
import app.slabless.ui.binders.BinderDropdown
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

/** The batch scan screen (camera + tray), the review screen and the version picker. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp-xxhdpi")
class BatchScanScreensTest {

    @get:Rule val compose = createComposeRule()

    private val catalog = ThemeCatalogParser.parse(File("src/main/assets/themes.json").readText())

    @Before fun pinLocale() = Locale.setDefault(Locale.UK)

    private fun cardMatch(id: String, name: String, set: String, code: String?, number: String, total: Int, eur: Long?, variants: List<CardVariantEntity> = emptyList()) =
        CardMatch(
            card(id, name = name, number = number, total = total).copy(setName = set, setCode = code, imageSmallUrl = null),
            cardmarketEurCents = eur, tcgplayerUsdCents = null, variants = variants,
        )

    private val cardA = cardMatch(
        "a-4", "Card A", "First Set", "ABC", "004", 128, 16,
        variants = listOf(
            CardVariantEntity("a-4", "holo", "holo", "Holo", 0, cardmarketEurCents = 16),
            CardVariantEntity("a-4", "reverse", "reverse", "Reverse holo", 1, cardmarketEurCents = 45),
        ),
    )
    private val cardB = cardMatch("b-88", "Card B", "First Set", "ABC", "088", 128, 16)
    private val cardC1 = cardMatch("c1-125", "Card C", "Set name 1", "ABC", "125", 197, 40)
    private val cardC2 = cardMatch("c2-125", "Card C", "Set name 2", "DEF", "125", 197, 110)
    private val cardC3 = cardMatch("c3-125", "Card C", "Set name 3", "GHI", "125", 197, null)

    private fun entry(id: Long, matches: List<CardMatch>, chosen: CardMatch?, qty: Int = 1, number: String? = null, total: String? = null, name: String? = null) =
        BatchEntry(
            ScanBatchItemEntity(
                id = id, scannedAt = id, collectorNumber = number, printedTotal = total, nameGuess = name,
                candidateIds = if (matches.isEmpty()) null else matches.joinToString(",") { it.card.id },
                cardId = chosen?.card?.id, quantity = qty,
            ),
            matches,
        )

    private val a = entry(1, listOf(cardA), cardA, number = "004", total = "128")
    private val b = entry(2, listOf(cardB), cardB, qty = 2, number = "088", total = "128")
    private val c = entry(3, listOf(cardC1, cardC2, cardC3), null, number = "125", total = "197", name = "Card C")
    private val offline = entry(4, emptyList(), null, number = "TG12")
    private val batch = listOf(a, b, c, offline)

    private var dark by mutableStateOf(true)
    private var scanState by mutableStateOf(ScanUiState())

    @Composable
    private fun FakeCameraPreview() = Box(Modifier.fillMaxSize().background(Color(0xFF55606E)))

    private var shutterTaps = 0
    private var reviewTaps = 0
    private var opened: BatchEntry? = null

    private fun showScan(state: ScanUiState, hasPermission: Boolean = true) {
        scanState = state
        compose.setContent {
            SlablessTheme(if (dark) catalog.default.dark!! else catalog.default.light!!) {
                ScanContent(
                    state = scanState,
                    hasCameraPermission = hasPermission,
                    permissionAsked = true,
                    snackbar = SnackbarHostState(),
                    onBack = {}, onRequestPermission = {}, onOpenSettings = {},
                    onFrame = {}, onShutter = { shutterTaps++ }, onTypeIt = {},
                    onReview = { reviewTaps++ },
                    onOpenEntry = { opened = it },
                    camera = { _, _ -> FakeCameraPreview() },
                )
            }
        }
    }

    private val added = ScanUiState(banner = ScanBanner(1, BatchScanOutcome.Added(ScanReading(CollectorNumber("004", "128"), "Card A"), a)), entries = batch)

    @Test
    fun `the tray shows each card, copies, versions to pick and what's waiting`() {
        showScan(added)
        compose.onNodeWithText("Card A added").assertIsDisplayed()
        compose.onNodeWithText("×2").assertIsDisplayed()
        compose.onNodeWithText("€0.32").assertIsDisplayed() // two copies of Card B
        compose.onNodeWithText("Pick version").assertIsDisplayed()
        compose.onNodeWithText("1 waiting to be looked up (no connection)").assertIsDisplayed()
        compose.onNodeWithText("5 cards").assertIsDisplayed()
        compose.onNodeWithText("Worth about €0.48").assertIsDisplayed()
        compose.onNodeWithText("Pick version").performClick()
        assertThat(opened?.id).isEqualTo(3)
        compose.onNodeWithText("Review").performClick()
        assertThat(reviewTaps).isEqualTo(1)
        // Tapping the picture scans now.
        compose.onNode(SemanticsMatcher("tap to scan") { it.config.getOrNull(SemanticsActions.OnClick)?.label == "Scan now" }).performClick()
        assertThat(shutterTaps).isEqualTo(1)
    }

    @Test
    fun `an empty tray explains itself and review waits`() {
        showScan(ScanUiState())
        compose.onNodeWithText("Cards you scan collect here. Set quantity, condition and binder for all of them at the end.").assertIsDisplayed()
        compose.onNodeWithText("Review").assertIsNotEnabled()
        compose.onNodeWithContentDescription("Turn torch on").performClick()
        compose.onNodeWithContentDescription("Turn torch off").assertIsDisplayed()
    }

    @Test
    fun `not found and offline say so over the camera`() {
        val reading = ScanReading(CollectorNumber("125", "197"), null)
        showScan(ScanUiState(banner = ScanBanner(1, BatchScanOutcome.NotFound(reading))))
        compose.onNodeWithText("Nothing matched 125/197").assertIsDisplayed()
        scanState = ScanUiState(banner = ScanBanner(2, BatchScanOutcome.Waiting(reading, offline = true)), entries = listOf(offline))
        compose.onNodeWithText("Saved 125/197").assertIsDisplayed()
        compose.onNodeWithText(" · you're offline").assertIsDisplayed()
    }

    @Test
    fun `missing permission shows in place of the camera`() {
        showScan(ScanUiState(), hasPermission = false)
        compose.onNodeWithText("Camera access needed").assertIsDisplayed()
        compose.onNodeWithText("Open app settings").assertIsDisplayed()
    }

    @Test
    fun `screenshots of the scan tray`() {
        dark = true
        showScan(added.copy(banner = ScanBanner(1, BatchScanOutcome.AddedAgain(ScanReading(null, null), b)), entries = listOf(b, a, c, offline)))
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/scan_batch_dark.png")
        dark = false
        scanState = ScanUiState()
        compose.waitForIdle()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/scan_batch_empty_light.png")
    }

    private var picked: String? = null

    @Test
    fun `pick version lists the printings and passes the chosen one`() {
        compose.setContent {
            SlablessTheme(catalog.default.dark!!) {
                Surface(color = SlablessTheme.colors.surface) { PickVersionContent(c, onPick = { picked = it }, onSearch = {}, onRemove = {}) }
            }
        }
        compose.onNodeWithText("Which Card C is it?").assertIsDisplayed()
        compose.onNodeWithText("Code DEF · Common").assertIsDisplayed()
        compose.onNodeWithText("No price").assertIsDisplayed()
        compose.onNode(hasText("Set name 1") and isSelectable()).assertIsSelected()
        compose.onNodeWithText("Set name 2").performClick()
        compose.onNodeWithText("Use this version").performClick()
        assertThat(picked).isEqualTo("c2-125")
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/scan_pick_version_dark.png")
    }

    private val calls = mutableListOf<String>()
    private val actions = ReviewActions(
        onVariant = { e, v -> calls += "variant ${e.id} $v" },
        onCondition = { e, c -> calls += "condition ${e.id} $c" },
        onQuantity = { e, q -> calls += "quantity ${e.id} $q" },
        onPrice = { e, p -> calls += "price ${e.id} $p" },
        onConditionForAll = { calls += "all $it" },
        onBinderForAll = { calls += "binder $it" },
        onSplit = { calls += "split ${it.id}" },
        onPick = { calls += "pick ${it.id}" },
        onRemove = { calls += "remove ${it.id}" },
        onAddAll = { calls += "add" },
    )
    private val binders = listOf(BinderEntity(id = 4, name = "Trade", color = "teal", sortOrder = 0, createdAt = 0))

    private fun showReview(entries: List<BatchEntry>) {
        compose.setContent {
            SlablessTheme(if (dark) catalog.default.dark!! else catalog.default.light!!) {
                ScanReviewContent(
                    entries = entries,
                    snackbar = SnackbarHostState(),
                    onBack = {},
                    actions = actions,
                    binderSlot = { selected, onSelect -> BinderDropdown(binders, selected, onSelect, onNewBinder = {}) },
                )
            }
        }
    }

    @Test
    fun `review sets details per card and for all, then adds`() {
        dark = false
        showReview(batch)
        compose.onNodeWithText("Review 5 cards").assertIsDisplayed()
        compose.onNodeWithText("Condition: Near mint").performClick()
        compose.onNodeWithText("Excellent").performClick()
        compose.onNodeWithText("Binder: Unsorted").performClick()
        compose.onNodeWithText("Trade").performClick()

        compose.onNodeWithContentDescription("Variant of Card A: Holo").performClick()
        compose.onNodeWithText("Reverse holo · €0.45").performClick()
        compose.onNodeWithContentDescription("More copies of Card A").performClick()
        compose.onNodeWithContentDescription("Remove Card A from batch").performClick()
        compose.onNode(hasScrollAction()).performScrollToNode(hasContentDescription("Fewer copies of Card B"))
        compose.onNodeWithContentDescription("Fewer copies of Card B").performClick()
        compose.onNodeWithText("Different version, condition or language? Split one off").performClick()
        compose.onNode(hasScrollAction()).performScrollToNode(hasText("Pick which one"))
        compose.onNodeWithText("Pick which one").performClick()
        assertThat(calls).containsExactly(
            "all EXCELLENT", "binder 4", "variant 1 reverse", "quantity 1 2", "quantity 1 0", "quantity 2 1", "split 2", "pick 3",
        ).inOrder()

        compose.onNodeWithText("Card C still needs a version. Add now and it waits under Collection → Waiting.").assertIsDisplayed()
        compose.onNodeWithText("Add 3 cards · 2 to Waiting").assertIsEnabled()
        // A price that can't be read holds the batch back until it's fixed.
        compose.onNode(hasScrollAction()).performScrollToNode(hasContentDescription("Price paid per copy of Card A"))
        compose.onNodeWithContentDescription("Price paid per copy of Card A").performTextInput("abc")
        compose.onNodeWithText("Add 3 cards · 2 to Waiting").assertIsNotEnabled()
    }

    @Test
    fun `price paid is passed on as cents`() {
        showReview(listOf(a))
        compose.onNodeWithContentDescription("Price paid per copy of Card A").performTextInput("4,50")
        assertThat(calls.last()).isEqualTo("price 1 450")
        compose.onNodeWithText("Add 1 card").performClick()
        assertThat(calls.last()).isEqualTo("add")
    }

    @Test
    fun `an empty batch offers scanning`() {
        showReview(emptyList())
        compose.onNodeWithText("The batch is empty").assertIsDisplayed()
        compose.onNodeWithText("Scan cards").assertIsDisplayed()
    }

    @Test
    fun `screenshots of review`() {
        dark = false
        showReview(batch)
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/scan_review_light.png")
    }

    @Test
    fun `screenshot of review, dark, scrolled to the end`() {
        dark = true
        showReview(batch)
        compose.onNode(hasScrollAction()).performScrollToNode(hasText("Pick which one"))
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/scan_review_dark.png")
    }
}

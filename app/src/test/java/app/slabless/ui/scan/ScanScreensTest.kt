package app.slabless.ui.scan

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.slabless.data.cards.CardMatch
import app.slabless.data.db.entity.CardCondition
import app.slabless.data.db.entity.CardVariantEntity
import app.slabless.scan.CollectorNumber
import app.slabless.scan.ScanReading
import app.slabless.theme.SlablessTheme
import app.slabless.theme.ThemeCatalogParser
import app.slabless.testing.card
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
class ScanScreensTest {

    @get:Rule val compose = createComposeRule()

    private val catalog = ThemeCatalogParser.parse(File("src/main/assets/themes.json").readText())
    private val reading = ScanReading(CollectorNumber("125", "197"), "Flarebeast ex")
    private val matches = listOf(
        CardMatch(card("sv03-125", name = "Flarebeast ex", number = "125", total = 197).copy(setName = "Ember Crown", setCode = "OBF", rarity = "Double rare", imageSmallUrl = null), 388, 469),
        CardMatch(card("x-125", name = "Flarebeast", number = "125", total = 197).copy(setName = "Old Set", setCode = null, rarity = "Rare", imageSmallUrl = null), null, 120),
    )

    private var added: Triple<Int, CardCondition, Long?>? = null
    private var addedVariant: String? = null
    private var manual: Pair<String, String>? = null

    @Before fun pinLocale() = Locale.setDefault(Locale.UK)

    // Compose allows one setContent per test, so screenshots swap state through these instead.
    private var current by mutableStateOf<ScanUiState>(ScanUiState.Scanning)
    private var darkMode by mutableStateOf(false)

    private fun show(
        state: ScanUiState,
        hasPermission: Boolean = true,
        asked: Boolean = false,
        dark: Boolean = false,
        onAddCard: (String) -> Unit = {},
    ) {
        current = state
        darkMode = dark
        compose.setContent {
            val state = current
            val dark = darkMode
            val palette = if (dark) catalog.default.dark!! else catalog.default.light!!
            SlablessTheme(palette) {
                ScanContent(
                    state = state,
                    hasCameraPermission = hasPermission,
                    permissionAsked = asked,
                    snackbar = SnackbarHostState(),
                    onBack = {}, onRequestPermission = {}, onOpenSettings = {},
                    onFrame = {}, onShutter = {},
                    onManualEntry = { n, name -> manual = n to name },
                    onAdd = { m, v, q, c, p -> onAddCard(m.card.id); addedVariant = v; added = Triple(q, c, p) },
                    onRescan = {},
                    camera = { _, _ -> FakeCameraPreview() },
                )
            }
        }
    }

    @Composable
    private fun FakeCameraPreview() = Box(Modifier.fillMaxSize().background(Color(0xFF55606E)))

    @Test
    fun `matches show card details with the best one preselected`() {
        show(ScanUiState.Matches(reading, matches))
        compose.onNodeWithText("Which card is it?").assertIsDisplayed()
        compose.onNodeWithText("Scanned: 125/197 · Flarebeast ex").assertIsDisplayed()
        compose.onNodeWithText("Ember Crown · OBF").assertIsDisplayed()
        compose.onNodeWithText("125/197 · Double rare").assertIsDisplayed()
        compose.onNodeWithText("€3.88 · Cardmarket").assertIsDisplayed()
        compose.onNodeWithText("US$1.20 · TCGplayer").assertIsDisplayed()
        compose.onNode(hasText("Flarebeast ex") and isSelectable()).assertIsSelected()
        compose.onNode(hasText("Flarebeast") and isSelectable()).assertIsNotSelected()
        compose.onNodeWithText("Add to collection").assertIsDisplayed().assertIsEnabled()
    }

    @Test
    fun `details are entered on the same screen and passed to add`() {
        var addedId: String? = null
        show(ScanUiState.Matches(reading, matches), onAddCard = { addedId = it })
        compose.onNodeWithText("Flarebeast").performClick() // choose the second match
        compose.onNodeWithContentDescription("Increase quantity").performScrollTo().performClick()
        compose.onNodeWithText("Condition: Near mint").performScrollTo().performClick()
        compose.onNodeWithText("Excellent").performClick()
        compose.onNodeWithText("Price paid per card (€, optional)").performScrollTo().performTextInput("abc")
        compose.onNodeWithText("Enter an amount like 4.50").assertIsDisplayed()
        compose.onNodeWithText("Add 2 to collection").assertIsNotEnabled()
        compose.onNodeWithText("abc").performTextReplacement("4,50")
        compose.onNodeWithText("Add 2 to collection").performClick()
        assertThat(addedId).isEqualTo("x-125")
        assertThat(added).isEqualTo(Triple(2, CardCondition.EXCELLENT, 450L))
    }

    private val withVariants = matches[0].copy(
        variants = listOf(
            CardVariantEntity("sv03-125", "n", "normal", "Normal", 0, 3, 6),
            CardVariantEntity("sv03-125", "r", "reverse", "Reverse holo", 2, 8, 12),
            CardVariantEntity("sv03-125", "sb", "reverse", "Reverse holo · Starburst pattern", 12, 190, 97),
        ),
    )

    @Test
    fun `variants are listed with their prices and the chosen one is added`() {
        show(ScanUiState.Matches(reading, listOf(withVariants)))
        compose.onNodeWithText("Variant").performScrollTo().assertIsDisplayed()
        compose.onNode(hasText("Normal") and isSelectable()).assertIsSelected()
        compose.onNodeWithText("€1.90").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Reverse holo · Starburst pattern").performScrollTo().performClick()
        compose.onNode(hasText("Reverse holo · Starburst pattern") and isSelectable()).assertIsSelected()
        compose.onNodeWithText("Add to collection").performClick()
        assertThat(addedVariant).isEqualTo("sb")
    }

    @Test
    fun `cards with one variant show no variant choice`() {
        show(ScanUiState.Matches(reading, matches.take(1)))
        compose.onNodeWithText("Variant").assertDoesNotExist()
    }

    @Test
    fun `screenshot of variant choice`() {
        show(ScanUiState.Matches(reading, listOf(withVariants)))
        compose.onNodeWithText("Reverse holo · Starburst pattern").performScrollTo().performClick()
        compose.waitForIdle()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/scan_variants_light.png")
    }

    @Test
    fun `saved for later explains what happens next`() {
        show(ScanUiState.SavedForLater(reading, offline = true))
        compose.onNodeWithText("Saved for later").assertIsDisplayed()
        compose.onNodeWithText("Scan next card").assertIsDisplayed()
    }

    @Test
    fun `missing permission offers alternatives`() {
        show(ScanUiState.Scanning, hasPermission = false, asked = true)
        compose.onNodeWithText("Camera access needed").assertIsDisplayed()
        compose.onNodeWithText("Open app settings").assertIsDisplayed()
        compose.onNodeWithText("Type the number instead").performClick()
        compose.onNodeWithText("Card number").performTextInput("TG12/TG30")
        compose.onNodeWithText("Search").performClick()
        assertThat(manual).isEqualTo("TG12/TG30" to "")
    }

    @Test
    fun `camera stage shows guidance and controls`() {
        show(ScanUiState.Scanning)
        compose.onNodeWithContentDescription("Scan now").assertIsDisplayed()
        compose.onNodeWithContentDescription("Turn torch on").performClick()
        compose.onNodeWithContentDescription("Turn torch off").assertIsDisplayed()
        compose.onNodeWithContentDescription("Type card number").assertIsDisplayed()
    }

    @Test
    fun `screenshots of scan states`() {
        show(ScanUiState.Scanning, dark = true)
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/scan_camera_dark.png")
        current = ScanUiState.Matches(reading, matches); darkMode = false
        compose.waitForIdle()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/scan_matches_light.png")
        current = ScanUiState.SavedForLater(reading, offline = true); darkMode = true
        compose.waitForIdle()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/scan_saved_dark.png")
    }

    @Test
    fun `screenshot of single match`() {
        show(ScanUiState.Matches(reading, matches.take(1)), dark = true)
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/scan_single_match_dark.png")
    }
}

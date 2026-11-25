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
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.performScrollToNode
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

/** The match picker, used for scans resolved later (Collection → Waiting). */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp-xxhdpi")
class MatchPickerTest {

    @get:Rule val compose = createComposeRule()

    private val catalog = ThemeCatalogParser.parse(File("src/main/assets/themes.json").readText())
    private val reading = ScanReading(CollectorNumber("125", "197"), "Flarebeast ex")
    private val matches = listOf(
        CardMatch(card("sv03-125", name = "Flarebeast ex", number = "125", total = 197).copy(setName = "Ember Crown", setCode = "OBF", rarity = "Double rare", imageSmallUrl = null), 388, 469),
        CardMatch(card("x-125", name = "Flarebeast", number = "125", total = 197).copy(setName = "Old Set", setCode = null, rarity = "Rare", imageSmallUrl = null), null, 120),
    )

    private var added: Triple<Int, CardCondition, Long?>? = null
    private var addedVariant: String? = null
    private var addedBinder: Long? = -1
    private val testBinders = listOf(
        app.slabless.data.db.entity.BinderEntity(id = 4, name = "Trade", color = "teal", sortOrder = 0, createdAt = 0),
    )

    @Before fun pinLocale() = Locale.setDefault(Locale.UK)

    private var darkMode by mutableStateOf(false)

    /** The match picker (still used for scans resolved later, under Collection → Waiting). */
    private fun showPicker(matches: List<CardMatch>, onAddCard: (String) -> Unit = {}) {
        compose.setContent {
            SlablessTheme(if (darkMode) catalog.default.dark!! else catalog.default.light!!) {
                MatchPicker(
                    title = if (matches.size == 1) "Is this your card?" else "Which card is it?",
                    subtitle = "Scanned: 125/197 · Flarebeast ex",
                    matches = matches,
                    onAdd = { m, v, q, c, p, b -> onAddCard(m.card.id); addedVariant = v; added = Triple(q, c, p); addedBinder = b },
                    binderSlot = { selected, onSelect ->
                        app.slabless.ui.binders.BinderDropdown(testBinders, selected, onSelect, onNewBinder = {})
                    },
                )
            }
        }
    }

    @Test
    fun `matches show card details with the best one preselected`() {
        showPicker(matches)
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
        showPicker(matches, onAddCard = { addedId = it })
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
        showPicker(listOf(withVariants))
        compose.onNodeWithText("Variant").performScrollTo().assertIsDisplayed()
        compose.onNode(hasText("Normal") and isSelectable()).assertIsSelected()
        compose.onNodeWithText("€1.90").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Reverse holo · Starburst pattern").performScrollTo().performClick()
        compose.onNode(hasText("Reverse holo · Starburst pattern") and isSelectable()).assertIsSelected()
        compose.onNodeWithText("Add to collection").performClick()
        assertThat(addedVariant).isEqualTo("sb")
    }

    @Test
    fun `binder defaults to Unsorted and can be chosen from the drop-down`() {
        showPicker(matches.take(1))
        compose.onNode(hasScrollAction()).performScrollToNode(hasText("Binder: Unsorted"))
        compose.onNodeWithText("Binder: Unsorted").performClick()
        compose.onNodeWithText("Trade").performClick()
        compose.onNodeWithText("Binder: Trade").assertIsDisplayed()
        compose.onNodeWithText("Add to collection").performClick()
        assertThat(addedBinder).isEqualTo(4L)
    }

    @Test
    fun `cards with one variant show no variant choice`() {
        showPicker(matches.take(1))
        compose.onNodeWithText("Variant").assertDoesNotExist()
    }

    @Test
    fun `screenshot of variant choice`() {
        showPicker(listOf(withVariants))
        compose.onNodeWithText("Reverse holo · Starburst pattern").performScrollTo().performClick()
        compose.waitForIdle()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/scan_variants_light.png")
    }

    @Test
    fun `screenshot of single match`() {
        darkMode = true
        showPicker(matches.take(1))
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/scan_single_match_dark.png")
    }
}

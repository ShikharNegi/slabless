package app.slabless.ui.sets

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.slabless.data.collection.OwnedCard
import app.slabless.data.db.entity.CardCondition
import app.slabless.data.db.entity.SetCardEntity
import app.slabless.data.db.entity.SetEntity
import app.slabless.data.sets.SetProgress
import app.slabless.data.sets.SetProgressRepository
import app.slabless.data.sets.SetProgressRow
import app.slabless.data.value.ValueMove
import app.slabless.data.value.ValueSeries
import app.slabless.theme.SlablessTheme
import app.slabless.theme.ThemeCatalogParser
import app.slabless.ui.home.HomeContent
import app.slabless.ui.home.PlaceholderHomeData
import app.slabless.ui.value.ValueContent
import app.slabless.ui.value.ValuePeriod
import app.slabless.ui.value.ValueUi
import com.github.takahirom.roborazzi.captureRoboImage
import com.google.common.truth.Truth.assertThat
import java.io.File
import java.util.Locale
import kotlin.math.sin
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Set progress and collection value screens (Classic dark, as in the mockups); PNGs in build/outputs/roborazzi/. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w390dp-h844dp-xxhdpi")
class SetAndValueScreensTest {

    @get:Rule val compose = createComposeRule()
    private val dark = ThemeCatalogParser.parse(File("src/main/assets/themes.json").readText()).default.dark!!

    @Before fun pinLocale() = Locale.setDefault(Locale.UK)

    private fun show(content: @androidx.compose.runtime.Composable () -> Unit) = compose.setContent {
        SlablessTheme(dark) { Box(Modifier.background(SlablessTheme.colors.background)) { content() } }
    }

    private fun owned(number: String, quantity: Int = 1) = OwnedCard(
        itemId = number.hashCode().toLong(), cardId = "emc-$number", name = "Card $number", setName = "Ember Crown", setCode = "EMC",
        displayNumber = "$number/12", imageUrl = null, variantId = "", variantLabel = null, quantity = quantity,
        condition = CardCondition.NEAR_MINT, purchasePriceCents = null, latestPriceCents = 250, latestPriceCurrency = "EUR",
        dateAdded = 0, setId = "emc", number = number, setPrintedTotal = 12,
    )

    @Test
    fun `set rows show count, percent and numbers above the total`() {
        val rows = listOf(
            SetProgressRow("vdp", "Verdant Path", "VDP", 98, 98, 0, 21_430, null),
            SetProgressRow("emc", "Ember Crown", "EMC", 197, 34, 2, 18_240, null),
            SetProgressRow("pr", "Promos", null, null, 6, 0, 2_380, null),
        )
        var opened: String? = null
        show { Column { rows.forEach { r -> SetProgressRowItem(r) { opened = r.setId } } } }
        compose.onNodeWithContentDescription("Verdant Path, 98 of 98, Complete, worth €214.30").assertIsDisplayed()
        compose.onNodeWithContentDescription("Ember Crown, 34 of 197, 17%, +2 above 197, worth €182.40").performClick()
        assertThat(opened).isEqualTo("emc")
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/sets_rows.png")
    }

    @Test
    fun `set page shows progress and every card`() {
        val list = (1..14).map { SetCardEntity("emc-$it", "emc", "$it", "Card $it", null, it) }
        val page = SetProgress.page(
            "emc", SetEntity("emc", "Ember Crown", 12, 14, 0, serieName = "Series 9", releaseDate = "2026-03-14"), list,
            listOf(owned("1"), owned("3", quantity = 2), owned("4"), owned("13")),
        )
        show { SetPageContent(page, SetProgressRepository.ListLoad.FRESH, onBack = {}, onOpenCard = {}) }
        compose.onNodeWithText("Ember Crown").assertIsDisplayed()
        compose.onNodeWithText("25% · 9 to go, plus 1 of the 2 numbered above 12 (shown with *)").assertIsDisplayed()
        compose.onNodeWithText("Missing 10").performClick()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/sets_page.png")
    }

    private val series = run {
        val values = (0..30).map { d -> 220_000L + d * 400 + (2_600 * sin(d / 4.0)).toLong() }
        ValueSeries(
            fromDay = 20_000, toDay = 20_030, values = values, trackedSince = 19_950,
            moves = listOf(
                ValueMove("a", "Duskclaw", "NLT", "201/198", "Holo", null, 1, 1_420, 12_400),
                ValueMove("b", "Tidewhisker", "TDE", "031/165", "Reverse holo", null, 2, -260, 2_580),
            ),
        )
    }

    @Test
    fun `value page shows the change, the line and the biggest moves`() {
        show { ValueContent(ValueUi(ValuePeriod.D30, series), onBack = {}, onOpenCard = {}, onPeriod = {}) }
        compose.onNodeWithText("Biggest moves").assertIsDisplayed()
        compose.onNodeWithText(formatChange()).assertIsDisplayed()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/value_page.png")
    }

    private fun formatChange() = app.slabless.ui.value.changeText(series, ValuePeriod.D30)

    @Test
    fun `home value card draws the 30-day line`() {
        val state = PlaceholderHomeData.state.let { it.copy(summary = it.summary.copy(valueLine = series.values)) }
        var opened = false
        show { HomeContent(state, onOpenValue = { opened = true }) }
        compose.onNodeWithText("30 days ago").assertIsDisplayed()
        compose.onNodeWithText("Collection value").performClick()
        assertThat(opened).isTrue()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/value_home.png")
    }
}

package app.slabless.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onRoot
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.slabless.theme.Appearance
import app.slabless.theme.SlablessTheme
import app.slabless.theme.ThemeCatalogParser
import app.slabless.theme.ThemePalette
import app.slabless.ui.home.HomeContent
import app.slabless.ui.home.PlaceholderHomeData
import app.slabless.ui.settings.SettingsContent
import app.slabless.ui.settings.SettingsUiState
import app.slabless.ui.settings.ThemeOption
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
class ScreensTest {

    @get:Rule val compose = createComposeRule()

    private val catalog = ThemeCatalogParser.parse(File("src/main/assets/themes.json").readText())

    @Before fun pinLocale() = Locale.setDefault(Locale.UK)

    private fun setThemed(palette: ThemePalette, content: @androidx.compose.runtime.Composable () -> Unit) {
        compose.setContent {
            SlablessTheme(palette) {
                Box(Modifier.background(SlablessTheme.colors.background)) { content() }
            }
        }
    }

    @Test
    fun `home shows value card, actions and recent cards`() {
        setThemed(catalog.default.light!!) { HomeContent(PlaceholderHomeData.state) }
        compose.onNodeWithText("Collection value").assertIsDisplayed()
        compose.onNodeWithText("€1,284.50").assertIsDisplayed()
        compose.onNodeWithText("+€32.15 vs last week").assertIsDisplayed()
        compose.onNodeWithText("214 cards · 9 sets").assertIsDisplayed()
        compose.onNodeWithText("Prices from Cardmarket").assertIsDisplayed()
        compose.onNodeWithText("Scan a card").assertIsDisplayed()
        compose.onNodeWithText("Pre-grade").assertIsDisplayed()
        compose.onNodeWithText("Sample Card A").assertIsDisplayed()
        compose.onNodeWithText("SMP 125/197").assertIsDisplayed()
        compose.onNodeWithText("Search cards to add by name or number").assertIsDisplayed()
    }

    @Test
    fun `home buttons invoke their callbacks`() {
        val clicks = mutableListOf<String>()
        setThemed(catalog.default.light!!) {
            HomeContent(
                PlaceholderHomeData.state,
                onSearch = { clicks += "search" },
                onScan = { clicks += "scan" },
                onPreGrade = { clicks += "pregrade" },
                onSeeAll = { clicks += "seeall" },
                onOpenGrades = { clicks += "grades" },
                onOpenPreGrade = { id, inProgress -> clicks += "open $id $inProgress" },
            )
        }
        compose.onNodeWithText("Search cards to add by name or number").performClick()
        compose.onNodeWithText("Scan a card").performClick()
        compose.onNodeWithText("Pre-grade").performClick()
        compose.onAllNodesWithText("See all")[0].performClick() // recently added → the collection
        compose.onNode(hasScrollAction()).performScrollToNode(hasContentDescription("Estimated grade 8–9"))
        compose.onAllNodesWithText("See all")[1].performClick() // last pre-grade → the Grades tab
        compose.onNodeWithContentDescription("Estimated grade 8–9").performClick() // the card → that pre-grade
        assertThat(clicks).containsExactly("search", "scan", "pregrade", "seeall", "grades", "open 0 false").inOrder()
    }

    @Test
    fun `the vibration switch reports the change`() {
        var vibration: Boolean? = null
        setThemed(catalog.default.light!!) {
            SettingsContent(settingsState("classic"), onSelectTheme = {}, onAppearance = {}, onVibration = { vibration = it })
        }
        compose.onNode(hasScrollAction()).performScrollToNode(hasText("Vibration"))
        compose.onNodeWithText("Vibration").performClick()
        assertThat(vibration).isFalse()
    }

    @Test
    fun `theme picker lists every theme and reports the tapped one`() {
        var picked: String? = null
        setThemed(catalog.default.light!!) {
            SettingsContent(settingsState("classic"), onSelectTheme = { picked = it }, onAppearance = {})
        }
        compose.onNode(hasScrollAction()).performScrollToNode(hasContentDescription("Number 384, Skyward, dark only"))
        compose.onNodeWithContentDescription("Number 384, Skyward, dark only").performClick()
        assertThat(picked).isEqualTo("skyward")
    }

    @Test
    fun `dark-only theme explains that appearance does not apply`() {
        setThemed(catalog.byId("moonlight")!!.dark!!) {
            SettingsContent(settingsState("moonlight"), onSelectTheme = {}, onAppearance = {})
        }
        compose.onNodeWithText("Moonlight is dark only, so this setting doesn't change it.").assertIsDisplayed()
    }

    /** Renders Home in every theme variant; only writes files when run with -Pscreenshots. */
    @Test
    fun `screenshot home in every theme variant`() {
        val variants = catalog.themes.flatMap { t -> t.variants.map { t.id + "_" + (if (it.isDark) "dark" else "light") to it } }
        var current by androidx.compose.runtime.mutableStateOf(variants.first().second)
        compose.setContent {
            SlablessTheme(current) {
                Box(Modifier.background(SlablessTheme.colors.background)) { HomeContent(PlaceholderHomeData.state) }
            }
        }
        variants.forEach { (name, palette) ->
            current = palette
            compose.waitForIdle()
            compose.onRoot().captureRoboImage("build/outputs/roborazzi/home_$name.png")
        }
    }

    @Test
    fun `screenshot settings`() {
        setThemed(catalog.default.dark!!) {
            SettingsContent(settingsState("tidepool", Appearance.DARK), onSelectTheme = {}, onAppearance = {})
        }
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/settings_dark.png")
    }

    private fun settingsState(selected: String, appearance: Appearance = Appearance.SYSTEM) = SettingsUiState(
        themes = catalog.themes.map { ThemeOption(it, unlocked = true) },
        selectedThemeId = selected,
        appearance = appearance,
    )
}

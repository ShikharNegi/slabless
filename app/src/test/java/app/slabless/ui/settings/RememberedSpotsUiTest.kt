package app.slabless.ui.settings

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.slabless.grading.RememberedSpot
import app.slabless.theme.SlablessTheme
import app.slabless.theme.ThemeCatalogParser
import com.github.takahirom.roborazzi.captureRoboImage
import com.google.common.truth.Truth.assertThat
import java.io.File
import java.time.ZoneOffset
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp-xxhdpi")
class RememberedSpotsUiTest {
    @get:Rule val compose = createComposeRule()
    private val catalog = ThemeCatalogParser.parse(File("src/main/assets/themes.json").readText())

    /** 8 Dec 2026, noon UTC. */
    private val dec8 = 1_796_731_200_000L
    private val spots = listOf(
        RememberedSpot(12.0, 22.0, 90.0, 4, dec8),
        RememberedSpot(21.0, 53.0, 50.0, 3, dec8),
        RememberedSpot(7.5, 81.0, 45.0, 1, dec8 - 3 * 86_400_000L),
    )

    @Test
    fun `each spot says where, how often and when`() {
        assertThat(spotDetail(spots[0], ZoneOffset.UTC)).isEqualTo("Top left · 4 cards · last 8 Dec")
        assertThat(spotDetail(spots[2], ZoneOffset.UTC)).isEqualTo("Bottom left · 1 card · last 5 Dec")
    }

    @Test
    fun `spots are listed with Forget, and Forget all asks first`() {
        val events = mutableListOf<String>()
        compose.setContent {
            SlablessTheme(catalog.default.light!!) {
                RememberedSpotsContent(spots, onBack = {}, onForget = { events += "forget ${it.cards}" }, onForgetAll = { events += "all" })
            }
        }
        compose.onNodeWithText("Line, upright").assertIsDisplayed()
        compose.onAllNodesWithText("Line, slanting").onFirst().assertIsDisplayed()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/remembered_spots_light.png")
        compose.onAllNodesWithText("Forget").onFirst().performClick()
        compose.onNodeWithText("Forget all").performClick()
        compose.onNodeWithText("Forget all 3 spots?").assertIsDisplayed()
        compose.onAllNodesWithText("Forget all").onLast().performClick()
        assertThat(events).containsExactly("forget 4", "all").inOrder()
    }

    @Test
    fun `with none remembered it says how to remember one`() {
        compose.setContent {
            SlablessTheme(catalog.default.dark!!) { RememberedSpotsContent(emptyList(), onBack = {}, onForget = {}, onForgetAll = {}) }
        }
        compose.onNodeWithText("None yet", substring = true).assertIsDisplayed()
    }
}

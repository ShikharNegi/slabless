package app.slabless.ui.grades

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.slabless.theme.SlablessTheme
import app.slabless.theme.ThemeCatalogParser
import com.github.takahirom.roborazzi.captureRoboImage
import com.google.common.truth.Truth.assertThat
import java.io.File
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp-xxhdpi")
class ScanTutorialTest {
    @get:Rule val compose = createComposeRule()
    private val catalog = ThemeCatalogParser.parse(File("src/main/assets/themes.json").readText())

    private fun show(includeCloseUps: Boolean, dark: Boolean = true, onDone: () -> Unit = {}) = compose.setContent {
        SlablessTheme(if (dark) catalog.default.dark!! else catalog.default.light!!) { ScanTutorial(includeCloseUps, onDone) }
    }

    @Test
    fun `four steps without close-ups, Next and Back move through them, the last one starts scanning`() {
        var done = 0
        show(includeCloseUps = false) { done++ }
        compose.onNodeWithText("Step 1 of 4").assertIsDisplayed()
        compose.onNodeWithText("Pick a plain surface").assertIsDisplayed()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/tutorial_1_dark.png")
        compose.onNodeWithText("Next").performClick()
        compose.onNodeWithText("Let the torch do the lighting").assertIsDisplayed()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/tutorial_2_dark.png")
        compose.onNodeWithText("Back").performClick()
        compose.onNodeWithText("Step 1 of 4").assertIsDisplayed()
        repeat(2) { compose.onNodeWithText("Next").performClick() }
        compose.onNodeWithText("Fill the outline").assertIsDisplayed()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/tutorial_3_dark.png")
        compose.onNodeWithText("Next").performClick()
        compose.onNodeWithText("Tilt slowly toward each side").assertIsDisplayed()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/tutorial_4_dark.png")
        compose.onNodeWithText("Start scanning").performClick()
        assertThat(done).isEqualTo(1)
    }

    @Test
    fun `with Detailed check on, a fifth step covers the close-ups`() {
        show(includeCloseUps = true, dark = false)
        repeat(4) { compose.onNodeWithText("Next").performClick() }
        compose.onNodeWithText("Step 5 of 5 · Detailed check").assertIsDisplayed()
        compose.onNodeWithText("Rock gently for the close-ups").assertIsDisplayed()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/tutorial_5_light.png")
    }

    @Test
    fun `Skip ends it straight away`() {
        var done = 0
        show(includeCloseUps = true) { done++ }
        compose.onNodeWithText("Skip").performClick()
        assertThat(done).isEqualTo(1)
    }
}

package app.slabless.ui.binders

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.slabless.data.collection.BinderNameProblem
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
class BinderComponentsTest {

    @get:Rule val compose = createComposeRule()
    private val catalog = ThemeCatalogParser.parse(File("src/main/assets/themes.json").readText())

    @Test
    fun `edit form picks a colour, shows errors and saves`() {
        var saved: Pair<String, String>? = null
        compose.setContent {
            SlablessTheme(catalog.default.light!!) {
                Box(Modifier.background(SlablessTheme.colors.surface)) {
                    BinderEditForm("New binder", "", "blue", error = "You already have a binder with this name", onSave = { n, c -> saved = n to c }, onDelete = {})
                }
            }
        }
        compose.onNodeWithText("Save").assertIsNotEnabled()
        compose.onNodeWithText("You already have a binder with this name").assertIsDisplayed()
        compose.onNodeWithText("Name").performTextInput("Trade")
        compose.onNodeWithText("You already have a binder with this name").assertDoesNotExist() // cleared on edit
        compose.onNodeWithContentDescription("teal colour").performClick()
        compose.onNodeWithText("Delete binder (cards move to Unsorted)").assertIsDisplayed()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/binder_edit_light.png")
        compose.onNodeWithText("Save").performClick()
        assertThat(saved).isEqualTo("Trade" to "teal")
    }

    @Test
    fun `messages for refused names`() {
        assertThat(binderNameMessage(BinderNameProblem.TAKEN)).contains("already")
        assertThat(binderNameMessage(BinderNameProblem.BLANK)).isEqualTo("Enter a name")
    }
}

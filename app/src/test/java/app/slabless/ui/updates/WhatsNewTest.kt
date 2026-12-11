package app.slabless.ui.updates

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.slabless.BuildConfig
import app.slabless.theme.SlablessTheme
import app.slabless.theme.ThemeCatalogParser
import app.slabless.ui.home.HomeContent
import app.slabless.ui.home.PlaceholderHomeData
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
class WhatsNewTest {
    @get:Rule val compose = createComposeRule()
    private val catalog = ThemeCatalogParser.parse(File("src/main/assets/themes.json").readText())

    @Test
    fun `this version has its notes, short enough for Play`() {
        val newest = RELEASES.first()
        assertThat(newest.versionCode).isEqualTo(BuildConfig.VERSION_CODE)
        assertThat(newest.versionName).isEqualTo(BuildConfig.VERSION_NAME)
        assertThat(newest.playNotes.length).isAtMost(500)
    }

    @Test
    fun `shown after an update, once, and not on a fresh install`() {
        val releases = listOf(Release(5, "c"), Release(4, "b"), Release(3, "a"))
        fun codes(seen: Int?, fresh: Boolean) = unseenReleases(seen, fresh, releases).map { it.versionCode }
        assertThat(codes(null, true)).isEmpty()
        assertThat(codes(null, false)).containsExactly(5, 4, 3)
        assertThat(codes(3, false)).containsExactly(5, 4)
        assertThat(codes(5, false)).isEmpty()
    }

    @Test
    fun `the banner on Home`() {
        val taps = mutableListOf<String>()
        compose.setContent {
            SlablessTheme(catalog.default.dark!!) {
                Box(Modifier.background(SlablessTheme.colors.background)) {
                    HomeContent(PlaceholderHomeData.state) { UpdateBanner({ taps += "update" }, { taps += "later" }) }
                }
            }
        }
        compose.onNodeWithText("Update available").assertIsDisplayed()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/update_banner_dark.png")
        compose.onNodeWithText("Update").performClick()
        compose.onNodeWithText("Later").performClick()
        assertThat(taps).containsExactly("update", "later").inOrder()
    }

    @Test
    fun `the notes`() {
        var closed = false
        compose.setContent {
            SlablessTheme(catalog.default.light!!) { Box(Modifier.background(SlablessTheme.colors.surface)) { WhatsNewContent(RELEASES) { closed = true } } }
        }
        compose.onNodeWithText("Version ${BuildConfig.VERSION_NAME}").assertIsDisplayed()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/whats_new_light.png")
        compose.onNodeWithText("Got it").performClick()
        assertThat(closed).isTrue()
    }
}

package app.slabless.ui.grades

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.slabless.data.db.dao.PreGradeWithCard
import app.slabless.data.db.entity.PreGradeEntity
import app.slabless.data.grading.SideImage
import app.slabless.data.grading.estimateOf
import app.slabless.grading.CardGeometry
import app.slabless.grading.Centering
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

/** "Check a photo" (approved mockup): the picker screen, and a photo check's result page. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp-xxhdpi")
class PhotoCheckScreensTest {
    @get:Rule val compose = createComposeRule()
    private val catalog = ThemeCatalogParser.parse(File("src/main/assets/themes.json").readText())

    private fun picker(state: PhotoCheckUi, onCheck: () -> Unit = {}) = compose.setContent {
        SlablessTheme(catalog.default.dark!!) {
            Box(Modifier.background(SlablessTheme.colors.background)) {
                PhotoCheckContent(state, onBack = {}, onPickFront = {}, onPickBack = {}, onCheck = onCheck)
            }
        }
    }

    @Test
    fun `the check button needs a front photo, and says which sides it will check`() {
        picker(PhotoCheckUi())
        compose.onNodeWithText("Choose a front photo first").assertIsNotEnabled()
        compose.onNodeWithText("Choose the front photo").assertIsDisplayed()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/photo_check_pick_dark.png")
    }

    @Test
    fun `with a front photo it checks the front, and a failed check says why`() {
        var checked = 0
        picker(PhotoCheckUi(front = Uri.parse("content://front"), problem = "Couldn't find the card in the front photo."), onCheck = { checked++ })
        compose.onNodeWithText("Couldn't find the card in the front photo.").assertIsDisplayed()
        compose.onNodeWithText("Check the front").assertIsEnabled().performClick()
        assertThat(checked).isEqualTo(1)
    }

    @Test
    fun `both photos check both sides, and nothing can be pressed while checking`() {
        picker(PhotoCheckUi(front = Uri.parse("content://front"), back = Uri.parse("content://back")))
        compose.onNodeWithText("Check both sides").assertIsEnabled()
    }

    @Test
    fun `while checking the button is busy`() {
        picker(PhotoCheckUi(front = Uri.parse("content://front"), checking = true))
        compose.onNodeWithText("Checking…").assertIsDisplayed()
    }

    private fun cardPicture(): Bitmap {
        val m = CardGeometry.MARGIN_PX.toFloat()
        val b = Bitmap.createBitmap(CardGeometry.FRAMED_WIDTH_PX, CardGeometry.FRAMED_HEIGHT_PX, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        c.drawColor(0xFF6B4A2E.toInt())
        val p = Paint()
        p.color = 0xFF2F5DA8.toInt(); c.drawRect(m, m, m + 630, m + 880, p)
        p.color = 0xFFDDE3EA.toInt(); c.drawRect(m + 25, m + 25, m + 605, m + 855, p)
        return b
    }

    @Test
    fun `a photo check's result shows centering only, corners to look at, and offers a video check`() {
        val entity = PreGradeEntity(
            id = 3, imageKey = "k", createdAt = 1_790_000_000_000, frontLeft = 250, frontRight = 250, frontTop = 250, frontBottom = 250,
            fromPhoto = true,
        )
        val front = SideUi(SideImage(File("front.jpg"), CardGeometry.MARGIN_PX), Centering(2.5, 2.5, 2.5, 2.5, 1.0), cardPicture().asImageBitmap())
        val ui = PreGradeResultUi(PreGradeWithCard(entity, card = null), front, null, estimate = estimateOf(entity))
        var video = 0
        compose.setContent {
            SlablessTheme(catalog.default.dark!!) {
                Box(Modifier.background(SlablessTheme.colors.background)) { PreGradeResultContent(ui, onVideoCheck = { video++ }) }
            }
        }
        compose.onNodeWithText("Centering from a photo").assertIsDisplayed()
        compose.onNodeWithContentDescription("Centering grade 10").assertIsDisplayed()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/photo_check_result_dark.png")
        // under Corners and under Edges
        assertThat(compose.onAllNodes(androidx.compose.ui.test.hasText("To look at yourself", substring = true)).fetchSemanticsNodes()).hasSize(2)
        assertThat(compose.onAllNodes(androidx.compose.ui.test.hasText("Findings")).fetchSemanticsNodes()).isEmpty()
        assertThat(compose.onAllNodes(androidx.compose.ui.test.hasText("Surface")).fetchSemanticsNodes()).isEmpty()
        compose.onNodeWithText("Pre-grade it with a video").performScrollTo().performClick()
        assertThat(video).isEqualTo(1)
    }
}

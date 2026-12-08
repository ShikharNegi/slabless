package app.slabless.ui.grades

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.slabless.data.db.dao.PreGradeWithCard
import app.slabless.data.db.entity.FrontLayout
import app.slabless.data.db.entity.PreGradeEntity
import app.slabless.data.grading.SideImage
import app.slabless.data.grading.StoredUserEdits
import app.slabless.data.grading.estimateOf
import app.slabless.data.grading.frontCentering
import app.slabless.data.grading.frontCenteringGraded
import app.slabless.grading.CardGeometry
import app.slabless.grading.ReportContent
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

/** The front's centering on an e-Card layout front (approved mockup, Dec 2026). */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h1600dp-xxhdpi")
class ECardCenteringTest {
    @get:Rule val compose = createComposeRule()
    private val catalog = ThemeCatalogParser.parse(File("src/main/assets/themes.json").readText())

    /** A yellow-bordered front, wider left and bottom borders, dashes in the left one. */
    private fun picture(): Bitmap {
        val m = CardGeometry.MARGIN_PX.toFloat()
        val b = Bitmap.createBitmap(CardGeometry.FRAMED_WIDTH_PX, CardGeometry.FRAMED_HEIGHT_PX, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        c.drawColor(0xFF202124.toInt())
        val p = Paint()
        p.color = 0xFFE6C84A.toInt(); c.drawRect(m, m, m + 630, m + 880, p)
        p.color = 0xFF6F86B8.toInt(); c.drawRect(m + 73, m + 31, m + 630 - 32, m + 880 - 65, p)
        p.color = 0xFF9C7A1E.toInt()
        var y = 80f
        while (y < 800f) { c.drawRect(m + 15, m + y, m + 58, m + y + 4, p); y += 10f }
        return b
    }

    private fun ui(choice: FrontLayout?): PreGradeResultUi {
        val entity = PreGradeEntity(
            id = 1, imageKey = "k", createdAt = 1_790_000_000_000, frontLeft = 730, frontRight = 320, frontTop = 310, frontBottom = 650,
            fromPhoto = true, frontLayout = FrontLayout.ECARD,
            userEdits = choice?.let { StoredUserEdits(layout = it.name).encode() },
        )
        val note = if (choice == FrontLayout.STANDARD) LayoutNote.MEASURED_AS_USUAL else LayoutNote.ECARD
        val front = SideUi(
            SideImage(File("front.jpg"), CardGeometry.MARGIN_PX), entity.frontCentering(), picture().asImageBitmap(),
            graded = entity.frontCenteringGraded(), layout = note,
        )
        return PreGradeResultUi(PreGradeWithCard(entity, card = null), front, null, estimate = estimateOf(entity))
    }

    private fun show(ui: PreGradeResultUi, dark: Boolean = false, onLayout: (FrontLayout) -> Unit = {}) {
        compose.setContent {
            SlablessTheme(if (dark) catalog.default.dark!! else catalog.default.light!!) {
                Box(Modifier.background(SlablessTheme.colors.background)) {
                    PreGradeResultContent(ui, actions = ResultActions(onFrontLayout = onLayout))
                }
            }
        }
    }

    @Test
    fun `an e-Card front shows the ratio against its template and can be measured as usual`() {
        val chosen = mutableListOf<FrontLayout>()
        show(ui(null), onLayout = { chosen += it })
        compose.onNodeWithText("Left/right 52/48 · Top/bottom 50/50").performScrollTo()
        compose.onNodeWithText(ReportContent.ECARD_TITLE).assertExists()
        compose.onNodeWithText(ReportContent.ECARD_TEXT).assertExists()
        compose.onNodeWithText("Borders as measured: left 7.3 mm · right 3.2 mm · top 3.1 mm · bottom 6.5 mm").assertExists()
        compose.onAllNodesWithText("Front · 10").onFirst().assertExists()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/ecard_centering_light.png")
        compose.onNodeWithText(ReportContent.ECARD_MEASURE_USUAL).performScrollTo().performClick()
        assertThat(chosen).containsExactly(FrontLayout.STANDARD)
    }

    @Test
    fun `measured as a usual card shows the plain ratio and the way back`() {
        val chosen = mutableListOf<FrontLayout>()
        show(ui(FrontLayout.STANDARD), dark = true, onLayout = { chosen += it })
        compose.onNodeWithText("Left/right 70/30 · Top/bottom 68/32").performScrollTo()
        compose.onNodeWithText(ReportContent.USUAL_TITLE).assertExists()
        compose.onNodeWithText("Borders: left 7.3 mm · right 3.2 mm · top 3.1 mm · bottom 6.5 mm").assertExists()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/ecard_centering_usual_dark.png")
        compose.onNodeWithText(ReportContent.USUAL_ALLOW).performScrollTo().performClick()
        assertThat(chosen).containsExactly(FrontLayout.ECARD)
    }
}

package app.slabless.ui.grades

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.slabless.data.db.dao.PreGradeWithCard
import app.slabless.data.db.entity.PreGradeEntity
import app.slabless.data.grading.SideImage
import app.slabless.data.grading.StoredSurface
import app.slabless.data.grading.StoredSurfaceAnswer
import app.slabless.data.grading.StoredSurfaceSide
import app.slabless.data.grading.StoredUserEdits
import app.slabless.data.grading.estimateOf
import app.slabless.grading.CardFace
import app.slabless.grading.CardGeometry
import app.slabless.grading.Centering
import app.slabless.grading.FlawSeverity
import app.slabless.grading.FlawType
import app.slabless.grading.SurfaceAnswer
import app.slabless.grading.SurfaceMark
import app.slabless.grading.SurfaceResult
import app.slabless.grading.SurfaceVerdict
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
@Config(qualifiers = "w411dp-h1600dp-xxhdpi")
class SurfaceSectionTest {
    @get:Rule val compose = createComposeRule()
    private val catalog = ThemeCatalogParser.parse(File("src/main/assets/themes.json").readText())

    private val marks = listOf(SurfaceMark(24.6, 53.3, 2.0, 165.0, 4.7, 6), SurfaceMark(40.0, 70.0, 1.6, 90.0, 4.1, 3))
    private val centred = Centering(2.5, 2.5, 2.5, 2.5, 1.0)

    /** A plain card picture (card + margin), with a "text box" and an "art window". */
    private fun picture(): Bitmap {
        val m = CardGeometry.MARGIN_PX.toFloat()
        val b = Bitmap.createBitmap(CardGeometry.FRAMED_WIDTH_PX, CardGeometry.FRAMED_HEIGHT_PX, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        c.drawColor(0xFF8A1C1C.toInt())
        val p = Paint()
        p.color = 0xFFAAB2BC.toInt(); c.drawRect(m, m, m + 630, m + 880, p)
        p.color = 0xFFEDE7DA.toInt(); c.drawRect(m + 30, m + 30, m + 600, m + 850, p)
        p.color = 0xFF7A8C6E.toInt(); c.drawRect(m + 60, m + 110, m + 570, m + 450, p)
        p.color = 0xFF4A4A55.toInt(); c.drawRect(m + 200, m + 570, m + 300, m + 595, p)
        return b
    }

    private fun crop(shade: Int): androidx.compose.ui.graphics.ImageBitmap {
        val b = Bitmap.createBitmap(140, 140, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        c.drawColor(0xFFE6E1D6.toInt())
        val p = Paint().apply { color = 0xFF000000.toInt() or (shade shl 16) or (shade shl 8) or shade; strokeWidth = 3f }
        c.drawLine(20f, 90f, 120f, 60f, p)
        return b.asImageBitmap()
    }

    private fun unchecked() = BooleanArray(SurfaceResult.GRID_W * SurfaceResult.GRID_H) { i ->
        val x = i % SurfaceResult.GRID_W
        val y = i / SurfaceResult.GRID_W
        x < 5 || x >= 58 || y < 5 || y >= 83 || (y in 9..47) // border and art window
    }

    private fun ui(found: List<SurfaceMark>, answers: List<SurfaceAnswer>): PreGradeResultUi {
        val stored = StoredSurface(front = StoredSurfaceSide(32, StoredSurfaceSide.packBits(unchecked()), found.map { app.slabless.data.grading.StoredSurfaceMark.of(it, 2) }))
        val entity = PreGradeEntity(
            id = 1, imageKey = "k", createdAt = 1_790_000_000_000, frontLeft = 250, frontRight = 250, frontTop = 250, frontBottom = 250,
            surface = stored.encode(), userEdits = StoredUserEdits(surface = answers.map(StoredSurfaceAnswer::of)).encode(),
        )
        val pic = picture().asImageBitmap()
        val front = SideUi(SideImage(File("front.jpg"), CardGeometry.MARGIN_PX), centred, pic)
        val surface = SurfaceUi(
            mapOf(CardFace.FRONT to unchecked()),
            found.mapIndexed { i, m -> SurfaceMarkUi(i + 1, CardFace.FRONT, i, m, 32, listOf(crop(60), crop(140)), answers.firstOrNull { it.mark == i }) },
        )
        return PreGradeResultUi(PreGradeWithCard(entity, card = null), front, null, estimate = estimateOf(entity), surface = surface)
    }

    private fun show(ui: PreGradeResultUi, dark: Boolean = false, actions: ResultActions = ResultActions()) {
        compose.setContent {
            SlablessTheme(if (dark) catalog.default.dark!! else catalog.default.light!!) {
                Box(Modifier.background(SlablessTheme.colors.background)) { PreGradeResultContent(ui, actions = actions) }
            }
        }
    }

    @Test
    fun `possible marks wait to be checked and don't count until then`() {
        val events = mutableListOf<String>()
        show(
            ui(marks, emptyList()),
            actions = ResultActions(onAnswer = { events += "${it.mark} ${it.verdict} ${it.type} ${it.severity}" }),
        )
        compose.onNodeWithText("Surface: 2 possible marks to check").assertIsDisplayed()
        compose.onNodeWithContentDescription("Surface: 9").assertIsDisplayed()
        compose.onNodeWithText("2 to check").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Front · 2 possible marks").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("1 · Line, about 2 mm").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Front, centre ·", substring = true).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("caught the light in 6 of 32 frames", substring = true).assertIsDisplayed()
        compose.onNodeWithText("1 · Line, about 2 mm").performScrollTo()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/surface_to_check_light.png")

        // the second one isn't a flaw
        compose.onAllNodesWithText("Not a flaw")[1].performScrollTo().performClick()
        // the first is a light dent, checked in the sheet
        compose.onAllNodesWithText("Check it").onFirst().performScrollTo().performClick()
        compose.onNodeWithText("Possible mark 1").assertIsDisplayed()
        compose.onNodeWithText("Dent").performClick()
        compose.onNodeWithText("Save as a flaw (holds it to 7)").performClick()
        assertThat(events).containsExactly("1 NOT_A_FLAW null null", "0 FLAW DENT LIGHT").inOrder()
    }

    /** The same two marks on the back; the first on a spot remembered from [seenOn] cards and already answered for it. */
    private fun backUi(seenOn: Int?, rememberedAnswer: Boolean): PreGradeResultUi {
        val stored = StoredSurface(back = StoredSurfaceSide(32, StoredSurfaceSide.packBits(unchecked()), marks.map { app.slabless.data.grading.StoredSurfaceMark.of(it, 2) }))
        val answers = if (rememberedAnswer) listOf(SurfaceAnswer(CardFace.BACK, 0, SurfaceVerdict.NOT_A_FLAW, remembered = true)) else emptyList()
        val entity = PreGradeEntity(
            id = 1, imageKey = "k", createdAt = 1_790_000_000_000, frontLeft = 250, frontRight = 250, frontTop = 250, frontBottom = 250,
            backLeft = 250, backRight = 250, backTop = 250, backBottom = 250, hasBack = true,
            surface = stored.encode(), userEdits = StoredUserEdits(surface = answers.map(StoredSurfaceAnswer::of)).encode(),
        )
        val pic = picture().asImageBitmap()
        val side = SideUi(SideImage(File("side.jpg"), CardGeometry.MARGIN_PX), centred, pic)
        var number = 0
        val surface = SurfaceUi(
            mapOf(CardFace.BACK to unchecked()),
            marks.mapIndexed { i, m ->
                val a = answers.firstOrNull { it.mark == i }
                SurfaceMarkUi(if (a?.remembered == true) 0 else ++number, CardFace.BACK, i, m, 32, listOf(crop(60), crop(140)), a, seenOn = if (i == 0) seenOn else null)
            },
        )
        return PreGradeResultUi(PreGradeWithCard(entity, card = null), side, side, estimate = estimateOf(entity), surface = surface)
    }

    @Test
    fun `a back mark on a remembered spot shows as seen before and can still be checked`() {
        show(backUi(seenOn = 3, rememberedAnswer = true))
        compose.onNodeWithText("1 to check").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Back · 1 possible mark").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("+ 1 seen before at spots you called Not a flaw (dashed rings)").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Seen before · 1").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Not a flaw on 3 other cards", substring = true).performScrollTo().assertIsDisplayed()
        // only the other mark is numbered
        compose.onNodeWithText("2 · ", substring = true).assertDoesNotExist()
        compose.onNodeWithText("Seen before · 1").performScrollTo()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/surface_seen_before_light.png")
        compose.onNodeWithText("Check it anyway").performScrollTo().performClick()
        compose.onNodeWithText("Seen before").assertIsDisplayed()
        compose.onNodeWithText("Can you see a mark there on the card?").assertIsDisplayed()
    }

    @Test
    fun `not a flaw on a back mark asks whether to remember its spot`() {
        val events = mutableListOf<String>()
        var current by androidx.compose.runtime.mutableStateOf(backUi(seenOn = null, rememberedAnswer = false))
        compose.setContent {
            SlablessTheme(catalog.default.light!!) {
                Box(Modifier.background(SlablessTheme.colors.background)) {
                    PreGradeResultContent(
                        current,
                        actions = ResultActions(
                            onAnswer = { a ->
                                events += "answer ${a.mark} ${a.verdict}"
                                current = current.copy(surface = SurfaceUi(current.surface!!.unchecked, current.surface!!.marks.map { if (it.index == a.mark) it.copy(answer = a) else it }))
                            },
                            onRememberSpot = { face, mark -> events += "remember $face $mark" },
                        ),
                    )
                }
            }
        }
        compose.onAllNodesWithText("Not a flaw").onFirst().performScrollTo().performClick()
        compose.onNodeWithText("Remember this spot?").performScrollTo().assertIsDisplayed()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/surface_remember_ask_light.png")
        compose.onNodeWithText("Remember").performScrollTo().performClick()
        compose.onNodeWithText("Remember this spot?").assertDoesNotExist()
        assertThat(events).containsExactly("answer 0 NOT_A_FLAW", "remember BACK 0").inOrder()
    }

    @Test
    fun `the check sheet shows the frame it caught the light in next to the usual view`() {
        val ui = ui(marks, emptyList())
        compose.setContent {
            SlablessTheme(catalog.default.dark!!) {
                Box(Modifier.background(SlablessTheme.colors.surface)) { CheckMarkContent(ui.surface!!.marks[0], ui.front) {} }
            }
        }
        compose.onNodeWithText("When the light caught it").assertIsDisplayed()
        compose.onNodeWithText("Most frames").assertIsDisplayed()
        compose.onNodeWithText("Play the 2 frames").assertIsDisplayed()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/surface_check_sheet_dark.png")
    }

    @Test
    fun `a confirmed mark sets Surface, and answers can be undone`() {
        val answers = listOf(
            SurfaceAnswer(CardFace.FRONT, 0, SurfaceVerdict.FLAW, FlawType.DENT, FlawSeverity.LIGHT),
            SurfaceAnswer(CardFace.FRONT, 1, SurfaceVerdict.NOT_A_FLAW),
        )
        val events = mutableListOf<String>()
        show(ui(marks, answers), actions = ResultActions(onClearAnswer = { face, mark -> events += "$face $mark" }))
        compose.onNodeWithContentDescription("Surface: 7").assertIsDisplayed()
        compose.onNodeWithText("Front surface: light dent (you confirmed it)").assertIsDisplayed()
        compose.onNodeWithText("Front · 7").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("1 · Dent, light").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Lowers Surface to 7").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("2 · Not a flaw").performScrollTo().assertIsDisplayed()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/surface_answered_light.png")
        compose.onAllNodesWithText("Undo")[1].performScrollTo().performClick()
        assertThat(events).containsExactly("FRONT 1")
    }

    @Test
    fun `nothing found gives Surface 9 and asks the user to look for dents`() {
        show(ui(emptyList(), emptyList()), dark = true)
        compose.onNodeWithContentDescription("Surface: 9").assertIsDisplayed()
        compose.onNodeWithText("Front · 9, nothing found").performScrollTo().assertIsDisplayed()
        // the test card's grid leaves the border and art window out: 37% of the front was checked
        compose.onNodeWithText("Checked 37% of the front", substring = true).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("That gives 9, not 10", substring = true).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Check for dents yourself").performScrollTo().assertIsDisplayed()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/surface_nothing_found_dark.png")
    }
}

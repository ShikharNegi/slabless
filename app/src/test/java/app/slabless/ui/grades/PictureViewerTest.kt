package app.slabless.ui.grades

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.slabless.grading.CardCorner
import app.slabless.grading.CardFace
import app.slabless.grading.CardGeometry
import app.slabless.grading.Centering
import app.slabless.grading.EdgeLines
import app.slabless.grading.ReportCrops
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

/** The full-screen picture viewer: the pure pan/zoom maths, and the screen. */
class ViewerTransformTest {
    private val w = CardGeometry.FRAMED_WIDTH_PX.toDouble()
    private val h = CardGeometry.FRAMED_HEIGHT_PX.toDouble()

    @Test fun `zoomed out the picture is centred, and can't be dragged away`() {
        val t = ViewerTransform(10.0, 10.0, 1f).clamped(1080f, 2000f, w, h)
        assertThat(t.cx).isEqualTo(w / 2)
        assertThat(t.cy).isEqualTo(h / 2)
    }

    @Test fun `pinching keeps the spot under the fingers in place, up to the maximum`() {
        val start = ViewerTransform(w / 2, h / 2, 1f)
        val fingers = Offset(300f, 500f)
        val k1 = start.scale(1080f, 2000f, w, h)
        val under = start.cx + (fingers.x - 540) / k1
        val zoomed = start.gesture(fingers, Offset.Zero, 3f, 1080f, 2000f, w, h)
        val k2 = zoomed.scale(1080f, 2000f, w, h)
        assertThat(zoomed.zoom).isEqualTo(3f)
        assertThat(zoomed.cx + (fingers.x - 540) / k2).isWithin(0.5).of(under)
        assertThat(zoomed.gesture(fingers, Offset.Zero, 10f, 1080f, 2000f, w, h).zoom).isEqualTo(MAX_ZOOM)
    }

    @Test fun `zoomed in, dragging moves the picture but stops at its edges`() {
        val zoomed = ViewerTransform(w / 2, h / 2, 4f)
        val dragged = zoomed.gesture(Offset(540f, 1000f), Offset(200f, 0f), 1f, 1080f, 2000f, w, h)
        assertThat(dragged.cx).isLessThan(zoomed.cx) // finger moves right: we look further left
        val far = zoomed.gesture(Offset(540f, 1000f), Offset(100_000f, 0f), 1f, 1080f, 2000f, w, h)
        val k = far.scale(1080f, 2000f, w, h)
        assertThat(far.cx).isWithin(0.5).of(540 / k) // the picture's left edge at the view's left edge
    }

    @Test fun `a corner opens centred on it`() {
        val rect = ReportCrops.corner(CardCorner.TOP_RIGHT, CardGeometry.MARGIN_PX)
        val t = ViewerTransform.of(ZoomTarget(CardFace.FRONT, rect, CORNER_ZOOM), w, h)
        assertThat(t.cx).isEqualTo(rect.x + rect.width / 2)
        assertThat(t.zoom).isEqualTo(CORNER_ZOOM)
    }
}

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp-xxhdpi")
class PictureViewerTest {
    @get:Rule val compose = createComposeRule()
    private val catalog = ThemeCatalogParser.parse(File("src/main/assets/themes.json").readText())

    /** A plain card on a red mat: dark border, lighter face, so the lines have something to sit on. */
    private fun picture() = Bitmap.createBitmap(CardGeometry.FRAMED_WIDTH_PX, CardGeometry.FRAMED_HEIGHT_PX, Bitmap.Config.ARGB_8888).apply {
        val c = Canvas(this)
        val m = CardGeometry.MARGIN_PX.toFloat()
        c.drawColor(0xFFB3262B.toInt())
        c.drawRoundRect(m, m, m + CardGeometry.WIDTH_PX, m + CardGeometry.HEIGHT_PX, 35f, 35f, Paint().apply { color = 0xFF2C2F36.toInt() })
        c.drawRect(m + 27, m + 25, m + CardGeometry.WIDTH_PX - 24, m + CardGeometry.HEIGHT_PX - 24, Paint().apply { color = 0xFF6B7FB0.toInt() })
    }.asImageBitmap()

    @Test
    fun `opens on the picture, jumps to a corner, hides the lines and closes`() {
        var closed = false
        val centering = Centering(2.7, 2.4, 2.5, 2.4, 1.0)
        compose.setContent {
            SlablessTheme(catalog.default.dark!!) {
                PictureViewer(
                    picture(), CardGeometry.MARGIN_PX, "Front", "Border L 2.7 · R 2.4 · T 2.5 · B 2.4 mm",
                    EdgeLines.of(centering, CardGeometry.MARGIN_PX), ZoomTarget(CardFace.FRONT), onClose = { closed = true },
                )
            }
        }
        compose.onNodeWithText("1.0×").assertIsDisplayed()
        compose.onNodeWithText("Top right").performClick()
        compose.onNodeWithText("3.5×").assertIsDisplayed()
        compose.onNodeWithContentDescription("Front picture, zoomed 3.5×").assertIsDisplayed()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/picture_viewer_corner_dark.png")
        val lines = compose.onNode(isToggleable())
        lines.assertIsOn()
        compose.onNodeWithText("Show the measured lines").performClick()
        lines.assertIsOff()
        compose.onNodeWithContentDescription("Close").performClick()
        assertThat(closed).isTrue()
    }
}

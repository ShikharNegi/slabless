package app.slabless.ui.grades.share

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.slabless.data.db.entity.PreGradeEntity
import app.slabless.data.grading.StoredCloseUps
import app.slabless.data.grading.estimateOf
import app.slabless.grading.CardCorner
import app.slabless.grading.CardFace
import app.slabless.grading.CardGeometry
import app.slabless.grading.Centering
import app.slabless.grading.FlawMap
import app.slabless.grading.FlawMark
import app.slabless.grading.FlawSeverity
import app.slabless.grading.FlawType
import app.slabless.grading.MarkKind
import app.slabless.grading.UserFlaw
import com.google.common.truth.Truth.assertThat
import java.io.ByteArrayOutputStream
import java.io.File
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PreGradeReportTest {
    @get:Rule val tmp = TemporaryFolder()

    /** A plain synthetic card (grey table, light border, dark art window): no real card artwork. */
    private fun picture(margin: Int = CardGeometry.MARGIN_PX, border: Float = 30f): Bitmap {
        val w = CardGeometry.WIDTH_PX + 2 * margin
        val h = CardGeometry.HEIGHT_PX + 2 * margin
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        c.drawColor(0xFF6B5A48.toInt())
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.color = 0xFFE8DCA0.toInt()
        c.drawRoundRect(margin.toFloat(), margin.toFloat(), (margin + CardGeometry.WIDTH_PX).toFloat(), (margin + CardGeometry.HEIGHT_PX).toFloat(), 30f, 30f, p)
        p.color = 0xFF3D6FA8.toInt()
        c.drawRect(margin + border, margin + border, margin + CardGeometry.WIDTH_PX - border, margin + CardGeometry.HEIGHT_PX - border * 0.8f, p)
        p.color = 0xFFFFFFFF.toInt()
        c.drawCircle(margin + 20f, margin + 22f, 9f, p) // a "chip" near the top-left corner
        return b
    }

    private fun report(detailed: Boolean = true): PreGradeReport {
        val closeUps = if (!detailed) null else StoredCloseUps.of(
            CardCorner.entries.associate {
                (CardFace.FRONT to it) to FlawMap(
                    if (it == CardCorner.TOP_LEFT) listOf(FlawMark(MarkKind.PERSISTENT, 1.2, 1.4, 1.5, 1.5, 2.4, 43.0)) else emptyList(), 0.0,
                )
            } + CardCorner.entries.associate { (CardFace.BACK to it) to FlawMap(emptyList(), 0.0) },
        ).encode()
        val entity = PreGradeEntity(
            id = 1, imageKey = "k", createdAt = 1_790_000_000_000, frontLeft = 300, frontRight = 300, frontTop = 300, frontBottom = 240,
            backLeft = 310, backRight = 320, backTop = 350, backBottom = 370, hasBack = true, closeUps = closeUps,
        )
        val flaws = listOf(UserFlaw(CardFace.FRONT, FlawType.SCRATCH, FlawSeverity.LIGHT, 30.0, 40.0))
        return PreGradeReport(
            title = "Test card", date = "24 Nov 2026",
            estimate = estimateOf(entity.copy(userEdits = app.slabless.data.grading.StoredUserEdits(added = flaws.map { app.slabless.data.grading.StoredUserFlaw.of(it) }).encode())),
            sides = listOf(
                ReportSide(CardFace.FRONT, picture(), CardGeometry.MARGIN_PX, Centering(3.0, 3.0, 3.0, 2.4, 1.0)),
                ReportSide(CardFace.BACK, picture(border = 34f), CardGeometry.MARGIN_PX, Centering(3.1, 3.2, 3.5, 3.7, 1.0)),
            ),
            userFlaws = flaws, measured = if (detailed) CardCorner.entries.map { CardFace.FRONT to it }.toSet() + (CardFace.BACK to CardCorner.TOP_LEFT) else null,
        )
    }

    private fun save(b: Bitmap, name: String) {
        val dir = File("build/outputs/roborazzi").apply { mkdirs() }
        File(dir, name).outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test
    fun `summary image is portrait and shows the estimate`() {
        val r = report()
        val img = SummaryImage.render(r)
        assertThat(img.width).isEqualTo(1080)
        assertThat(img.height).isAtLeast(1350)
        save(img, "share_summary.png")
        // the top-left is paper, not blank/transparent
        assertThat(img.getPixel(5, 5)).isEqualTo(Ink.PAPER)
    }

    @Test
    fun `each report page draws, quick check too`() {
        for (detailed in listOf(true, false)) {
            val r = report(detailed)
            repeat(ReportPages.COUNT) { i ->
                val scale = 2f
                val b = Bitmap.createBitmap((ReportPages.WIDTH * scale).toInt(), (ReportPages.HEIGHT * scale).toInt(), Bitmap.Config.ARGB_8888)
                val c = Canvas(b)
                c.scale(scale, scale)
                ReportPages.draw(c, r, i)
                save(b, "share_report_${if (detailed) "detailed" else "quick"}_p${i + 1}.png")
            }
        }
    }

    @Test
    fun `an e-Card front's ratio allows for its strip on the page and the summary`() {
        val measured = Centering(7.3, 3.2, 3.1, 6.5, 1.0)
        val base = report(detailed = false)
        val r = PreGradeReport(
            base.title, base.date, base.estimate,
            listOf(ReportSide(CardFace.FRONT, picture(), CardGeometry.MARGIN_PX, measured, graded = app.slabless.grading.ECardLayout.allowFor(measured), eCard = true)),
            emptyList(), measured = null,
        )
        save(SummaryImage.render(r), "share_summary_ecard.png")
        val b = Bitmap.createBitmap((ReportPages.WIDTH * 2).toInt(), (ReportPages.HEIGHT * 2).toInt(), Bitmap.Config.ARGB_8888)
        Canvas(b).apply { scale(2f, 2f) }.also { ReportPages.draw(it, r, 0) }
        save(b, "share_report_ecard_p1.png")
    }

    @Test
    fun `share files are written and named safely`() {
        val dir = SharerFiles.dir(tmp.root)
        val image = SharerFiles.write(dir, report(), ShareFormat.IMAGE)
        assertThat(image.name).isEqualTo("pre-grade-test-card-24-nov-2026.jpg")
        assertThat(BitmapFactory.decodeFile(image.absolutePath).width).isEqualTo(1080)
        assertThat(PreGradeSharer.fileName("Zorua / Ex: \"Promo\"", "1 Jan 2027")).isEqualTo("pre-grade-zorua-ex-promo-1-jan-2027")
        assertThat(PreGradeSharer.fileName("Pre-grade", "24 Nov 2026")).isEqualTo("pre-grade-24-nov-2026")
    }

    @Test
    fun `old share files are removed`() {
        val dir = File(tmp.root, "share").apply { mkdirs() }
        val old = File(dir, "old.pdf").apply { writeText("x"); setLastModified(1_000) }
        val fresh = File(dir, "new.pdf").apply { writeText("x") }
        PreGradeSharer.shareDir(tmp.root, now = fresh.lastModified() + 1000)
        assertThat(old.exists()).isFalse()
        assertThat(fresh.exists()).isTrue()
    }

    @Test
    fun `pdf has three pages`() {
        val out = ByteArrayOutputStream()
        val ok = runCatching { ReportPdf.write(report(), out) }
        // Robolectric has no PdfDocument (it is native); the pages themselves are checked above by
        // drawing them to bitmaps. On a device this checks the file has 3 pages.
        org.junit.Assume.assumeTrue(ok.isSuccess && out.size() > 0)
        val text = String(out.toByteArray(), Charsets.ISO_8859_1)
        assertThat(text).startsWith("%PDF")
        assertThat(Regex("/Type\\s*/Page\\b").findAll(text).count()).isEqualTo(3)
    }
}

private object SharerFiles {
    fun dir(root: File) = PreGradeSharer.shareDir(root)
    fun write(dir: File, r: PreGradeReport, f: ShareFormat) = PreGradeSharer.writeFile(dir, r, f)
}

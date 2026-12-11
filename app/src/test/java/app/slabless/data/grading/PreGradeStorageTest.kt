package app.slabless.data.grading

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.slabless.data.backup.BackupFile
import app.slabless.data.backup.BackupRepository
import app.slabless.data.collection.CollectionRepository
import app.slabless.grading.CardCorner
import app.slabless.grading.DismissedMark
import app.slabless.grading.FlawSeverity
import app.slabless.grading.FlawType
import app.slabless.grading.GradeCategory
import app.slabless.grading.UserFlaw
import app.slabless.grading.CardFace
import app.slabless.grading.Centering
import app.slabless.grading.ECardPictures
import app.slabless.data.db.entity.FrontLayout
import kotlin.math.roundToInt
import app.slabless.grading.FlawMap
import app.slabless.grading.FlawMark
import app.slabless.grading.MarkKind
import app.slabless.grading.OpenCvTestSupport
import app.slabless.grading.OutlineCheck
import app.slabless.grading.CardGeometry
import app.slabless.grading.EdgeLine
import app.slabless.grading.EdgeLines
import app.slabless.grading.ResultImages
import app.slabless.grading.SurfaceAnswer
import app.slabless.grading.SurfaceMark
import app.slabless.grading.SurfaceResult
import app.slabless.grading.SurfaceVerdict
import app.slabless.testing.MutableClock
import app.slabless.testing.card
import app.slabless.testing.inMemoryDatabase
import com.google.common.truth.Truth.assertThat
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import app.slabless.grading.Confidence
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.opencv.core.Core
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.Scalar

@RunWith(AndroidJUnit4::class)
class PreGradeStorageTest {

    @get:Rule val tmp = TemporaryFolder()
    private val db = inMemoryDatabase()
    private val clock = MutableClock()
    private lateinit var repo: PreGradeRepository

    @Before
    fun setUp() {
        OpenCvTestSupport.load()
        repo = PreGradeRepository(db, tmp.newFolder("pregrades"), clock, Dispatchers.Unconfined)
    }

    @After fun tearDown() = db.close()

    /** Random noise compresses badly: the worst case for the size budget. */
    private fun noisy(w: Int = 630, h: Int = 880): Mat = Mat(h, w, CvType.CV_8UC3).also { Core.randu(it, 0.0, 255.0) }

    private val front = Centering(3.6, 2.4, 3.2, 2.8, 0.95)

    @Test
    fun `saves centering in hundredths of a mm and images under 1 MB`() = runTest {
        val id = repo.save(SideResult(front, noisy()), SideResult(Centering(2.0, 2.0, 2.5, 1.5, 0.9), noisy()))
        val row = repo.observe(id).first()!!.preGrade
        assertThat(listOf(row.frontLeft, row.frontRight, row.frontTop, row.frontBottom)).containsExactly(360, 240, 320, 280).inOrder()
        assertThat(row.hasBack).isTrue()
        assertThat(row.backCentering()!!.topBottomPercent).isWithin(0.01).of(62.5)
        assertThat(row.frontCentering()!!.leftRightPercent).isWithin(0.01).of(60.0)

        val dir = repo.imageDir(row.imageKey)
        assertThat(repo.imageFile(row, ResultImages.FRONT)).isNotNull()
        assertThat(repo.imageFile(row, ResultImages.BACK)).isNotNull()
        assertThat(dir.listFiles()!!.sumOf { it.length() }).isAtMost(1_000_000)
    }

    @Test
    fun `front-only pre-grade, card link and delete removes images`() = runTest {
        db.cardDao().insertIfAbsent(card("s1-7"))
        val id = repo.save(SideResult(front, noisy()), back = null)
        repo.linkCard(id, "s1-7")
        val saved = repo.observe(id).first()!!
        assertThat(saved.preGrade.hasBack).isFalse()
        assertThat(saved.preGrade.backCentering()).isNull()
        assertThat(saved.card!!.id).isEqualTo("s1-7")
        assertThat(repo.observeLatestForCard("s1-7").first()!!.preGrade.id).isEqualTo(id)

        val dir = repo.imageDir(saved.preGrade.imageKey)
        repo.delete(id)
        assertThat(repo.observe(id).first()).isNull()
        assertThat(dir.exists()).isFalse()
    }

    /** A framed picture: grey table, then a red card edge band at the standard place. */
    private fun framed(): Mat {
        val m = Mat(CardGeometry.FRAMED_HEIGHT_PX, CardGeometry.FRAMED_WIDTH_PX, CvType.CV_8UC3, Scalar(90.0, 90.0, 90.0))
        val mg = CardGeometry.MARGIN_PX
        m.submat(mg, mg + 880, mg, mg + 630).setTo(Scalar(30.0, 30.0, 220.0))
        return m
    }

    @Test
    fun `saved pictures include a margin around the card`() = runTest {
        val id = repo.save(SideResult(front, framed()), back = null)
        val row = repo.observe(id).first()!!.preGrade
        assertThat(repo.sideImage(row, back = false)!!.margin).isEqualTo(CardGeometry.MARGIN_PX)
        assertThat(repo.sideImage(row, back = true)).isNull()
    }

    @Test
    fun `older pictures with a 4 mm margin or none are still found`() = runTest {
        val id = repo.save(SideResult(front, null), back = null)
        val row = repo.observe(id).first()!!.preGrade
        repo.imageDir(row.imageKey).mkdirs()
        File(repo.imageDir(row.imageKey), ResultImages.LEGACY_FRONT).writeText("jpeg")
        assertThat(repo.sideImage(row, back = false)!!.margin).isEqualTo(0)
        File(repo.imageDir(row.imageKey), ResultImages.FRAMED40_FRONT).writeText("jpeg")
        assertThat(repo.sideImage(row, back = false)!!.margin).isEqualTo(40)
    }

    @Test
    fun `adjusting the border lines saves new widths`() = runTest {
        val id = repo.save(SideResult(front, framed()), back = null)
        val row = repo.observe(id).first()!!.preGrade
        val lines = EdgeLines.of(row.frontCentering()!!, CardGeometry.MARGIN_PX).let { it.moved(EdgeLine.INNER_TOP, it.innerTop - 5) }
        val before = repo.sideImage(row, back = false)!!.file.readBytes()
        repo.adjust(id, back = false, lines)
        val c = repo.observe(id).first()!!.preGrade.frontCentering()!!
        assertThat(c.topMm).isWithin(0.01).of(2.7)
        assertThat(c.leftMm).isWithin(0.01).of(3.6)
        // Card edges not moved: picture untouched.
        assertThat(repo.sideImage(row, back = false)!!.file.readBytes()).isEqualTo(before)
    }

    @Test
    fun `a full-art front is measured on its official picture, from the views kept until then`() = runTest {
        val (official, view) = app.slabless.grading.PrintPictures.make()
        fun encoded(m: Mat) = org.opencv.core.MatOfByte().also { org.opencv.imgcodecs.Imgcodecs.imencode(".png", m, it) }.toArray()
        val unclear = OutlineCheck(compared = 12, agreeing = 4)
        val id = repo.save(SideResult(front, view, unclear, views = List(6) { encoded(view) }), back = null)
        assertThat(repo.hasViews(repo.get(id)!!)).isTrue()
        repo.measureOnPrint(id, encoded(official))
        val row = repo.get(id)!!
        assertThat(row.frontCentering()!!.leftMm).isWithin(0.15).of(2.9)
        assertThat(row.edgesUnclear(CardFace.FRONT)).isNull()
        assertThat(repo.hasViews(row)).isFalse()
    }

    @Test
    fun `moving the card's edge redraws the picture with the edge back in place`() = runTest {
        val id = repo.save(SideResult(front, framed()), back = null)
        val row = repo.observe(id).first()!!.preGrade
        // The user says the card's real left edge is 1 mm further left than detected.
        val lines = EdgeLines.of(row.frontCentering()!!, CardGeometry.MARGIN_PX).let { it.moved(EdgeLine.OUTER_LEFT, it.outerLeft - 10) }
        repo.adjust(id, back = false, lines)
        val c = repo.observe(id).first()!!.preGrade.frontCentering()!!
        assertThat(c.leftMm).isWithin(0.05).of(4.6 * 63 / 64)
        val file = repo.sideImage(row, back = false)!!.file
        val image = org.opencv.imgcodecs.Imgcodecs.imread(file.absolutePath)
        // The grey table strip that was 1 mm wide inside the new edge is now inside the card area:
        // just inside the standard edge position it's grey, not red.
        val scale = image.width().toDouble() / CardGeometry.FRAMED_WIDTH_PX
        val mg = CardGeometry.MARGIN_PX
        val pixel = image.get((440 * scale).toInt(), ((mg + 4) * scale).toInt())
        assertThat(pixel[2]).isLessThan(150.0)
        val inside = image.get((440 * scale).toInt(), ((mg + 30) * scale).toInt())
        assertThat(inside[2]).isGreaterThan(180.0)
        assertThat(repo.imageDir(row.imageKey).listFiles()!!.sumOf { it.length() }).isAtMost(1_000_000)
    }

    @Test
    fun `image budget steps quality down until it fits`() {
        val dir = tmp.newFolder("budget")
        val written = ResultImages(budgetBytes = 200_000).write(dir, mapOf("a.jpg" to noisy(), "b.jpg" to noisy()))
        assertThat(written).isAtMost(200_000)
        assertThat(dir.listFiles()!!.map { it.name }).containsExactly("a.jpg", "b.jpg")
    }

    @Test
    fun `stale recordings are cleaned up, other cache files are kept`() {
        val cache = tmp.newFolder("cache")
        RecordingFiles.newFile(cache, 1).writeText("x")
        RecordingFiles.newFile(cache, 2).writeText("y")
        File(cache, "http").mkdirs()
        File(cache, "other.mp4").writeText("z")
        assertThat(RecordingFiles.deleteStale(cache)).isEqualTo(2)
        assertThat(cache.list()!!.toList()).containsExactly("http", "other.mp4")
    }

    @Test
    fun `backups carry pre-grade results and their card link`() = runTest {
        val collection = CollectionRepository(db, clock)
        collection.addToCollection(card("s1-7"), quantity = 1)
        val id = repo.save(SideResult(front, noisy()), back = null, cardId = "s1-7")
        val backups = BackupRepository(ApplicationProvider.getApplicationContext(), db, clock, Dispatchers.Unconfined)
        val file = backups.decode(backups.encode(backups.build()))
        assertThat(file.preGrades.single().front).containsExactly(360, 240, 320, 280).inOrder()
        assertThat(backups.summarize(file).preGrades).isEqualTo(1)

        repo.delete(id)
        backups.restore(file)
        val restored = repo.observeAll().first().single()
        assertThat(restored.card!!.id).isEqualTo("s1-7")
        assertThat(restored.preGrade.frontCentering()!!.leftMm).isWithin(0.001).of(3.6)
    }

    @Test
    fun `an e-Card front is recognised on save, graded against its template, and the user can measure it as usual`() = runTest {
        val measured = Centering(7.3, 3.2, 3.1, 6.5, 0.9)
        val id = repo.save(SideResult(measured, ECardPictures.front(7.3, 3.2, 3.1, 6.5)), back = null)
        var row = repo.observe(id).first()!!.preGrade
        assertThat(row.frontLayout).isEqualTo(FrontLayout.ECARD)
        assertThat(row.frontCentering()!!.leftMm).isEqualTo(7.3)
        assertThat(row.frontCenteringGraded()!!.leftRightPercent.roundToInt()).isEqualTo(48)
        assertThat(estimateOf(row)!!.categories[GradeCategory.CENTERING]).isEqualTo(10)

        repo.setFrontLayout(id, FrontLayout.STANDARD)
        row = repo.observe(id).first()!!.preGrade
        assertThat(row.frontLayout).isEqualTo(FrontLayout.ECARD)
        assertThat(row.frontLayoutInUse()).isEqualTo(FrontLayout.STANDARD)
        assertThat(row.frontCenteringGraded()!!.leftRightPercent.roundToInt()).isEqualTo(70)
        assertThat(estimateOf(row)!!.categories[GradeCategory.CENTERING]).isEqualTo(7)
        assertThat(row.gradeLikely).isEqualTo(estimateOf(row)!!.likely)

        repo.setFrontLayout(id, FrontLayout.ECARD)
        assertThat(estimateOf(repo.observe(id).first()!!.preGrade)!!.categories[GradeCategory.CENTERING]).isEqualTo(10)

        val backups = BackupRepository(ApplicationProvider.getApplicationContext(), db, clock, Dispatchers.Unconfined)
        backups.restore(backups.decode(backups.encode(backups.build())))
        assertThat(repo.observeAll().first().single().preGrade.frontLayout).isEqualTo(FrontLayout.ECARD)
    }

    @Test
    fun `a usual front stays usual, and older pre-grades are looked at once when opened`() = runTest {
        val usual = repo.save(SideResult(Centering(2.5, 2.4, 2.5, 2.3, 0.9), framed()), back = null)
        assertThat(repo.observe(usual).first()!!.preGrade.frontLayout).isEqualTo(FrontLayout.STANDARD)

        // saved before layouts were recognised: picture on disk, no layout yet
        val id = repo.save(SideResult(Centering(7.3, 3.2, 3.1, 6.5, 0.9), ECardPictures.front(7.3, 3.2, 3.1, 6.5)), back = null)
        val old = repo.observe(id).first()!!.preGrade.copy(frontLayout = null)
        db.preGradeDao().update(old.withEstimate())
        assertThat(estimateOf(repo.observe(id).first()!!.preGrade)!!.categories[GradeCategory.CENTERING]).isEqualTo(7)
        repo.checkLayout(id)
        val row = repo.observe(id).first()!!.preGrade
        assertThat(row.frontLayout).isEqualTo(FrontLayout.ECARD)
        assertThat(row.gradeLikely).isEqualTo(estimateOf(row)!!.likely)
        assertThat(estimateOf(row)!!.categories[GradeCategory.CENTERING]).isEqualTo(10)

        // no picture to look at: usual
        val bare = repo.save(SideResult(Centering(7.3, 3.2, 3.1, 6.5, 0.9), null), back = null)
        assertThat(repo.observe(bare).first()!!.preGrade.frontLayout).isNull()
        repo.checkLayout(bare)
        assertThat(repo.observe(bare).first()!!.preGrade.frontLayout).isEqualTo(FrontLayout.STANDARD)
    }

    @Test
    fun `a photo check's estimate is its centering grade alone, and backups keep it a photo check`() = runTest {
        val centred = Centering(2.5, 2.5, 2.5, 2.5, 0.9)
        val id = repo.save(SideResult(centred, framed()), back = null, fromPhoto = true)
        val row = repo.observe(id).first()!!.preGrade
        assertThat(row.fromPhoto).isTrue()
        val e = estimateOf(row)!!
        assertThat(e.categories.keys).containsExactly(GradeCategory.CENTERING)
        assertThat(e.low to e.high).isEqualTo(10 to 10)
        assertThat(e.confidence).isEqualTo(Confidence.LOW)
        assertThat(row.gradeLow to row.gradeHigh).isEqualTo(10 to 10)

        val backups = BackupRepository(ApplicationProvider.getApplicationContext(), db, clock, Dispatchers.Unconfined)
        val file = backups.decode(backups.encode(backups.build()))
        backups.restore(file)
        assertThat(repo.observeAll().first().single().preGrade.fromPhoto).isTrue()
    }

    @Test
    fun `close-up marks are saved with the estimate, and adjusting centering updates it`() = runTest {
        val chip = FlawMap(listOf(FlawMark(MarkKind.PERSISTENT, 0.3, 0.3, 1.5, 1.5, 1.7, contrast = 43.0)), 0.0)
        val closeUps = CardCorner.entries.associate { (CardFace.FRONT to it) to (if (it == CardCorner.TOP_RIGHT) chip else FlawMap(emptyList(), 0.0)) }
        val centred = Centering(2.5, 2.5, 2.5, 2.5, 1.0)
        val id = repo.save(SideResult(centred, framed()), back = null, closeUps = closeUps)
        val row = repo.observe(id).first()!!.preGrade
        assertThat(StoredCloseUps.decode(row.closeUps)!!.toMaps()).isEqualTo(closeUps)
        // a stark chip (severity 1.7 × 2 = 3.4): corner 7, everything else 10 → most likely 8, range 8–9
        assertThat(Triple(row.gradeLow, row.gradeLikely, row.gradeHigh)).isEqualTo(Triple(8, 8, 9))
        assertThat(repo.estimate(row)!!.corners.single { it.corner == CardCorner.TOP_RIGHT }.grade).isEqualTo(7)

        // a quick check stores no marks; its range comes from centering alone
        val quick = repo.observe(repo.save(SideResult(centred, null), back = null)).first()!!.preGrade
        assertThat(quick.closeUps).isNull()
        assertThat(Triple(quick.gradeLow, quick.gradeLikely, quick.gradeHigh)).isEqualTo(Triple(7, 9, 9))

        // moving a border line far off centre (front ~71/29 left/right: centering 6) lowers the estimate
        val lines = EdgeLines.of(row.frontCentering()!!, CardGeometry.MARGIN_PX).let { it.moved(EdgeLine.INNER_LEFT, it.innerLeft + 35) }
        repo.adjust(id, back = false, lines)
        val adjusted = repo.observe(id).first()!!.preGrade
        assertThat(adjusted.gradeLikely).isLessThan(8)
    }

    @Test
    fun `a side whose edges were unclear isn't graded until its lines are checked, and backups keep that`() = runTest {
        val centred = Centering(2.5, 2.5, 2.5, 2.5, 1.0)
        // quick check on a wooden table: only 4 of 12 views agreed on the card's edges
        val id = repo.save(SideResult(centred, framed(), OutlineCheck(compared = 12, agreeing = 4)), back = null)
        val row = repo.observe(id).first()!!.preGrade
        assertThat(row.frontOutlineViews to row.frontOutlineAgree).isEqualTo(12 to 4)
        assertThat(row.edgesUnclear(CardFace.FRONT)).isNotNull()
        assertThat(repo.estimate(row)).isNull() // centering was all there was
        assertThat(row.gradeLow).isNull()

        val backups = BackupRepository(ApplicationProvider.getApplicationContext(), db, clock, Dispatchers.Unconfined)
        val file = backups.decode(backups.encode(backups.build()))
        assertThat(file.preGrades.single().frontOutline).containsExactly(12, 4).inOrder()
        backups.restore(file)
        val restoredId = repo.observeAll().first().single().preGrade.id
        assertThat(repo.observe(restoredId).first()!!.preGrade.edgesUnclear(CardFace.FRONT)).isNotNull()

        // checking the lines by hand counts as confirming them
        repo.adjust(restoredId, back = false, EdgeLines.of(centred, CardGeometry.MARGIN_PX))
        val checked = repo.observe(restoredId).first()!!.preGrade
        assertThat(checked.edgesUnclear(CardFace.FRONT)).isNull()
        assertThat(checked.gradeLikely).isEqualTo(9)

        // a clear majority agreeing is trusted
        val fine = repo.observe(repo.save(SideResult(centred, null, OutlineCheck(12, 11)), back = null)).first()!!.preGrade
        assertThat(fine.edgesUnclear(CardFace.FRONT)).isNull()
        assertThat(fine.gradeLikely).isEqualTo(9)
    }

    @Test
    fun `backups keep close-up marks`() = runTest {
        val closeUps = mapOf((CardFace.BACK to CardCorner.BOTTOM_LEFT) to FlawMap(listOf(FlawMark(MarkKind.ANGLE, 10.0, 0.4, 4.0, 0.5, 1.2)), 0.1))
        repo.save(SideResult(front, null), SideResult(front, null), closeUps = closeUps)
        val backups = BackupRepository(ApplicationProvider.getApplicationContext(), db, clock, Dispatchers.Unconfined)
        val file = backups.decode(backups.encode(backups.build()))
        backups.restore(file)
        val restored = repo.observeAll().first().single().preGrade
        assertThat(StoredCloseUps.decode(restored.closeUps)!!.toMaps()).isEqualTo(closeUps)
        assertThat(restored.gradeLikely).isNotNull()
    }

    @Test
    fun `a detailed check whose close-ups all failed is still known as detailed`() = runTest {
        val centred = Centering(2.5, 2.5, 2.5, 2.5, 1.0)
        val detailed = repo.save(SideResult(centred, null), back = null, closeUps = emptyMap())
        val quick = repo.save(SideResult(centred, null), back = null)
        assertThat(repo.observe(detailed).first()!!.preGrade.closeUpCorners()).isEmpty()
        assertThat(repo.observe(quick).first()!!.preGrade.closeUpCorners()).isNull()
    }

    @Test
    fun `hand edits are saved, change the estimate, and survive a backup`() = runTest {
        val chip = FlawMark(MarkKind.PERSISTENT, 0.3, 0.3, 1.5, 1.5, 2.4, contrast = 43.0)
        val closeUps = CardCorner.entries.associate { (CardFace.FRONT to it) to FlawMap(if (it == CardCorner.TOP_LEFT) listOf(chip) else emptyList(), 0.0) }
        val centred = Centering(2.5, 2.5, 2.5, 2.5, 1.0)
        val id = repo.save(SideResult(centred, null), back = null, closeUps = closeUps)
        suspend fun row() = repo.observe(id).first()!!.preGrade
        assertThat(row().gradeLikely).isEqualTo(7) // chip: corner 6, one above

        val chipMark = DismissedMark.of(CardFace.FRONT, CardCorner.TOP_LEFT, chip)
        repo.dismissMark(id, chipMark)
        assertThat(row().gradeLikely).isEqualTo(10) // nothing left to hold it back
        repo.restoreMark(id, chipMark)
        assertThat(row().gradeLikely).isEqualTo(7)

        val crease = UserFlaw(CardFace.FRONT, FlawType.CREASE, FlawSeverity.CLEAR, 30.0, 40.0)
        repo.addFlaw(id, crease)
        assertThat(repo.estimate(row())!!.categories[GradeCategory.SURFACE]).isEqualTo(4)
        assertThat(row().gradeLikely).isEqualTo(5) // crease 4, the rest clearly better: one above

        val backups = BackupRepository(ApplicationProvider.getApplicationContext(), db, clock, Dispatchers.Unconfined)
        val file = backups.decode(backups.encode(backups.build()))
        backups.restore(file)
        val restored = repo.observeAll().first().single().preGrade
        assertThat(StoredUserEdits.decode(restored.userEdits).flaws()).containsExactly(crease)

        repo.removeFlaw(restored.id, crease)
        assertThat(repo.observe(restored.id).first()!!.preGrade.gradeLikely).isEqualTo(7)
    }

    /** Two possible marks on the front, each with two crops; the rest of the card checked. */
    private fun surface(): SurfaceResult {
        val marks = listOf(SurfaceMark(24.6, 53.3, 2.0, 165.0, 4.7, 6), SurfaceMark(40.0, 70.0, 1.6, 90.0, 4.1, 3))
        val crops = marks.map { List(2) { noisy(140, 140) } }
        val unchecked = BooleanArray(SurfaceResult.GRID_W * SurfaceResult.GRID_H) { i -> i % SurfaceResult.GRID_W < 4 }
        return SurfaceResult(marks, 32, unchecked, crops)
    }

    @Test
    fun `the surface check's possible marks are saved with their crops, and count only once confirmed`() = runTest {
        val found = surface()
        val id = repo.save(SideResult(front, noisy(), surface = found), SideResult(Centering(2.0, 2.0, 2.5, 1.5, 0.9), noisy()))
        found.release()
        val row = repo.observe(id).first()!!.preGrade
        val stored = StoredSurface.decode(row.surface)!!
        assertThat(stored.front!!.marks().map { it.xMm }).containsExactly(24.6, 40.0).inOrder()
        assertThat(stored.front!!.frames).isEqualTo(32)
        assertThat(stored.front!!.uncheckedCells()[0]).isTrue()
        assertThat(stored.front!!.uncheckedCells()[10]).isFalse()
        assertThat(stored.back).isNull()
        assertThat(repo.surfaceCrops(row, CardFace.FRONT, 0)).hasSize(2)
        // the crops fit in the pictures' budget
        assertThat(repo.imageDir(row.imageKey).listFiles()!!.sumOf { it.length() }).isAtMost(ResultImages.BUDGET_BYTES)

        // checked, nothing confirmed: Surface 9
        assertThat(repo.estimate(row)!!.categories[GradeCategory.SURFACE]).isEqualTo(9)

        // a confirmed light dent: Surface 7; the other mark isn't a flaw
        repo.answerSurfaceMark(id, SurfaceAnswer(CardFace.FRONT, 0, SurfaceVerdict.FLAW, FlawType.DENT, FlawSeverity.LIGHT))
        repo.answerSurfaceMark(id, SurfaceAnswer(CardFace.FRONT, 1, SurfaceVerdict.NOT_A_FLAW))
        val answered = repo.observe(id).first()!!.preGrade
        assertThat(repo.estimate(answered)!!.categories[GradeCategory.SURFACE]).isEqualTo(7)
        assertThat(answered.gradeLikely).isEqualTo(repo.estimate(answered)!!.likely)

        // changing the answer replaces it; undo takes it back
        repo.answerSurfaceMark(id, SurfaceAnswer(CardFace.FRONT, 0, SurfaceVerdict.FLAW, FlawType.SCRATCH, FlawSeverity.LIGHT))
        assertThat(repo.estimate(repo.observe(id).first()!!.preGrade)!!.categories[GradeCategory.SURFACE]).isEqualTo(8)
        repo.clearSurfaceAnswer(id, CardFace.FRONT, 0)
        val undone = repo.observe(id).first()!!.preGrade
        assertThat(StoredUserEdits.decode(undone.userEdits).surfaceAnswers().map { it.mark }).containsExactly(1)
        assertThat(repo.estimate(undone)!!.categories[GradeCategory.SURFACE]).isEqualTo(9)
    }

    @Test
    fun `a new back's marks on remembered spots are saved as seen before, the rest wait to be checked`() = runTest {
        // the back was recorded upside down: its first mark sits on the remembered spot turned round
        val spots = listOf(app.slabless.grading.RememberedSpot(63.0 - 24.0, 88.0 - 53.0, 160.0, 3, 1L))
        val remembering = PreGradeRepository(db, tmp.newFolder("pregrades-remembered"), clock, Dispatchers.Unconfined, rememberedSpots = { spots })
        val found = surface()
        val onFront = surface()
        val id = remembering.save(SideResult(front, noisy(), surface = onFront), SideResult(Centering(2.0, 2.0, 2.5, 1.5, 0.9), noisy(), surface = found))
        found.release(); onFront.release()
        val row = remembering.observe(id).first()!!.preGrade
        val answers = StoredUserEdits.decode(row.userEdits).surfaceAnswers()
        // fronts are never matched
        assertThat(answers).containsExactly(SurfaceAnswer(CardFace.BACK, 0, SurfaceVerdict.NOT_A_FLAW, remembered = true))
        assertThat(remembering.estimate(row)!!.categories[GradeCategory.SURFACE]).isEqualTo(9)
        // checking it anyway replaces the app's answer
        remembering.answerSurfaceMark(id, SurfaceAnswer(CardFace.BACK, 0, SurfaceVerdict.FLAW, FlawType.SCRATCH, FlawSeverity.LIGHT))
        val checked = remembering.observe(id).first()!!.preGrade
        assertThat(StoredUserEdits.decode(checked.userEdits).surfaceAnswers().single().remembered).isFalse()
        assertThat(remembering.estimate(checked)!!.categories[GradeCategory.SURFACE]).isEqualTo(8)
    }

    @Test
    fun `pre-grades from before the surface check have no Surface grade, and backups keep the marks`() = runTest {
        val old = repo.save(SideResult(front, noisy()), back = null)
        assertThat(repo.estimate(repo.observe(old).first()!!.preGrade)!!.categories[GradeCategory.SURFACE]).isNull()

        val found = surface()
        val id = repo.save(SideResult(front, noisy(), surface = found), back = null)
        found.release()
        repo.answerSurfaceMark(id, SurfaceAnswer(CardFace.FRONT, 0, SurfaceVerdict.UNSURE))
        val backups = BackupRepository(ApplicationProvider.getApplicationContext(), db, clock, Dispatchers.Unconfined)
        val file = backups.build()
        val saved = file.preGrades.single { it.imageKey == repo.observe(id).first()!!.preGrade.imageKey }
        assertThat(StoredSurface.decode(saved.surface)!!.front!!.marks()).hasSize(2)
        assertThat(file.version).isEqualTo(BackupFile.CURRENT_VERSION)
    }
}

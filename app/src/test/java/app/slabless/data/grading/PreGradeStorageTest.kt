package app.slabless.data.grading

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.slabless.data.backup.BackupRepository
import app.slabless.data.collection.CollectionRepository
import app.slabless.grading.Centering
import app.slabless.grading.OpenCvTestSupport
import app.slabless.grading.ResultImages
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
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.opencv.core.Core
import org.opencv.core.CvType
import org.opencv.core.Mat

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
}

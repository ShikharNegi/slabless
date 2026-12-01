package app.slabless.data.grading

import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.slabless.data.cards.CardLookup
import app.slabless.data.cards.LookupResult
import app.slabless.data.collection.CollectionRepository
import app.slabless.data.db.entity.CardLinkStatus
import app.slabless.grading.CardFace
import app.slabless.grading.OpenCvTestSupport
import app.slabless.grading.SyntheticCard
import app.slabless.scan.CollectorNumber
import app.slabless.scan.ScanReading
import app.slabless.testing.MutableClock
import app.slabless.testing.inMemoryDatabase
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.opencv.core.Mat
import org.opencv.core.Scalar

/** "Check a photo": a gallery photo goes through the one-frame analysis and is saved as a photo check. */
@RunWith(AndroidJUnit4::class)
class PhotoCheckerTest {
    @get:Rule val tmp = TemporaryFolder()
    private val db = inMemoryDatabase()
    private val clock = MutableClock()
    private lateinit var repo: PreGradeRepository
    private var read: List<Mat>? = null

    private val front = Uri.parse("content://photos/front")
    private val back = Uri.parse("content://photos/back")
    private val empty = Uri.parse("content://photos/table")
    private val broken = Uri.parse("content://photos/broken")

    @Before fun setUp() {
        OpenCvTestSupport.load()
        repo = PreGradeRepository(db, tmp.newFolder("pregrades"), clock, Dispatchers.Unconfined)
    }

    @After fun tearDown() = db.close()

    // well centred front (2.5 mm all round) and a back off to one side (3.5 / 1.5 mm)
    private val loader = PhotoLoader { uri ->
        when (uri) {
            front -> SyntheticCard.photo(SyntheticCard.flat(SyntheticCard.Borders(2.5, 2.5, 2.5, 2.5)))
            back -> SyntheticCard.photo(SyntheticCard.back(SyntheticCard.Borders(3.5, 1.5, 2.5, 2.5)))
            empty -> Mat(1080, 1440, org.opencv.core.CvType.CV_8UC3, Scalar(90.0, 110.0, 130.0))
            else -> null
        }
    }

    private fun checker(): PhotoChecker {
        val lookup = object : CardLookup {
            override suspend fun lookup(reading: ScanReading) = LookupResult.NotFound
            override suspend fun cachedMatches(ids: List<String>) = emptyList<app.slabless.data.cards.CardMatch>()
        }
        val linker = PreGradeCardLinker(db, lookup, CollectionRepository(db, clock)) {}
        val reader = CardTextReader { views -> read = views; ScanReading(CollectorNumber("7", "100"), "Leafling") }
        return PhotoChecker(loader, repo, reader, linker)
    }

    @Test
    fun `both sides are measured and saved as a photo check, and the front is read for the card`() = runTest {
        val result = checker().check(front, back) as PhotoCheckResult.Saved
        val row = repo.observe(result.id).first()!!.preGrade
        assertThat(row.fromPhoto).isTrue()
        assertThat(row.hasBack).isTrue()
        assertThat(row.frontCentering()!!.leftMm).isWithin(0.4).of(2.5)
        assertThat(row.backCentering()!!.leftMm).isGreaterThan(row.backCentering()!!.rightMm)
        assertThat(row.gradeLow).isEqualTo(row.gradeHigh) // the centering grade alone
        assertThat(row.closeUps).isNull()
        // the front's picture was read, and what was read is kept to find the card when online
        assertThat(read).hasSize(1)
        assertThat(row.linkStatus).isEqualTo(CardLinkStatus.WAITING)
        assertThat(row.linkNumber).isEqualTo("7")
    }

    @Test
    fun `started from a card page, the photo check is linked to that card and nothing is read`() = runTest {
        db.cardDao().insertIfAbsent(app.slabless.testing.card(id = "me01-007", name = "Leafling"))
        val result = checker().check(front, null, cardId = "me01-007") as PhotoCheckResult.Saved
        val row = repo.observe(result.id).first()!!.preGrade
        assertThat(row.linkStatus).isEqualTo(CardLinkStatus.CHOSEN)
        assertThat(row.cardId).isEqualTo("me01-007")
        assertThat(read).isNull()
        // a card no longer stored on the phone: read the photo as usual
        val other = checker().check(front, null, cardId = "gone-001") as PhotoCheckResult.Saved
        assertThat(repo.observe(other.id).first()!!.preGrade.linkStatus).isEqualTo(CardLinkStatus.WAITING)
    }

    @Test
    fun `no card in a photo, or a photo that can't be opened, saves nothing and says which side`() = runTest {
        assertThat(checker().check(empty, null)).isEqualTo(PhotoCheckResult.CardNotFound(CardFace.FRONT))
        assertThat(checker().check(front, empty)).isEqualTo(PhotoCheckResult.CardNotFound(CardFace.BACK))
        assertThat(checker().check(broken, null)).isEqualTo(PhotoCheckResult.Unreadable(CardFace.FRONT))
        assertThat(repo.observeAll().first()).isEmpty()
    }
}

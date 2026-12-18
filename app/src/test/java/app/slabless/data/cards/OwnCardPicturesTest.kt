package app.slabless.data.cards

import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.slabless.data.db.entity.PreGradeEntity
import app.slabless.data.grading.PhotoLoader
import app.slabless.data.grading.PreGradeRepository
import app.slabless.grading.CardGeometry
import app.slabless.grading.OpenCvTestSupport
import app.slabless.grading.ResultImages
import app.slabless.grading.SyntheticCard
import app.slabless.testing.FakeTcgdex
import app.slabless.testing.MutableClock
import app.slabless.testing.card
import app.slabless.testing.inMemoryDatabase
import com.google.common.truth.Truth.assertThat
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.Rect
import org.opencv.core.Scalar
import org.opencv.imgcodecs.Imgcodecs

/** The user's own pictures of cards TCGdex has none for. */
@RunWith(AndroidJUnit4::class)
class OwnCardPicturesTest {
    @get:Rule val tmp = TemporaryFolder()
    private val db = inMemoryDatabase()
    private val clock = MutableClock()
    private lateinit var preGrades: PreGradeRepository
    private lateinit var pictures: OwnCardPictures
    private lateinit var preGradeDir: File

    private val photo = Uri.parse("content://photos/card")
    private val table = Uri.parse("content://photos/table")
    private val loader = PhotoLoader { uri ->
        when (uri) {
            photo -> SyntheticCard.photo(SyntheticCard.flat(SyntheticCard.Borders(2.5, 2.5, 2.5, 2.5)))
            table -> Mat(1080, 1440, CvType.CV_8UC3, Scalar(90.0, 110.0, 130.0))
            else -> null
        }
    }

    /** A promo with no TCGdex picture. */
    private val promo = card("mep-005", name = "Promo card", setId = "mep", number = "005", total = null).copy(imageSmallUrl = null)

    @Before fun setUp() {
        OpenCvTestSupport.load()
        preGradeDir = tmp.newFolder("pregrades")
        preGrades = PreGradeRepository(db, preGradeDir, clock, Dispatchers.Unconfined)
        pictures = OwnCardPictures(db, tmp.newFolder("card-pictures"), tmp.newFolder("preview"), preGrades, loader, clock, Dispatchers.Unconfined)
    }

    @After fun tearDown() = db.close()

    /** A pre-grade of [cardId] whose saved front is the card (white) in 8 mm of table (red), saved at 1100 px tall. */
    private suspend fun preGradeOf(cardId: String?, key: String = "pg"): Long {
        val framed = Mat(CardGeometry.FRAMED_HEIGHT_PX, CardGeometry.FRAMED_WIDTH_PX, CvType.CV_8UC3, Scalar(0.0, 0.0, 200.0))
        Mat(framed, Rect(CardGeometry.MARGIN_PX, CardGeometry.MARGIN_PX, CardGeometry.WIDTH_PX, CardGeometry.HEIGHT_PX)).setTo(Scalar(255.0, 255.0, 255.0))
        val scaled = Mat()
        org.opencv.imgproc.Imgproc.resize(framed, scaled, org.opencv.core.Size(1100.0 * CardGeometry.FRAMED_WIDTH_PX / CardGeometry.FRAMED_HEIGHT_PX, 1100.0))
        File(preGradeDir, key).mkdirs()
        Imgcodecs.imwrite(File(File(preGradeDir, key), ResultImages.FRONT).path, scaled)
        return db.preGradeDao().insert(PreGradeEntity(imageKey = key, createdAt = clock.millis(), cardId = cardId, frontLeft = 250, frontRight = 250, frontTop = 250, frontBottom = 250))
    }

    private fun stored(name: String?): Mat = Imgcodecs.imread(pictures.file(name!!).path)

    @Test
    fun `a pre-grade's front becomes the picture of a card that has none, cut to just the card`() = runTest {
        db.cardDao().insertIfAbsent(promo)
        val id = preGradeOf("mep-005")
        assertThat(pictures.fromPreGrade("mep-005", id)).isTrue()

        val card = db.cardDao().getById("mep-005")!!
        assertThat(card.showsOwnPicture).isTrue()
        assertThat(card.smallPicture).isEqualTo("own-picture:${card.ownPicture}")
        val picture = stored(card.ownPicture)
        assertThat(picture.height()).isEqualTo(CardGeometry.HEIGHT_PX)
        assertThat(picture.width().toDouble()).isWithin(3.0).of(CardGeometry.WIDTH_PX.toDouble())
        // no table left at the edges
        val corner = picture.get(2, 2)
        assertThat(corner[2]).isGreaterThan(200.0)
        assertThat(corner[1]).isGreaterThan(200.0)
    }

    @Test
    fun `a card with a TCGdex picture, or whose picture the user removed, doesn't take one`() = runTest {
        db.cardDao().insertIfAbsent(card("s1-7"))
        assertThat(pictures.fromPreGrade("s1-7", preGradeOf("s1-7", "a"))).isFalse()

        db.cardDao().insertIfAbsent(promo)
        pictures.remove("mep-005")
        assertThat(pictures.fromPreGrade("mep-005", preGradeOf("mep-005", "b"))).isFalse()
        assertThat(db.cardDao().getById("mep-005")!!.smallPicture).isNull()
        // choosing it on the card page still works
        assertThat(pictures.useFromPreGrade("mep-005", preGradeOf("mep-005", "c"))).isTrue()
        assertThat(db.cardDao().getById("mep-005")!!.showsOwnPicture).isTrue()
    }

    @Test
    fun `cards linked to a pre-grade pick up its picture by themselves`() = runTest {
        db.cardDao().insertIfAbsent(promo)
        val id = preGradeOf(null)
        val watching = backgroundScope.launch(Dispatchers.Default) { pictures.adoptPreGradePictures() }
        db.preGradeDao().setLink(id, "mep-005", app.slabless.data.db.entity.CardLinkStatus.FOUND, null, null)
        withContext(Dispatchers.Default) {
            withTimeout(10_000) { while (db.cardDao().getById("mep-005")!!.ownPicture == null) delay(20) }
        }
        watching.cancel()
        assertThat(pictures.file(db.cardDao().getById("mep-005")!!.ownPicture!!).exists()).isTrue()
    }

    @Test
    fun `a photo is straightened, waits for Use this picture, and replaces the old one`() = runTest {
        db.cardDao().insertIfAbsent(promo)
        pictures.fromPreGrade("mep-005", preGradeOf("mep-005"))
        val old = db.cardDao().getById("mep-005")!!.ownPicture!!

        val prepared = pictures.prepare(photo) as PreparedPicture.Ready
        val straightened = Imgcodecs.imread(prepared.file.path)
        assertThat(straightened.height()).isEqualTo(CardGeometry.HEIGHT_PX)
        assertThat(db.cardDao().getById("mep-005")!!.ownPicture).isEqualTo(old) // nothing changes until it's used

        clock.instant = clock.instant.plusSeconds(1)
        pictures.use("mep-005", prepared.file)
        val now = db.cardDao().getById("mep-005")!!.ownPicture!!
        assertThat(now).isNotEqualTo(old)
        assertThat(pictures.file(now).exists()).isTrue()
        assertThat(pictures.file(old).exists()).isFalse()
        assertThat(prepared.file.exists()).isFalse()
    }

    @Test
    fun `a photo without a card, or one that can't be opened, is said so`() = runTest {
        assertThat(pictures.prepare(table)).isEqualTo(PreparedPicture.CardNotFound)
        assertThat(pictures.prepare(Uri.parse("content://photos/broken"))).isEqualTo(PreparedPicture.Unreadable)
    }

    @Test
    fun `once TCGdex has a picture, it replaces the user's and the file goes at the next clean-up`() = runTest {
        val tcgdex = FakeTcgdex()
        try {
            val api = tcgdex.api()
            val cache = CardCache(db, SetRepository(api, db.setDao(), clock), clock)
            tcgdex.routes["cards/mep-005"] = 200 to FakeTcgdex.card("mep-005", "005", "Promo card", "mep", "Promos", null, image = null)
            cache.store(listOf(api.card("mep-005")))
            pictures.fromPreGrade("mep-005", preGradeOf("mep-005"))
            val name = db.cardDao().getById("mep-005")!!.ownPicture!!

            // re-read without a picture: the user's stays
            cache.store(listOf(api.card("mep-005")))
            assertThat(db.cardDao().getById("mep-005")!!.ownPicture).isEqualTo(name)

            tcgdex.routes["cards/mep-005"] = 200 to FakeTcgdex.card("mep-005", "005", "Promo card", "mep", "Promos", null)
            cache.store(listOf(api.card("mep-005")))
            val card = db.cardDao().getById("mep-005")!!
            assertThat(card.ownPicture).isNull()
            assertThat(card.smallPicture).endsWith("/low.webp")

            pictures.cleanUp()
            assertThat(pictures.file(name).exists()).isFalse()
        } finally {
            tcgdex.close()
        }
    }

    @Test
    fun `clean-up forgets pictures whose file is gone`() = runTest {
        db.cardDao().insertIfAbsent(promo)
        db.cardDao().setOwnPicture("mep-005", "gone.jpg")
        pictures.cleanUp()
        assertThat(db.cardDao().getById("mep-005")!!.ownPicture).isNull()
    }

    /** A camera frame as CameraX gives it: the card photo turned sideways (sensor landscape), in YUV with half-size chroma. */
    private fun sidewaysFrame(): app.slabless.scan.GrayFrame {
        val upright = SyntheticCard.photo(SyntheticCard.flat(SyntheticCard.Borders(2.5, 2.5, 2.5, 2.5)))
        val sideways = Mat().also { org.opencv.core.Core.rotate(upright, it, org.opencv.core.Core.ROTATE_90_COUNTERCLOCKWISE) }
        val ycrcb = Mat().also { org.opencv.imgproc.Imgproc.cvtColor(sideways, it, org.opencv.imgproc.Imgproc.COLOR_BGR2YCrCb) }
        val planes = ArrayList<Mat>().also { org.opencv.core.Core.split(ycrcb, it) }
        fun bytes(m: Mat) = ByteArray(m.rows() * m.cols()).also { m.get(0, 0, it) }
        fun half(m: Mat) = Mat().also { org.opencv.imgproc.Imgproc.resize(m, it, org.opencv.core.Size((m.cols() + 1) / 2.0, (m.rows() + 1) / 2.0)) }
        return app.slabless.scan.GrayFrame(
            sideways.cols(), sideways.rows(), bytes(planes[0]), u = bytes(half(planes[2])), v = bytes(half(planes[1])), rotationDegrees = 90,
        )
    }

    @Test
    fun `a scanned card with no picture gets the camera's view of it, upright and cut to the card`() = runTest {
        db.cardDao().insertIfAbsent(promo)
        assertThat(pictures.fromScan("mep-005", sidewaysFrame())).isTrue()
        val name = db.cardDao().getById("mep-005")!!.ownPicture!!
        assertThat(name).startsWith(OwnCardPictures.SCAN_PREFIX)
        val saved = stored(name)
        // portrait, the card's own shape (63 x 88)
        assertThat(saved.height().toDouble() / saved.width()).isWithin(0.05).of(88.0 / 63.0)
    }

    @Test
    fun `a scan never replaces a picture the card has`() = runTest {
        db.cardDao().insertIfAbsent(promo.copy(ownPicture = "mine.jpg"))
        assertThat(pictures.fromScan("mep-005", sidewaysFrame())).isFalse()
        db.cardDao().insertIfAbsent(card("s1-7", setId = "s1", number = "7"))
        assertThat(pictures.fromScan("s1-7", sidewaysFrame())).isFalse()
        assertThat(db.cardDao().getById("mep-005")!!.ownPicture).isEqualTo("mine.jpg")
    }
}

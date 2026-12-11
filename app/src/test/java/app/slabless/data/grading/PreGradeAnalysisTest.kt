package app.slabless.data.grading

import android.Manifest
import android.app.Application
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.work.ForegroundInfo
import androidx.work.ListenableWorker
import androidx.work.WorkerFactory
import androidx.work.WorkerParameters
import androidx.work.testing.TestListenableWorkerBuilder
import androidx.work.workDataOf
import app.slabless.data.backup.BackupRepository
import app.slabless.data.db.entity.PreGradeStatus
import app.slabless.grading.CardCorner
import app.slabless.grading.CardFace
import app.slabless.grading.CardGeometry
import app.slabless.grading.Centering
import app.slabless.grading.FlawMap
import app.slabless.grading.FlawMark
import app.slabless.grading.MarkKind
import app.slabless.grading.OpenCvTestSupport
import app.slabless.grading.ResultImages
import app.slabless.testing.MutableClock
import app.slabless.testing.inMemoryDatabase
import com.google.common.truth.Truth.assertThat
import com.google.common.util.concurrent.Futures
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
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.Scalar
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
class PreGradeAnalysisTest {
    @get:Rule val tmp = TemporaryFolder()
    private val db = inMemoryDatabase()
    private val clock = MutableClock()
    private lateinit var repo: PreGradeRepository
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val notifications = PreGradeNotifications(context)

    @Before
    fun setUp() {
        OpenCvTestSupport.load()
        repo = PreGradeRepository(db, tmp.newFolder("pregrades"), clock, Dispatchers.Unconfined)
        shadowOf(context as Application).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
    }

    @After fun tearDown() = db.close()

    private val centred = Centering(2.5, 2.5, 2.5, 2.5, 1.0)
    private val chip = FlawMap(listOf(FlawMark(MarkKind.PERSISTENT, 0.3, 0.3, 1.5, 1.5, 1.7, contrast = 43.0)), 0.0)

    private fun framed(): Mat = Mat(CardGeometry.FRAMED_HEIGHT_PX, CardGeometry.FRAMED_WIDTH_PX, CvType.CV_8UC3, Scalar(90.0, 90.0, 220.0))

    /** A detailed check handed over with close-ups of the front's top left and the back's top right. */
    private suspend fun handOver(): Long {
        val cache = tmp.newFolder()
        val closeUps = listOf(
            PendingCloseUp(CardFace.FRONT, CardCorner.TOP_LEFT, File(cache, "scan_1_front_q1.mp4").apply { writeText("a") }),
            PendingCloseUp(CardFace.BACK, CardCorner.TOP_RIGHT, File(cache, "scan_2_back_q2.mp4").apply { writeText("b") }),
        )
        return repo.saveForAnalysis(SideResult(centred, framed()), SideResult(centred, framed()), closeUps)
    }

    private val analysed = mutableListOf<Triple<CardFace?, CardCorner, File?>>()
    private var failWith: Throwable? = null

    /** Finds the chip on the front's top left; the back's close-up couldn't be lined up. */
    private val fakeCloseUps = CloseUpVideos { video, quarter, centering, picture ->
        failWith?.let { throw it }
        check(centering.leftMm > 0)
        check(video.exists()) // the worker deletes videos, not the analyzer
        val front = "_front_" in video.name
        analysed += Triple(if (front) CardFace.FRONT else CardFace.BACK, quarter, picture)
        if (front) chip else null
    }

    /** What the worker asked WorkManager to show as a foreground service. */
    private val foregrounds = mutableListOf<ForegroundInfo>()

    private fun worker(id: Long, attempt: Int = 0) = TestListenableWorkerBuilder<PreGradeAnalysisWorker>(context)
        .setInputData(workDataOf(PreGradeAnalysisWorker.KEY_ID to id))
        .setRunAttemptCount(attempt)
        .setForegroundUpdater { _, _, info ->
            foregrounds += info
            Futures.immediateFuture(null)
        }
        .setWorkerFactory(object : WorkerFactory() {
            override fun createWorker(appContext: Context, workerClassName: String, workerParameters: WorkerParameters): ListenableWorker =
                PreGradeAnalysisWorker(appContext, workerParameters, repo, fakeCloseUps, notifications, clock) {}
        })
        .build()

    private fun posted() = shadowOf(context.getSystemService(NotificationManager::class.java)).allNotifications

    @Test
    fun `a handed-over detailed check waits for its analysis, with its videos out of the cache`() = runTest {
        val id = handOver()
        val row = repo.get(id)!!
        assertThat(row.status).isEqualTo(PreGradeStatus.ANALYSING)
        assertThat(row.seen).isFalse()
        assertThat(row.analysisTotal).isEqualTo(2)
        assertThat(row.gradeLikely).isNull()
        val pending = repo.pendingCloseUps(row)
        assertThat(pending.map { it.face to it.quarter }).containsExactly(CardFace.FRONT to CardCorner.TOP_LEFT, CardFace.BACK to CardCorner.TOP_RIGHT).inOrder()
        assertThat(pending.all { it.video.parentFile == repo.videoDir(row.imageKey) }).isTrue()
        assertThat(pending.map { it.video.name }).containsExactly("scan_1_front_q1.mp4", "scan_2_back_q2.mp4").inOrder() // debug copies keep the recording's name
        // not in backups while it depends on videos on this phone
        val backups = BackupRepository(context, db, clock, Dispatchers.Unconfined)
        assertThat(backups.build().preGrades).isEmpty()
    }

    @Test
    fun `the worker analyses each close-up, saves the estimate, deletes the videos and notifies`() = runTest {
        val id = handOver()
        assertThat(worker(id).doWork()).isEqualTo(ListenableWorker.Result.success())
        val row = repo.get(id)!!
        assertThat(row.status).isEqualTo(PreGradeStatus.READY)
        assertThat(row.seen).isFalse() // "NEW" until opened
        assertThat(row.analysisDone).isEqualTo(2)
        assertThat(StoredCloseUps.decode(row.closeUps)!!.toMaps()).isEqualTo(mapOf((CardFace.FRONT to CardCorner.TOP_LEFT) to chip))
        // a stark chip: corner 7, so most likely 8 (range 8–9)
        assertThat(Triple(row.gradeLow, row.gradeLikely, row.gradeHigh)).isEqualTo(Triple(8, 8, 9))
        assertThat(repo.videoDir(row.imageKey).exists()).isFalse()
        // each close-up was matched against its own side's saved picture
        assertThat(analysed.map { it.first to it.second }).containsExactly(CardFace.FRONT to CardCorner.TOP_LEFT, CardFace.BACK to CardCorner.TOP_RIGHT).inOrder()
        assertThat(analysed[0].third!!.name).isEqualTo(ResultImages.FRONT)
        assertThat(analysed[1].third!!.name).isEqualTo(ResultImages.BACK)
        val ready = posted().single()
        assertThat(ready.extras.getString("android.title")).isEqualTo("Pre-grade ready: estimated 8–9")
        assertThat(ready.extras.getCharSequence("android.text").toString()).startsWith("Most likely 8.")

        repo.markSeen(id)
        assertThat(repo.get(id)!!.seen).isTrue()
    }

    @Test
    fun `on Android 15+ it runs as a media-processing foreground service with a progress notification`() = runTest {
        val id = handOver()
        worker(id).doWork()
        assertThat(foregrounds).isNotEmpty()
        assertThat(foregrounds.map { it.foregroundServiceType }.toSet()).containsExactly(ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROCESSING)
        assertThat(foregrounds.last().notification.extras.getCharSequence("android.text").toString()).startsWith("Close-ups 2 of 2")
    }

    @Test
    @Config(sdk = [33])
    fun `on Android 14 and older it runs as plain background work, and still finishes and notifies`() = runTest {
        val id = handOver()
        assertThat(worker(id).doWork()).isEqualTo(ListenableWorker.Result.success())
        assertThat(foregrounds).isEmpty()
        assertThat(repo.get(id)!!.status).isEqualTo(PreGradeStatus.READY)
        assertThat(posted().single().extras.getString("android.title")).isEqualTo("Pre-grade ready: estimated 8–9")
    }

    @Test
    fun `no notification while the user watches the progress screen`() = runTest {
        val id = handOver()
        notifications.watching += id
        worker(id).doWork()
        assertThat(posted()).isEmpty()
    }

    @Test
    fun `a failure is retried, then marked failed with the videos kept, and can be tried again`() = runTest {
        val id = handOver()
        failWith = OutOfMemoryError("4K frames")
        assertThat(worker(id, attempt = 0).doWork()).isEqualTo(ListenableWorker.Result.retry())
        assertThat(repo.get(id)!!.status).isEqualTo(PreGradeStatus.ANALYSING)
        assertThat(worker(id, attempt = 2).doWork()).isEqualTo(ListenableWorker.Result.failure())
        val failed = repo.get(id)!!
        assertThat(failed.status).isEqualTo(PreGradeStatus.FAILED)
        assertThat(repo.pendingCloseUps(failed)).hasSize(2)
        assertThat(posted().single().extras.getString("android.title")).isEqualTo("Pre-grade couldn't finish")

        // "Try again"
        failWith = null
        repo.startAnalysis(id)
        assertThat(worker(id).doWork()).isEqualTo(ListenableWorker.Result.success())
        assertThat(repo.get(id)!!.status).isEqualTo(PreGradeStatus.READY)
    }

    @Test
    fun `failed analyses are kept for 2 days, then saved as what was measured`() = runTest {
        val id = handOver()
        repo.markFailed(id)
        clock.advanceDays(1)
        repo.expireFailed()
        assertThat(repo.get(id)!!.status).isEqualTo(PreGradeStatus.FAILED)
        clock.advanceDays(2)
        repo.expireFailed()
        val row = repo.get(id)!!
        assertThat(row.status).isEqualTo(PreGradeStatus.READY)
        assertThat(repo.videoDir(row.imageKey).exists()).isFalse()
        assertThat(row.closeUpCorners()).isEmpty() // detailed, but no close-up analysed
        assertThat(row.gradeLikely).isNotNull()
    }

    @Test
    fun `deleting a pre-grade that's still analysing removes its videos, and the worker then does nothing`() = runTest {
        val id = handOver()
        val key = repo.get(id)!!.imageKey
        repo.delete(id)
        assertThat(repo.videoDir(key).exists()).isFalse()
        assertThat(worker(id).doWork()).isEqualTo(ListenableWorker.Result.success())
        assertThat(analysed).isEmpty()
    }

    @Test
    fun `minutes left come from how long the close-ups so far took`() {
        assertThat(PreGradeAnalysisText.estimateMinutes(0, 60_000, done = 2, total = 8)).isEqualTo(3) // 30 s each, 6 to go
        assertThat(PreGradeAnalysisText.estimateMinutes(0, 60_000, done = 0, total = 8)).isNull()
        assertThat(PreGradeAnalysisText.minutesLeft(1)).isEqualTo("about 1 min left")
    }

    @Test
    fun `migrated and restored pre-grades are finished ones`() = runTest {
        val id = repo.save(SideResult(centred, null), back = null)
        val row = repo.observe(id).first()!!.preGrade
        assertThat(row.status).isEqualTo(PreGradeStatus.READY)
        assertThat(row.seen).isTrue()
    }
}

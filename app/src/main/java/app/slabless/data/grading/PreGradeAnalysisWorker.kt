package app.slabless.data.grading

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.BackoffPolicy
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import app.slabless.data.db.entity.PreGradeStatus
import app.slabless.grading.CardCorner
import app.slabless.grading.CardFace
import app.slabless.grading.CardGeometry
import app.slabless.grading.FlawMap
import app.slabless.grading.ReportContent
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import dagger.hilt.android.qualifiers.ApplicationContext
import java.time.Clock
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import kotlinx.coroutines.CancellationException

/** Queues the background analysis of a saved pre-grade. An interface so the flow can be tested without WorkManager. */
fun interface PreGradeAnalysisQueue {
    fun enqueue(id: Long)
}

/**
 * Analyses a detailed check's close-ups after the user has left the recording screen ([PreGradeRepository.saveForAnalysis]
 * saved the sides and moved the videos aside). WorkManager keeps the job across the app being closed or
 * the phone restarting. On Android 15+ it runs as a foreground service (type media processing) with an ongoing
 * notification, so Android lets it finish after the user leaves the app; older versions have no fitting type, so
 * there it is ordinary background work, which Android may stop and WorkManager runs again
 * ([PreGradeNotifications.runsAsForegroundService]). Close-ups are analysed one at a time: each holds 4K frames.
 * When done: the findings and estimate are saved, the videos deleted and "ready" notified. A failure is
 * retried twice; then the pre-grade is marked failed and its videos kept for 2 days ("Try again").
 */
@HiltWorker
class PreGradeAnalysisWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val repository: PreGradeRepository,
    private val closeUps: CloseUpVideos,
    private val notifications: PreGradeNotifications,
    private val clock: Clock,
    private val linkScheduler: PreGradeLinkScheduler,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val id = inputData.getLong(KEY_ID, -1)
        val row = repository.get(id) ?: return Result.success() // deleted meanwhile
        if (row.status != PreGradeStatus.ANALYSING) return Result.success()
        val pending = repository.pendingCloseUps(row)
        repository.startAnalysis(id)
        val started = clock.millis()
        foreground(id, 0, pending.size, started)
        return try {
            val maps = HashMap<Pair<CardFace, CardCorner>, FlawMap>()
            for ((i, p) in pending.withIndex()) {
                val centering = (if (p.face == CardFace.FRONT) row.frontCentering() else row.backCentering()) ?: continue
                // the side's saved picture, to place each frame by the card's print (only the current framing)
                val picture = repository.sideImage(row, back = p.face == CardFace.BACK)?.takeIf { it.margin == CardGeometry.MARGIN_PX }?.file
                closeUps.analyze(p.video, p.quarter, centering, picture)?.let { maps[p.face to p.quarter] = it }
                repository.setAnalysisProgress(id, i + 1)
                foreground(id, i + 1, pending.size, started)
            }
            repository.finishAnalysis(id, maps)
            linkScheduler.scheduleLink() // a full-art front can now be measured on its print
            repository.get(id)?.let { done ->
                val e = repository.estimate(done)
                notifications.ready(id, e?.let { ReportContent.range(it) }, e?.let { readyDetail(it) })
            }
            Result.success()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            if (runAttemptCount + 1 >= MAX_ATTEMPTS) {
                repository.markFailed(id)
                notifications.failed(id)
                Result.failure()
            } else {
                Result.retry()
            }
        }
    }

    /** Shows (or updates) the ongoing notification on Android 15+; Android can refuse to start it from the background (a retry). */
    private suspend fun foreground(id: Long, done: Int, total: Int, started: Long) {
        if (!PreGradeNotifications.runsAsForegroundService()) return
        try {
            setForeground(notifications.progress(id, done, total, PreGradeAnalysisText.estimateMinutes(started, clock.millis(), done, total)))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // runs on as ordinary background work
        }
    }

    private fun readyDetail(e: app.slabless.grading.GradeEstimate): String =
        "Most likely ${e.likely}." + (e.reasons.firstOrNull()?.let { " ${it.text}." } ?: " Nothing flagged.")

    companion object {
        const val KEY_ID = "pre_grade_id"
        const val MAX_ATTEMPTS = 3
        fun uniqueName(id: Long) = "pregrade-analysis-$id"
    }
}

class WorkManagerPreGradeAnalysisQueue @Inject constructor(@ApplicationContext private val context: Context) : PreGradeAnalysisQueue {
    override fun enqueue(id: Long) {
        val request = OneTimeWorkRequestBuilder<PreGradeAnalysisWorker>()
            .setInputData(workDataOf(PreGradeAnalysisWorker.KEY_ID to id))
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .build()
        // one job per pre-grade; queuing it again while it runs (start-up check) changes nothing
        WorkManager.getInstance(context).enqueueUniqueWork(PreGradeAnalysisWorker.uniqueName(id), ExistingWorkPolicy.KEEP, request)
    }
}

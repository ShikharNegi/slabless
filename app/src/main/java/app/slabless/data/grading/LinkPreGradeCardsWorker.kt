package app.slabless.data.grading

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.concurrent.TimeUnit
import javax.inject.Inject

/**
 * Looks up what was read on pre-graded cards ([PreGradeCardLinker.resolveAll]). WorkManager starts it
 * only when the phone has a connection (usually within seconds), and keeps it across restarts, so a
 * pre-grade made offline is linked by itself later. Full-art fronts are then measured again ([PreGradePrintCentering]).
 */
@HiltWorker
class LinkPreGradeCardsWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val linker: PreGradeCardLinker,
    private val printCentering: PreGradePrintCentering,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val linked = linker.resolveAll() == PreGradeCardLinker.Outcome.DONE
        val measured = printCentering.measureLinked()
        return if (linked && measured) Result.success() else Result.retry()
    }

    companion object {
        const val UNIQUE_NAME = "link-pre-grade-cards"
    }
}

class WorkManagerPreGradeLinkScheduler @Inject constructor(
    @ApplicationContext private val context: Context,
) : PreGradeLinkScheduler {
    override fun scheduleLink() {
        val request = OneTimeWorkRequestBuilder<LinkPreGradeCardsWorker>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .build()
        // one queue: a new request runs after any in-flight one, so no reading is skipped
        WorkManager.getInstance(context)
            .enqueueUniqueWork(LinkPreGradeCardsWorker.UNIQUE_NAME, ExistingWorkPolicy.APPEND_OR_REPLACE, request)
    }
}

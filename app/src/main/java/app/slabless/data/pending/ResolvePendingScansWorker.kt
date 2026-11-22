package app.slabless.data.pending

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
 * Background job that resolves pending scans. WorkManager only starts it when the device
 * has a connection, and keeps it across app restarts and reboots.
 */
@HiltWorker
class ResolvePendingScansWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val repository: PendingScanRepository,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result = when (repository.resolveAll()) {
        PendingScanRepository.Outcome.DONE -> Result.success()
        PendingScanRepository.Outcome.RETRY_LATER -> Result.retry()
    }

    companion object {
        const val UNIQUE_NAME = "resolve-pending-scans"
    }
}

class WorkManagerPendingScanScheduler @Inject constructor(
    @ApplicationContext private val context: Context,
) : PendingScanScheduler {
    override fun scheduleResolve() {
        val request = OneTimeWorkRequestBuilder<ResolvePendingScansWorker>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .build()
        // One queue: a new request runs after any in-flight one, so no scan is skipped.
        WorkManager.getInstance(context)
            .enqueueUniqueWork(ResolvePendingScansWorker.UNIQUE_NAME, ExistingWorkPolicy.APPEND_OR_REPLACE, request)
    }
}

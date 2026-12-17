package app.slabless.data.prices

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.concurrent.TimeUnit
import javax.inject.Inject

/**
 * Daily background price refresh. Android decides the exact time (it batches background
 * work to save battery); it only runs with a connection and when the battery isn't low.
 */
@HiltWorker
class PriceRefreshWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val refresh: PriceRefreshRepository,
    private val names: app.slabless.data.cards.CardNames,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result = when (refresh.refreshStale().outcome) {
        RefreshResult.Outcome.DONE -> {
            names.fillMissing() // names as printed, for copies in other languages added while offline
            Result.success()
        }
        RefreshResult.Outcome.OFFLINE, RefreshResult.Outcome.SERVER_UNAVAILABLE -> Result.retry()
    }

    companion object {
        const val UNIQUE_NAME = "daily-price-refresh"
    }
}

fun interface PriceRefreshScheduler {
    fun scheduleDaily()
}

class WorkManagerPriceRefreshScheduler @Inject constructor(
    @ApplicationContext private val context: Context,
) : PriceRefreshScheduler {
    override fun scheduleDaily() {
        val request = PeriodicWorkRequestBuilder<PriceRefreshWorker>(1, TimeUnit.DAYS)
            .setConstraints(
                Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.CONNECTED)
                    .setRequiresBatteryNotLow(true)
                    .build(),
            )
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.MINUTES)
            .build()
        // KEEP: calling this at every app start doesn't reset the existing schedule.
        WorkManager.getInstance(context)
            .enqueueUniquePeriodicWork(PriceRefreshWorker.UNIQUE_NAME, ExistingPeriodicWorkPolicy.KEEP, request)
    }
}

package app.slabless

import android.app.Application
import androidx.hilt.work.HiltWorkerFactory
import androidx.work.Configuration
import app.slabless.data.grading.RecordingFiles
import app.slabless.data.pending.PendingScanRepository
import app.slabless.data.prices.PriceRefreshScheduler
import app.slabless.di.ApplicationScope
import dagger.hilt.android.HiltAndroidApp
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Application entry point. @HiltAndroidApp generates the root DI container,
 * the Android equivalent of a Spring ApplicationContext.
 *
 * It also supplies WorkManager's configuration so background workers get their
 * dependencies from Hilt (the default initializer is removed in the manifest).
 */
@HiltAndroidApp
class SlablessApp : Application(), Configuration.Provider {

    @Inject lateinit var workerFactory: HiltWorkerFactory
    @Inject lateinit var pendingScans: PendingScanRepository
    @Inject lateinit var priceRefresh: PriceRefreshScheduler
    @Inject @ApplicationScope lateinit var appScope: CoroutineScope

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder().setWorkerFactory(workerFactory).build()

    override fun onCreate() {
        super.onCreate()
        // Safety net: re-queue resolution for any scans saved before the app was closed.
        appScope.launch { pendingScans.scheduleIfNeeded() }
        // Daily price refresh (no-op if already scheduled).
        priceRefresh.scheduleDaily()
        // Remove tilt videos left behind if the app was killed mid-analysis.
        appScope.launch(Dispatchers.IO) { RecordingFiles.deleteStale(cacheDir) }
    }
}

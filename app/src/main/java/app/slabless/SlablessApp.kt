package app.slabless

import app.slabless.data.cards.OwnCardPictures
import android.app.Application
import androidx.hilt.work.HiltWorkerFactory
import androidx.work.Configuration
import app.slabless.data.grading.PreGradeAnalysisQueue
import app.slabless.data.grading.PreGradeCardLinker
import app.slabless.data.grading.PreGradeRepository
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
    @Inject lateinit var preGrades: PreGradeRepository
    @Inject lateinit var analysisQueue: PreGradeAnalysisQueue
    @Inject lateinit var cardLinker: PreGradeCardLinker
    @Inject lateinit var ownPictures: OwnCardPictures
    @Inject @ApplicationScope lateinit var appScope: CoroutineScope
    @Inject lateinit var japanesePictures: app.slabless.data.cards.JapanesePictures

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder().setWorkerFactory(workerFactory).build()

    override fun onCreate() {
        super.onCreate()
        // debug builds: log what the card scanner reads, to tune it on real cards
        if (BuildConfig.DEBUG) app.slabless.scan.DebugScanLog.start(this)
        // Safety net: re-queue resolution for any scans saved before the app was closed.
        appScope.launch { pendingScans.scheduleIfNeeded() }
        // ...and the lookup of pre-graded cards read while offline.
        appScope.launch { cardLinker.scheduleIfNeeded() }
        // Daily price refresh (no-op if already scheduled).
        priceRefresh.scheduleDaily()
        // Remove tilt videos left behind if the app was killed mid-analysis.
        appScope.launch(Dispatchers.IO) { RecordingFiles.deleteStale(cacheDir) }
        appScope.launch {
            // Detailed checks still analysing stay queued (a no-op when their job is already there),
            // and the videos of analyses that failed more than 2 days ago are deleted.
            preGrades.analysing().forEach { analysisQueue.enqueue(it.id) }
            preGrades.expireFailed()
        }
        appScope.launch {
            // Own card pictures TCGdex has replaced are deleted; then cards linked to a pre-grade that have no
            // picture at all keep getting the pre-grade's (for as long as the app runs)
            ownPictures.cleanUp()
            ownPictures.adoptPreGradePictures()
        }
        // Japanese cards TCGdex has no picture of: their English printing's picture, once it's out
        appScope.launch { japanesePictures.watch() }
    }
}

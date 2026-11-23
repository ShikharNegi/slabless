package app.slabless.data.pending

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.work.ListenableWorker
import androidx.work.WorkerFactory
import androidx.work.WorkerParameters
import androidx.work.testing.TestListenableWorkerBuilder
import app.slabless.data.cards.CardCache
import app.slabless.data.cards.CardLookupRepository
import app.slabless.data.cards.SetRepository
import app.slabless.data.db.entity.PendingScanStatus
import app.slabless.scan.CollectorNumber
import app.slabless.scan.ScanReading
import app.slabless.testing.FakeTcgdex
import app.slabless.testing.FakeTcgdex.Companion.card
import app.slabless.testing.MutableClock
import app.slabless.testing.inMemoryDatabase
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PendingScanRepositoryTest {

    private val db = inMemoryDatabase()
    private val clock = MutableClock()
    private val tcgdex = FakeTcgdex()
    private val api = tcgdex.api()
    private var scheduled = 0
    private val repo = PendingScanRepository(
        db.pendingScanDao(),
        CardLookupRepository(api, SetRepository(api, db.setDao(), clock), db, CardCache(db, SetRepository(api, db.setDao(), clock), clock)),
        { scheduled++ },
        clock,
    )

    @Before
    fun routes() {
        tcgdex.routes["sets"] = 200 to """[{"id":"s1","name":"Set One","cardCount":{"total":120,"official":100}}]"""
        tcgdex.routes["sets/s1/7"] = 200 to card("s1-7", "7", "Leafling", "s1", "Set One", 100)
    }

    @After fun tearDown() { db.close(); tcgdex.close() }

    @Test
    fun `saving a scan stores it and schedules resolution`() = runTest {
        repo.save(ScanReading(CollectorNumber("7", "100"), "Leafling"))
        val stored = repo.observe().first().single()
        assertThat(stored.status).isEqualTo(PendingScanStatus.PENDING)
        assertThat(stored.collectorNumber).isEqualTo("7")
        assertThat(stored.printedTotal).isEqualTo("100")
        assertThat(stored.nameGuess).isEqualTo("Leafling")
        assertThat(scheduled).isEqualTo(1)
    }

    @Test
    fun `resolving marks found scans READY with offline-readable matches`() = runTest {
        val found = repo.save(ScanReading(CollectorNumber("7", "100"), null))
        val missing = repo.save(ScanReading(CollectorNumber("99", "100"), null))
        assertThat(repo.resolveAll()).isEqualTo(PendingScanRepository.Outcome.DONE)

        assertThat(repo.get(found)!!.status).isEqualTo(PendingScanStatus.READY)
        assertThat(repo.get(missing)!!.status).isEqualTo(PendingScanStatus.NO_MATCH)
        tcgdex.server.close() // matches now come from the local cache
        assertThat(repo.matches(found).map { it.card.id }).containsExactly("s1-7")
    }

    @Test
    fun `stays pending and asks to retry while offline or TCGdex is down`() = runTest {
        val id = repo.save(ScanReading(CollectorNumber("7", "100"), null))
        tcgdex.failAll = 503
        assertThat(repo.resolveAll()).isEqualTo(PendingScanRepository.Outcome.RETRY_LATER)
        assertThat(repo.get(id)!!.status).isEqualTo(PendingScanStatus.PENDING)
        assertThat(repo.get(id)!!.attempts).isEqualTo(1)

        tcgdex.failAll = null
        assertThat(repo.resolveAll()).isEqualTo(PendingScanRepository.Outcome.DONE)
        assertThat(repo.get(id)!!.status).isEqualTo(PendingScanStatus.READY)
    }

    @Test
    fun `retry requeues a scan and remove deletes it`() = runTest {
        val id = repo.save(ScanReading(CollectorNumber("99", "100"), null))
        repo.resolveAll()
        repo.retry(id)
        assertThat(repo.get(id)!!.status).isEqualTo(PendingScanStatus.PENDING)
        assertThat(scheduled).isEqualTo(2)
        repo.scheduleIfNeeded()
        assertThat(scheduled).isEqualTo(3)
        repo.remove(id)
        assertThat(repo.get(id)).isNull()
        repo.scheduleIfNeeded()
        assertThat(scheduled).isEqualTo(3) // nothing waiting, nothing scheduled
    }

    @Test
    fun `worker succeeds when done and retries while offline`() = runTest {
        repo.save(ScanReading(CollectorNumber("7", "100"), null))
        val factory = object : WorkerFactory() {
            override fun createWorker(appContext: Context, workerClassName: String, workerParameters: WorkerParameters): ListenableWorker =
                ResolvePendingScansWorker(appContext, workerParameters, repo)
        }
        fun worker() = TestListenableWorkerBuilder<ResolvePendingScansWorker>(ApplicationProvider.getApplicationContext())
            .setWorkerFactory(factory).build()

        tcgdex.failAll = 503
        assertThat(worker().doWork()).isEqualTo(ListenableWorker.Result.retry())
        tcgdex.failAll = null
        assertThat(worker().doWork()).isEqualTo(ListenableWorker.Result.success())
    }
}

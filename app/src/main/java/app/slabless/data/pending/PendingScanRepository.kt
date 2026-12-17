package app.slabless.data.pending

import app.slabless.data.cards.CardLookup
import app.slabless.data.cards.CardMatch
import app.slabless.data.cards.LookupResult
import app.slabless.data.db.dao.PendingScanDao
import app.slabless.data.db.entity.CardLanguage
import app.slabless.data.db.entity.PendingScanEntity
import app.slabless.data.db.entity.PendingScanStatus
import app.slabless.scan.CollectorNumber
import app.slabless.scan.ScanReading
import java.time.Clock
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow

/** Schedules background resolution; an interface so tests don't need WorkManager. */
fun interface PendingScanScheduler {
    fun scheduleResolve()
}

/**
 * Scans that couldn't be looked up (no connection, or TCGdex down). They are resolved in
 * the background once online; the user then picks the right card from the cached matches.
 */
@Singleton
class PendingScanRepository @Inject constructor(
    private val dao: PendingScanDao,
    private val lookup: CardLookup,
    private val scheduler: PendingScanScheduler,
    private val clock: Clock,
) {
    fun observe(): Flow<List<PendingScanEntity>> = dao.observeAll()

    suspend fun save(reading: ScanReading): Long {
        val id = dao.insert(
            PendingScanEntity(
                collectorNumber = reading.collectorNumber?.number,
                printedTotal = reading.collectorNumber?.printedTotal,
                nameGuess = reading.name,
                createdAt = clock.millis(),
                language = reading.language ?: CardLanguage.ENGLISH,
            ),
        )
        scheduler.scheduleResolve()
        return id
    }

    /** A scan already looked up whose version the user still has to pick (from a scan batch). */
    suspend fun saveResolved(reading: ScanReading, candidateIds: List<String>): Long = dao.insert(
        PendingScanEntity(
            collectorNumber = reading.collectorNumber?.number,
            printedTotal = reading.collectorNumber?.printedTotal,
            nameGuess = reading.name,
            createdAt = clock.millis(),
            status = PendingScanStatus.READY,
            candidateIds = candidateIds.joinToString(","),
            language = reading.language ?: CardLanguage.ENGLISH,
        ),
    )

    /** Schedules resolution if anything is still waiting (called at app start). */
    suspend fun scheduleIfNeeded() {
        if (dao.getByStatus(PendingScanStatus.PENDING).isNotEmpty()) scheduler.scheduleResolve()
    }

    enum class Outcome { DONE, RETRY_LATER }

    /** Looks up every waiting scan. Stops early and asks to retry if the network is still down. */
    suspend fun resolveAll(): Outcome {
        for (scan in dao.getByStatus(PendingScanStatus.PENDING)) {
            val attempted = scan.copy(attempts = scan.attempts + 1, lastAttemptAt = clock.millis())
            when (val result = lookup.lookup(scan.toReading())) {
                is LookupResult.Found -> dao.update(
                    attempted.copy(status = PendingScanStatus.READY, candidateIds = result.matches.joinToString(",") { it.card.id }),
                )
                LookupResult.NotFound -> dao.update(attempted.copy(status = PendingScanStatus.NO_MATCH))
                is LookupResult.Failed -> if (result.retryable) {
                    dao.update(attempted); return Outcome.RETRY_LATER
                } else {
                    dao.update(attempted.copy(status = PendingScanStatus.NO_MATCH))
                }
                LookupResult.Offline -> { dao.update(attempted); return Outcome.RETRY_LATER }
            }
        }
        return Outcome.DONE
    }

    /** Cached candidates for a READY scan, best first. Works offline. */
    suspend fun matches(id: Long): List<CardMatch> =
        dao.getById(id)?.let { lookup.cachedMatches(it.candidates) }.orEmpty()

    suspend fun get(id: Long): PendingScanEntity? = dao.getById(id)

    /** Removes a scan (after its card was added, or when the user discards it). */
    suspend fun remove(id: Long) = dao.deleteById(id)

    /** Puts a NO_MATCH scan back in the queue. */
    suspend fun retry(id: Long) {
        val scan = dao.getById(id) ?: return
        dao.update(scan.copy(status = PendingScanStatus.PENDING, candidateIds = null))
        scheduler.scheduleResolve()
    }
}

fun PendingScanEntity.toReading() = ScanReading(
    collectorNumber = collectorNumber?.let { CollectorNumber(it, printedTotal) },
    name = nameGuess,
    language = language.takeIf { it != CardLanguage.ENGLISH },
)

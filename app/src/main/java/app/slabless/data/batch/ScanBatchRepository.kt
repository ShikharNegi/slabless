package app.slabless.data.batch

import androidx.room.withTransaction
import app.slabless.data.cards.CardLookup
import app.slabless.data.cards.CardMatch
import app.slabless.data.cards.CardNames
import app.slabless.data.cards.CollectorNumberFormat
import app.slabless.data.cards.LookupResult
import app.slabless.data.cards.PictureCheck
import app.slabless.data.collection.CollectionRepository
import app.slabless.data.db.SlablessDatabase
import app.slabless.data.db.entity.CardCondition
import app.slabless.data.db.entity.CardLanguage
import app.slabless.data.db.entity.CardVariantEntity
import app.slabless.data.db.entity.ScanBatchItemEntity
import app.slabless.data.pending.PendingScanRepository
import app.slabless.scan.CollectorNumber
import app.slabless.scan.GrayFrame
import app.slabless.scan.LanguageDetector
import app.slabless.scan.ScanEvidence
import app.slabless.scan.ScanReading
import java.time.Clock
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** A tray row with the cached cards it may be. */
data class BatchEntry(
    val item: ScanBatchItemEntity,
    val candidates: List<CardMatch>,
    /** The candidates' names as printed in the row's language, by card id (empty for English). */
    val printedNames: Map<String, String> = emptyMap(),
) {
    val id: Long get() = item.id
    val quantity: Int get() = item.quantity
    val chosen: CardMatch? get() = item.cardId?.let { id -> candidates.firstOrNull { it.card.id == id } }
    val needsPick: Boolean get() = item.needsPick && candidates.isNotEmpty()
    /** Every printing of a name is offered: the first this many fit something besides the name. */
    val closest: Int? get() = item.closestCount
    /** Not looked up yet (scanned offline); goes to Waiting unless it's looked up before adding. */
    val waiting: Boolean get() = !item.lookedUp || (chosen == null && !needsPick)
    val reading: ScanReading get() = item.toReading()

    /** The chosen variant, or the card's usual one. */
    val variant: CardVariantEntity?
        get() = chosen?.let { m -> m.variants.firstOrNull { it.variantId == item.variantId } ?: m.defaultVariant }

    /** One copy's Cardmarket (EUR) price, as the collection values it: the variant's, else the card's. */
    val unitEurCents: Long?
        get() = chosen?.let { m -> if (m.variants.isEmpty()) m.cardmarketEurCents else variant?.cardmarketEurCents }

    val title: String
        get() = (chosen ?: candidates.firstOrNull())?.card?.name
            ?: item.nameGuess?.takeIf { it.isNotBlank() }
            ?: reading.collectorNumber?.toString()
            ?: "Unread card"

    /** The chosen card's name as printed on it, when it's in another language. */
    val printedName: String? get() = chosen?.let { printedNames[it.card.id] }

    /** As printed, e.g. "125/197". */
    val displayNumber: String?
        get() = chosen?.card?.let { CollectorNumberFormat.display(it.number, it.setPrintedTotal) }
            ?: reading.collectorNumber?.toString()
}

/** What scanning one card did to the tray. */
sealed interface BatchScanOutcome {
    val reading: ScanReading

    /** A new row; check [BatchEntry.needsPick]. */
    data class Added(override val reading: ScanReading, val entry: BatchEntry) : BatchScanOutcome
    /** The same card again: its row's quantity went up. */
    data class AddedAgain(override val reading: ScanReading, val entry: BatchEntry) : BatchScanOutcome
    /** Couldn't look it up now ([offline], or the card database is down); kept in the tray. */
    data class Waiting(override val reading: ScanReading, val offline: Boolean) : BatchScanOutcome
    data class NotFound(override val reading: ScanReading) : BatchScanOutcome
    /** The frame shows none of the candidates (another card, or the text was misread): nothing added, try again. */
    data class Doubtful(override val reading: ScanReading) : BatchScanOutcome
    data class Error(override val reading: ScanReading, val code: Int) : BatchScanOutcome
}

data class BatchSummary(
    /** Copies in the tray. */
    val cards: Int,
    val eurCents: Long,
    /** Copies that go to Waiting: not looked up yet. */
    val waiting: Int,
    /** Copies whose version still has to be picked (they go to Waiting too if added now). */
    val needsPick: Int,
) {
    val ready: Int get() = cards - waiting - needsPick

    companion object {
        fun of(entries: List<BatchEntry>) = BatchSummary(
            cards = entries.sumOf { it.quantity },
            eurCents = entries.sumOf { (it.unitEurCents ?: 0L) * it.quantity },
            waiting = entries.filter { it.waiting }.sumOf { it.quantity },
            needsPick = entries.filter { it.needsPick }.sumOf { it.quantity },
        )
    }
}

data class AddAllResult(val added: Int, val waiting: Int)

/**
 * The scan tray: every scanned card lands here first, and the whole batch is added to the
 * collection in one go after review. Scanning the same card again raises its quantity.
 */
@Singleton
class ScanBatchRepository @Inject constructor(
    private val db: SlablessDatabase,
    private val lookup: CardLookup,
    private val collection: CollectionRepository,
    private val pending: PendingScanRepository,
    private val clock: Clock,
    private val pictures: PictureCheck = PictureCheck.NONE,
    /** Null in tests that don't need it. */
    private val names: CardNames? = null,
    /** Keeps the scan's camera frame as the picture of a card that has none (cards TCGdex has no picture of). */
    private val scanPictures: ScanPictureKeeper = ScanPictureKeeper.NONE,
) {
    private val dao = db.scanBatchDao()
    // Scans, retries and edits read-then-write rows; one at a time so a merge never misses a row.
    private val mutex = Mutex()

    @OptIn(ExperimentalCoroutinesApi::class)
    fun observe(): Flow<List<BatchEntry>> =
        combine(dao.observeAll(), db.cardNameDao().observeAll()) { items, _ -> items }.mapLatest { withMatches(it) }

    suspend fun entries(): List<BatchEntry> = withMatches(dao.all())

    /**
     * Looks [reading] up and puts the result in the tray. [evidence]: everything else read off the card, to check
     * candidates against. [frame]: the camera frame it was read from, to compare with the candidates' pictures;
     * [mayDoubt]: a frame that looks like none of them may hold the card back ([BatchScanOutcome.Doubtful]).
     */
    suspend fun scan(
        reading: ScanReading,
        evidence: ScanEvidence = ScanEvidence.EMPTY,
        frame: GrayFrame? = null,
        mayDoubt: Boolean = false,
    ): BatchScanOutcome =
        when (val result = lookup.lookup(reading, evidence)) {
            is LookupResult.Found -> {
                val verdict = frame?.let { pictures.check(it, result.matches, result.closest, result.reprintOf) }
                if (verdict != null && verdict.doubtful && mayDoubt) {
                    BatchScanOutcome.Doubtful(reading)
                } else {
                    val byId = result.matches.associateBy { it.card.id }
                    val matches = verdict?.order?.mapNotNull(byId::get) ?: result.matches
                    val outcome = mutex.withLock { storeFound(reading, matches, result.closest, verdict?.picked, result.language) }
                    // one card, no picture anywhere: the camera's view of it is better than none
                    if (frame != null && outcome is BatchScanOutcome.Added && !outcome.entry.needsPick) {
                        outcome.entry.chosen?.card?.takeIf { it.smallPicture == null }?.let { scanPictures.keep(it.id, frame) }
                    }
                    // as a pick by hand: a printing offered from a name's list has no prices or versions yet
                    verdict?.picked?.let { lookup.completeDetails(it) }
                    outcome
                }
            }
            LookupResult.NotFound -> BatchScanOutcome.NotFound(reading)
            LookupResult.Offline -> mutex.withLock { storeWaiting(inItsLanguage(reading, evidence), offline = true) }
            is LookupResult.Failed ->
                if (result.retryable) mutex.withLock { storeWaiting(inItsLanguage(reading, evidence), offline = false) }
                else BatchScanOutcome.Error(reading, result.code)
        }

    /**
     * Looks up rows scanned while offline. Stops at the first one that still can't be reached.
     * Rows the card database doesn't know are removed and returned.
     */
    suspend fun retryWaiting(): List<ScanReading> {
        val notFound = mutableListOf<ScanReading>()
        for (item in dao.all().filterNot { it.lookedUp }) {
            when (val result = lookup.lookup(item.toReading())) {
                is LookupResult.Found -> mutex.withLock {
                    val current = dao.getById(item.id) ?: return@withLock
                    val ids = result.matches.map { it.card.id }
                    val language = if (current.language == CardLanguage.ENGLISH) result.language else current.language
                    val same = sameCard(dao.all().filter { it.id != current.id }, ids, language = language)
                    db.withTransaction {
                        if (same != null) {
                            dao.update(same.copy(quantity = (same.quantity + current.quantity).coerceAtMost(MAX_QUANTITY)))
                            dao.deleteById(current.id)
                        } else {
                            dao.update(current.copy(candidateIds = ScanBatchItemEntity.idsOf(ids, result.closest), cardId = ids.singleOrNull(), language = language))
                        }
                    }
                }
                LookupResult.NotFound -> {
                    mutex.withLock { dao.deleteById(item.id) }
                    notFound += item.toReading()
                }
                is LookupResult.Failed -> if (result.retryable) return notFound
                LookupResult.Offline -> return notFound
            }
        }
        return notFound
    }

    suspend fun pick(id: Long, cardId: String) {
        edit(id) { if (cardId in it.candidates) it.copy(cardId = cardId, variantId = null) else it }
        // a printing offered by its picture only has no price or versions yet
        lookup.completeDetails(cardId)
        dao.getById(id)?.let { names?.ensure(cardId, it.language) }
    }

    /** The language worked out was wrong: the row keeps everything else, and shows the name in that language. */
    suspend fun setLanguage(id: Long, language: CardLanguage) {
        edit(id) { it.copy(language = language) }
        dao.getById(id)?.cardId?.let { names?.ensure(it, language) }
    }

    suspend fun setVariant(id: Long, variantId: String) = edit(id) { it.copy(variantId = variantId) }
    suspend fun setCondition(id: Long, condition: CardCondition) = edit(id) { it.copy(condition = condition) }
    suspend fun setQuantity(id: Long, quantity: Int) = edit(id) { it.copy(quantity = quantity.coerceIn(1, MAX_QUANTITY)) }
    suspend fun setPurchasePrice(id: Long, cents: Long?) = edit(id) { it.copy(purchasePriceCents = cents) }

    suspend fun setConditionForAll(condition: CardCondition) = mutex.withLock { dao.setConditionForAll(condition) }
    suspend fun setBinderForAll(binderId: Long?) = mutex.withLock { dao.setBinderForAll(binderId) }

    /** Takes one copy off a row as a row of its own (e.g. one copy is a different variant). */
    suspend fun splitOne(id: Long) = mutex.withLock {
        val item = dao.getById(id) ?: return@withLock
        if (item.quantity < 2) return@withLock
        db.withTransaction {
            dao.update(item.copy(quantity = item.quantity - 1))
            dao.insert(item.copy(id = 0, quantity = 1))
        }
    }

    /** Removes a row; returns it so it can be put back ([restore]). */
    suspend fun remove(id: Long): ScanBatchItemEntity? = mutex.withLock {
        dao.getById(id)?.also { dao.deleteById(id) }
    }

    suspend fun restore(item: ScanBatchItemEntity) = mutex.withLock {
        if (dao.getById(item.id) == null) dao.insert(item)
    }

    suspend fun clear() = mutex.withLock { dao.deleteAll() }

    /**
     * Adds the batch to the collection and empties the tray. Rows not looked up yet, or still
     * waiting for a version pick, go to Waiting (one entry per copy) instead.
     */
    suspend fun addAll(): AddAllResult = mutex.withLock {
        db.withTransaction {
            var added = 0
            var waiting = 0
            // Oldest first, so the collection's "recent" order matches the scanning order.
            for (entry in withMatches(dao.all()).asReversed()) {
                val item = entry.item
                val chosen = entry.chosen
                when {
                    chosen != null -> {
                        collection.addMatch(
                            chosen, item.quantity, item.condition, item.purchasePriceCents,
                            variantId = item.variantId ?: chosen.defaultVariant?.variantId.orEmpty(),
                            binderId = item.binderId,
                            language = item.language,
                        )
                        added += item.quantity
                    }
                    entry.needsPick -> {
                        repeat(item.quantity) { pending.saveResolved(entry.reading, item.candidates) }
                        waiting += item.quantity
                    }
                    else -> {
                        repeat(item.quantity) { pending.save(entry.reading) }
                        waiting += item.quantity
                    }
                }
            }
            dao.deleteAll()
            AddAllResult(added, waiting)
        }
    }

    /** [picked]: the printing the picture clearly shows; the others stay offered (a tap on the tile changes it). */
    private suspend fun storeFound(
        reading: ScanReading, matches: List<CardMatch>, closest: Int? = null, picked: String? = null, language: CardLanguage = CardLanguage.ENGLISH): BatchScanOutcome {
        val ids = matches.map { it.card.id }
        val items = dao.all()
        val same = sameCard(items, ids, picked, language)
        if (same != null) {
            val updated = same.copy(quantity = (same.quantity + 1).coerceAtMost(MAX_QUANTITY), scannedAt = clock.millis())
            dao.update(updated)
            return BatchScanOutcome.AddedAgain(reading, entryFor(updated, matches))
        }
        val row = newRow(reading, items).copy(candidateIds = ScanBatchItemEntity.idsOf(ids, closest), cardId = ids.singleOrNull() ?: picked, language = language)
        val stored = row.copy(id = dao.insert(row))
        return BatchScanOutcome.Added(reading, entryFor(stored, matches))
    }

    private suspend fun storeWaiting(reading: ScanReading, offline: Boolean): BatchScanOutcome {
        val items = dao.all()
        val same = items.firstOrNull { !it.lookedUp && it.language == (reading.language ?: CardLanguage.ENGLISH) && it.toReading().sameCardAs(reading) }
        if (same != null) {
            dao.update(same.copy(quantity = (same.quantity + 1).coerceAtMost(MAX_QUANTITY), scannedAt = clock.millis()))
        } else {
            dao.insert(newRow(reading, items))
        }
        return BatchScanOutcome.Waiting(reading, offline)
    }

    /** A new row takes the batch's binder, and its condition if every row shares one ("set for all" sticks). */
    private fun newRow(reading: ScanReading, items: List<ScanBatchItemEntity>) = ScanBatchItemEntity(
        scannedAt = clock.millis(),
        collectorNumber = reading.collectorNumber?.number,
        printedTotal = reading.collectorNumber?.printedTotal,
        nameGuess = reading.name,
        candidateIds = null,
        cardId = null,
        condition = items.map { it.condition }.distinct().singleOrNull() ?: CardCondition.NEAR_MINT,
        binderId = items.firstOrNull()?.binderId,
        language = reading.language ?: CardLanguage.ENGLISH,
    )

    /**
     * The row this lookup result belongs to: the row of the same printing when one is known (the only candidate, or
     * the one the picture [picked]), else an unpicked row with the same candidates. A row with a printing chosen
     * never takes a scan that didn't choose that printing: two printings of one number are two cards. Nor does a row
     * in another language.
     */
    private fun sameCard(
        items: List<ScanBatchItemEntity>, ids: List<String>, picked: String? = null, language: CardLanguage = CardLanguage.ENGLISH,
    ): ScanBatchItemEntity? {
        val set = ids.toSet()
        val chosen = picked ?: ids.singleOrNull()
        return items.firstOrNull {
            it.lookedUp && it.language == language && if (chosen != null) it.cardId == chosen else it.cardId == null && it.candidates.toSet() == set
        }
    }

    private suspend fun entryFor(item: ScanBatchItemEntity, matches: List<CardMatch>) =
        BatchEntry(item, matches.filter { it.card.id in item.candidates.toSet() }.ifEmpty { matches }, printedNames(item))

    private suspend fun printedNames(item: ScanBatchItemEntity): Map<String, String> =
        if (item.language == CardLanguage.ENGLISH) emptyMap()
        else item.candidates.mapNotNull { id -> db.cardNameDao().get(id, item.language)?.name?.takeIf { it.isNotEmpty() }?.let { id to it } }.toMap()

    /** What was read, with the language its text shows: kept with a scan that has to be looked up later. */
    private fun inItsLanguage(reading: ScanReading, evidence: ScanEvidence): ScanReading =
        if (reading.language != null) reading else reading.copy(language = LanguageDetector.detect(evidence.lines))

    private suspend fun edit(id: Long, change: (ScanBatchItemEntity) -> ScanBatchItemEntity) = mutex.withLock {
        val item = dao.getById(id) ?: return@withLock
        val updated = change(item)
        if (updated != item) dao.update(updated)
    }

    private suspend fun withMatches(items: List<ScanBatchItemEntity>): List<BatchEntry> {
        val byId = lookup.cachedMatches(items.flatMap { it.candidates }.distinct()).associateBy { it.card.id }
        return items.map { item -> BatchEntry(item, item.candidates.mapNotNull(byId::get), printedNames(item)) }
    }

    companion object {
        const val MAX_QUANTITY = 99
    }
}

fun ScanBatchItemEntity.toReading() = ScanReading(
    collectorNumber = collectorNumber?.let { CollectorNumber(it, printedTotal) },
    name = nameGuess,
    language = language.takeIf { it != CardLanguage.ENGLISH },
)

/** Same printed number, or (without one) the same name. */
private fun ScanReading.sameCardAs(other: ScanReading): Boolean = when {
    collectorNumber != null || other.collectorNumber != null -> collectorNumber == other.collectorNumber
    else -> name.equals(other.name, ignoreCase = true)
}

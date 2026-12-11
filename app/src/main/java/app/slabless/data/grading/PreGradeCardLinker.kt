package app.slabless.data.grading

import androidx.room.withTransaction
import app.slabless.data.cards.CardLookup
import app.slabless.data.cards.CardMatch
import app.slabless.data.cards.LookupResult
import app.slabless.data.collection.CollectionRepository
import app.slabless.data.db.SlablessDatabase
import app.slabless.data.db.entity.CardCondition
import app.slabless.data.db.entity.CardLinkStatus
import app.slabless.data.db.entity.PreGradeEntity
import app.slabless.scan.CollectorNumber
import app.slabless.scan.NameSimilarity
import app.slabless.scan.ScanReading
import app.slabless.data.db.entity.BinderEntity
import app.slabless.data.db.entity.CardEntity
import app.slabless.data.db.entity.CollectionItemEntity
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map

/** One of the user's copies (a collection row) of the linked card, for "which copy is it?". */
data class OwnedCopy(
    val item: CollectionItemEntity,
    /** The variant's label ("Holo"), null when the copy has none set. */
    val variantLabel: String?,
    val binder: BinderEntity?,
    /** Other pre-grades of this copy, newest first. */
    val preGrades: List<PreGradeEntity>,
)

/** Everything the result page's Card section shows. */
data class CardLink(
    val status: CardLinkStatus?,
    val card: CardEntity?,
    /** What was read on the front, if anything. */
    val reading: ScanReading?,
    /** While [status] is PICK: the cards to pick from, owned ones first, and which of them are owned. */
    val candidates: List<CardEntity> = emptyList(),
    val ownedCandidates: Set<String> = emptySet(),
    /** The user's copies of [card] (rows, oldest first) and which one this pre-grade is. */
    val copies: List<OwnedCopy> = emptyList(),
    val copyId: Long? = null,
) {
    val ownedCount: Int get() = copies.sumOf { it.item.quantity }
    val copy: OwnedCopy? get() = copies.firstOrNull { it.item.id == copyId }
}

/** Schedules looking up pre-grades' readings once online; an interface so tests don't need WorkManager. */
fun interface PreGradeLinkScheduler {
    fun scheduleLink()
}

/**
 * Links pre-grades to cards. The front's number (and name) is read while it's analysed; looking it up
 * needs the internet, so it's done by [LinkPreGradeCardsWorker], which WorkManager starts once online.
 * Exactly one card fits → linked straight away (the user can change it); several → the user picks.
 * Once linked, if the user owns exactly one copy of the card, the pre-grade is that copy's.
 * Linking never adds a card to the collection by itself.
 */
@Singleton
class PreGradeCardLinker @Inject constructor(
    private val db: SlablessDatabase,
    private val lookup: CardLookup,
    private val collection: CollectionRepository,
    private val scheduler: PreGradeLinkScheduler,
) {
    private val dao = db.preGradeDao()
    private val items = db.collectionDao()

    /** Stores what was read on a new pre-grade's front and schedules the lookup (nothing read: UNREAD). */
    suspend fun attachReading(id: Long, reading: ScanReading?) {
        val row = dao.getById(id) ?: return
        if (reading == null || reading.isEmpty) {
            dao.update(row.copy(linkStatus = CardLinkStatus.UNREAD))
            return
        }
        dao.update(
            row.copy(
                linkStatus = CardLinkStatus.WAITING,
                linkNumber = reading.collectorNumber?.number,
                linkTotal = reading.collectorNumber?.printedTotal,
                linkName = reading.name,
            ),
        )
        scheduler.scheduleLink()
    }

    /** Schedules the lookup if any pre-grade is still waiting for it (called at app start). */
    suspend fun scheduleIfNeeded() {
        if (dao.withLinkStatus(CardLinkStatus.WAITING).isNotEmpty()) scheduler.scheduleLink()
    }

    enum class Outcome { DONE, RETRY_LATER }

    /** Looks up every waiting pre-grade's reading. Stops and asks to retry while offline or TCGdex is down. */
    suspend fun resolveAll(): Outcome {
        for (row in dao.withLinkStatus(CardLinkStatus.WAITING)) {
            val reading = row.reading()
            if (reading == null) {
                dao.setLink(row.id, null, CardLinkStatus.UNREAD, null, null)
                continue
            }
            when (val result = lookup.lookup(reading)) {
                is LookupResult.Found -> found(row, reading, result.matches)
                LookupResult.NotFound -> dao.setLink(row.id, null, CardLinkStatus.NOT_FOUND, null, null)
                LookupResult.Offline -> return Outcome.RETRY_LATER
                is LookupResult.Failed ->
                    if (result.retryable) return Outcome.RETRY_LATER else dao.setLink(row.id, null, CardLinkStatus.NOT_FOUND, null, null)
            }
        }
        return Outcome.DONE
    }

    private suspend fun found(row: PreGradeEntity, reading: ScanReading, matches: List<CardMatch>) {
        // still waiting? (the user may have linked it by hand meanwhile)
        if (dao.getById(row.id)?.linkStatus != CardLinkStatus.WAITING) return
        val ids = matches.map { it.card.id }
        val single = pickOne(ids, reading.name) { id -> matches.first { it.card.id == id }.card.name }
            ?: pickByNameAndNumber(matches, reading)
        if (single != null) {
            linkCard(row.id, single, CardLinkStatus.FOUND)
        } else {
            // the ones the user owns first, then those with the number read, otherwise as ranked (best name
            // match, newest set)
            val owned = ids.filter { items.ownedCopies(it) > 0 }.toSet()
            val sameNumber = matches.filter { sameNumber(it, reading) }.map { it.card.id }.toSet()
            val ordered = ids.sortedWith(compareByDescending<String> { it in owned }.thenByDescending { it in sameNumber })
            dao.setLink(row.id, null, CardLinkStatus.PICK, ordered.joinToString(","), null)
        }
    }

    /**
     * Links [cardId] (picked or searched by the user). Clears the copy unless it's the only one. False if the
     * card isn't stored on the phone (a search result whose details couldn't be fetched).
     */
    suspend fun link(id: Long, cardId: String): Boolean {
        if (db.cardDao().getById(cardId) == null) return false
        linkCard(id, cardId, CardLinkStatus.CHOSEN)
        scheduler.scheduleLink() // its official picture may tell the centering better (PreGradePrintCentering)
        return true
    }

    private suspend fun linkCard(id: Long, cardId: String, status: CardLinkStatus) = db.withTransaction {
        val copies = items.copiesOf(cardId)
        // the only copy you own: it's that one (Change is on the result page)
        val only = copies.singleOrNull()?.takeIf { it.quantity == 1 }?.id
        dao.setLink(id, cardId, status, null, only)
    }

    /** "Remove the link": the pre-grade belongs to no card (not looked up again). */
    suspend fun unlink(id: Long) = dao.setLink(id, null, null, null, null)

    /**
     * Says which copy the pre-grade is ([itemId] null: "not one of these"). A row of several copies is
     * split, so the pre-grade sits on one copy of its own.
     */
    suspend fun chooseCopy(id: Long, itemId: Long?) = db.withTransaction {
        if (itemId == null) {
            dao.setCopy(id, null)
            return@withTransaction
        }
        val item = items.getById(itemId) ?: return@withTransaction
        val target = if (item.quantity > 1) {
            items.update(item.copy(quantity = item.quantity - 1))
            items.insert(item.copy(id = 0, quantity = 1))
        } else {
            item.id
        }
        dao.setCopy(id, target)
    }

    /**
     * "Add to collection" on a linked card you don't own: one Near mint copy in its usual variant, which
     * is then this pre-grade's copy.
     */
    suspend fun addToCollection(id: Long): Boolean {
        val cardId = dao.getById(id)?.cardId ?: return false
        val match = lookup.cachedMatches(listOf(cardId)).firstOrNull() ?: return false
        return db.withTransaction {
            val item = collection.addMatch(match, quantity = 1, condition = CardCondition.NEAR_MINT, purchasePriceCents = null)
            dao.setCopy(id, item)
            true
        }
    }

    /** The Card section of one pre-grade's result page, kept up to date. */
    @OptIn(ExperimentalCoroutinesApi::class)
    fun observeLink(id: Long): Flow<CardLink?> = dao.observe(id).flatMapLatest { row ->
        val p = row?.preGrade ?: return@flatMapLatest flowOf(null)
        val card = row.card
        if (card == null) {
            return@flatMapLatest flowOf(Unit).map {
                val candidates = if (p.linkStatus == CardLinkStatus.PICK) lookup.cachedMatches(p.candidateIds()).map { it.card } else emptyList()
                CardLink(
                    p.linkStatus, null, p.reading(), candidates,
                    candidates.filter { items.ownedCopies(it.id) > 0 }.map { it.id }.toSet(),
                )
            }
        }
        combine(items.observeForCard(card.id), db.binderDao().observeAll(), dao.observeForCard(card.id)) { copies, binders, preGrades ->
            val variants = db.cardVariantDao().forCard(card.id).associateBy { it.variantId }
            val binderById = binders.associateBy { it.id }
            CardLink(
                p.linkStatus, card, p.reading(),
                copies = copies.map { c ->
                    OwnedCopy(
                        c, variants[c.variantId]?.label, c.binderId?.let(binderById::get),
                        preGrades.map { it.preGrade }.filter { it.collectionItemId == c.id && it.id != p.id },
                    )
                },
                copyId = p.collectionItemId,
            )
        }
    }

    /** The cards to pick from while a pre-grade is PICK, in the stored order. */
    suspend fun candidates(id: Long): List<CardMatch> {
        return lookup.cachedMatches(dao.getById(id)?.candidateIds().orEmpty())
    }

    companion object {
        /** A name read this well, and clearly better than the rest, settles which of several cards it is. */
        const val NAME_SURE = 0.85
        const val NAME_MARGIN = 0.15
        /** Below this, a read name and a card's name are different cards ("Sparkmouse" vs "Mega Sparkmouse ex" ~0.6). */
        const val NAME_AGREES = 0.5

        /**
         * The one card a reading fits: the only candidate (if the read name doesn't contradict it), or the only one whose name matches what was read
         * well ([NAME_SURE]) and clearly better than the next ([NAME_MARGIN]). Null: the user picks.
         */
        /**
         * The one candidate whose name matches what was read ([NAME_SURE]) and whose number is the number read
         * (the total may have been misread: "089/080" for 089/084). Null when none or several fit.
         */
        fun pickByNameAndNumber(matches: List<CardMatch>, reading: ScanReading): String? {
            val name = reading.name?.takeIf { it.isNotBlank() } ?: return null
            return matches.filter { NameSimilarity.score(name, it.card.name) >= NAME_SURE && sameNumber(it, reading) }
                .singleOrNull()?.card?.id
        }

        /** Whether [match] has the number read (leading zeros ignored). */
        fun sameNumber(match: CardMatch, reading: ScanReading): Boolean {
            val read = reading.collectorNumber?.normalizedNumber ?: return false
            return CollectorNumber(match.card.number, null).normalizedNumber.equals(read, ignoreCase = true)
        }

        fun pickOne(ids: List<String>, readName: String?, nameOf: (String) -> String): String? {
            // the only candidate, unless the name read clearly says it's another card (then the number was misread)
            ids.singleOrNull()?.let { id ->
                return id.takeIf { readName.isNullOrBlank() || NameSimilarity.score(readName, nameOf(id)) >= NAME_AGREES }
            }
            if (readName.isNullOrBlank() || ids.isEmpty()) return null
            val scored = ids.map { it to NameSimilarity.score(readName, nameOf(it)) }.sortedByDescending { it.second }
            val (best, score) = scored.first()
            val next = scored.getOrNull(1)?.second ?: 0.0
            return best.takeIf { score >= NAME_SURE && score - next >= NAME_MARGIN }
        }
    }
}

/** The cards to pick from while the link is PICK. */
fun PreGradeEntity.candidateIds(): List<String> = linkCandidates?.split(',')?.filter { it.isNotBlank() }.orEmpty()

/** What was read on the front, to look up again; null if nothing was. */
fun PreGradeEntity.reading(): ScanReading? {
    val number = linkNumber?.let { CollectorNumber(it, linkTotal) }
    return ScanReading(number, linkName).takeUnless { it.isEmpty }
}

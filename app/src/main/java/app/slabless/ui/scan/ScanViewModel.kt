package app.slabless.ui.scan

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.slabless.data.batch.BatchEntry
import app.slabless.data.batch.BatchScanOutcome
import app.slabless.data.batch.BatchSummary
import app.slabless.data.batch.ScanBatchRepository
import app.slabless.data.db.entity.ScanBatchItemEntity
import app.slabless.scan.CollectorNumber
import app.slabless.scan.DebugScanLog
import app.slabless.scan.GrayFrame
import app.slabless.scan.NameSimilarity
import app.slabless.scan.RepeatGuard
import app.slabless.scan.ScanEvidenceCollector
import app.slabless.scan.ScanReading
import app.slabless.scan.ScanStabilizer
import app.slabless.scan.TextLine
import app.slabless.ui.components.Buzz
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** The latest scan's result, shown over the camera. [seq] makes a repeat of the same result a new one. */
data class ScanBanner(val seq: Int, val outcome: BatchScanOutcome)

data class ScanUiState(
    val lookingUp: Boolean = false,
    val banner: ScanBanner? = null,
    /** The tray, newest first. */
    val entries: List<BatchEntry> = emptyList(),
) {
    val summary: BatchSummary get() = BatchSummary.of(entries)
    /** The row the latest scan went to (highlighted in the tray). */
    val latestId: Long?
        get() = when (val o = banner?.outcome) {
            is BatchScanOutcome.Added -> o.entry.id
            is BatchScanOutcome.AddedAgain -> o.entry.id
            else -> null
        }
}

/** One-off messages (snackbars), as opposed to persistent screen state. */
sealed interface ScanEvent {
    data object NothingReadYet : ScanEvent
    /** Tapped while only the card just scanned is in view. */
    data object AlreadyInBatch : ScanEvent
    data class Removed(val title: String, val item: ScanBatchItemEntity) : ScanEvent
    /** Scanned offline, then not found once online: taken out of the tray. */
    data class WaitingNotFound(val readings: List<ScanReading>) : ScanEvent
}

/**
 * Batch scanning: every recognised card goes straight into the tray ([ScanBatchRepository]);
 * quantity, condition and binder are set for the whole batch on the review screen.
 */
@HiltViewModel
class ScanViewModel @Inject constructor(private val batch: ScanBatchRepository) : ViewModel() {

    private val stabilizer = ScanStabilizer()
    /** What was read off the card lately, to check candidates against (attacks, HP, set code...). */
    private val evidence = ScanEvidenceCollector()
    private val guard = RepeatGuard()
    private var latest: ScanReading? = null
    /** The last number read and when: on busy full-art print most frames read the name only. */
    private var lastNumber: CollectorNumber? = null
    private var lastNumberAt = 0L
    /** The name read with (or just before) [lastNumber]: a number only carries over to the same card. */
    private var lastNumberName: String? = null
    private var seq = 0
    /** The newest camera frame that read text (from the camera thread). */
    @Volatile private var picture: GrayFrame? = null
    /** A reading the picture held back once: the next lookup of it goes through whatever the picture says. */
    private var doubted: ScanReading? = null
    private var retryJob: Job? = null

    private val lookingUp = MutableStateFlow(false)
    private val banner = MutableStateFlow<ScanBanner?>(null)

    val state: StateFlow<ScanUiState> = combine(lookingUp, banner, batch.observe()) { busy, b, entries ->
        ScanUiState(busy, b, entries)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ScanUiState())

    private val _events = Channel<ScanEvent>(Channel.BUFFERED)
    val events: Flow<ScanEvent> = _events.receiveAsFlow()

    /** Every line read in a frame (from the camera thread). */
    fun onLines(lines: List<TextLine>) {
        synchronized(evidence) { evidence.add(lines, System.currentTimeMillis()) }
    }

    fun onPicture(frame: GrayFrame) {
        picture = frame
    }

    /** Called for every analysed camera frame; looks the card up once its number is read steadily. */
    fun onFrame(reading: ScanReading) {
        if (lookingUp.value) return
        if (!guard.allows(reading)) return
        if (!reading.isEmpty) latest = reading
        reading.collectorNumber?.let { lastNumber = it; lastNumberAt = System.currentTimeMillis(); lastNumberName = latest?.name }
        stabilizer.offer(reading)?.let(::search)
    }

    /** Tap on the camera: look up the best reading so far now, without waiting for a steady read. */
    fun onShutter() {
        if (lookingUp.value) return
        // a name-only frame gets the number read just before it (the same card, still in view)
        val reading = latest?.let { r ->
            withRecentNumber(r, lastNumber?.takeIf { System.currentTimeMillis() - lastNumberAt <= NUMBER_KEPT_MS }, lastNumberName)
        }
        when {
            reading != null -> search(reading, tapped = true)
            guard.blocking -> _events.trySend(ScanEvent.AlreadyInBatch)
            else -> _events.trySend(ScanEvent.NothingReadYet)
        }
    }

    fun remove(entry: BatchEntry) {
        viewModelScope.launch {
            batch.remove(entry.id)?.let { _events.send(ScanEvent.Removed(entry.title, it)) }
        }
    }

    fun removeOne(entry: BatchEntry) {
        viewModelScope.launch { batch.setQuantity(entry.id, entry.quantity - 1) }
    }

    fun undoRemove(item: ScanBatchItemEntity) {
        viewModelScope.launch { batch.restore(item) }
    }

    fun pick(entry: BatchEntry, cardId: String) {
        viewModelScope.launch { batch.pick(entry.id, cardId) }
    }

    private fun search(reading: ScanReading, tapped: Boolean = false) {
        lookingUp.value = true
        viewModelScope.launch {
            DebugScanLog.lookup(reading)
            val seen = synchronized(evidence) { evidence.snapshot(System.currentTimeMillis()) }
            // never on a tap, and once per reading: a glary or sleeved card mustn't be looked up again and again
            val mayDoubt = !tapped && reading != doubted
            var outcome: BatchScanOutcome? = null
            try {
                outcome = batch.scan(reading, seen, picture, mayDoubt).also { DebugScanLog.result(it.debugText()) }
            } finally {
                // Ready for the next card; this one has to leave the frame before it counts again. A doubtful one
                // didn't count: the camera may be on another card already, or the text was misread.
                if (outcome !is BatchScanOutcome.Doubtful) guard.block(reading.collectorNumber)
                picture = null
                stabilizer.reset()
                latest = null
                lastNumber = null
                lastNumberName = null
                synchronized(evidence) { evidence.clear() }
                lookingUp.value = false
            }
            if (outcome is BatchScanOutcome.Doubtful) {
                doubted = reading
                return@launch
            }
            banner.value = ScanBanner(++seq, outcome!!)
            if (outcome is BatchScanOutcome.Added || outcome is BatchScanOutcome.AddedAgain) retryWaiting()
        }
    }

    /** Online again: look up the cards scanned while offline. */
    private fun retryWaiting() {
        if (retryJob?.isActive == true || state.value.summary.waiting == 0) return
        retryJob = viewModelScope.launch {
            val notFound = batch.retryWaiting()
            if (notFound.isNotEmpty()) _events.send(ScanEvent.WaitingNotFound(notFound))
        }
    }
}

/** The buzz for a scan's result: added, worth a look (again / pick a version / saved for later), or not found. */
fun batchBuzz(outcome: BatchScanOutcome): Buzz = when (outcome) {
    is BatchScanOutcome.Added -> if (outcome.entry.needsPick) Buzz.DOUBLE else Buzz.CONFIRM
    is BatchScanOutcome.AddedAgain, is BatchScanOutcome.Waiting -> Buzz.DOUBLE
    is BatchScanOutcome.NotFound, is BatchScanOutcome.Error, is BatchScanOutcome.Doubtful -> Buzz.REJECT
}

/**
 * A tap's reading with the number read in the last moments when this frame read only the name, unless that number
 * came with another name: the previous card's number, still read as it left the frame, found the wrong card (owner's
 * scan log, Dec 7: a "156/128" card looked up as "57/111").
 */
internal fun withRecentNumber(reading: ScanReading, recent: CollectorNumber?, recentName: String?): ScanReading {
    if (reading.collectorNumber != null || recent == null) return reading
    val name = reading.name
    if (name != null && recentName != null && NameSimilarity.score(name, recentName) < SAME_CARD_NAME) return reading
    return reading.copy(collectorNumber = recent)
}

/** How alike the names read with a number and at the tap must be to count as the same card. */
private const val SAME_CARD_NAME = 0.5

/** How long a number read stays good for a tap on the camera when later frames read only the name. */
private const val NUMBER_KEPT_MS = 3_000L

/** For the debug scan log: what a lookup gave. */
private fun BatchScanOutcome.debugText(): String = when (this) {
    is BatchScanOutcome.Added -> "added ${entry.candidates.joinToString { it.card.id }}${if (entry.needsPick) " (pick version)" else ""}"
    is BatchScanOutcome.AddedAgain -> "added again ${entry.candidates.joinToString { it.card.id }}"
    is BatchScanOutcome.Waiting -> "waiting (offline=$offline)"
    is BatchScanOutcome.NotFound -> "not found"
    is BatchScanOutcome.Error -> "error $code"
    is BatchScanOutcome.Doubtful -> "doubtful: the frame shows none of the candidates, looking again"
}

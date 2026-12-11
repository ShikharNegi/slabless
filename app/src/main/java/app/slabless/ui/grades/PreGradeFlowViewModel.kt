package app.slabless.ui.grades

import android.content.Context
import app.slabless.ui.components.Buzz
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.slabless.data.grading.CardTextReader
import app.slabless.data.grading.PendingCloseUp
import app.slabless.data.grading.PreGradeCardLinker
import app.slabless.data.grading.PreGradeAnalysisQueue
import app.slabless.data.grading.PreGradeRepository
import app.slabless.data.grading.RecordingFiles
import app.slabless.data.grading.SideResult
import app.slabless.data.grading.SideVideoAnalyzer
import app.slabless.grading.CardCorner
import app.slabless.grading.CardFace
import app.slabless.grading.SideAnalysis
import app.slabless.scan.ScanReading
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.time.Clock
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

enum class CardSide(val label: String, val face: CardFace) { FRONT("front", CardFace.FRONT), BACK("back", CardFace.BACK) }

sealed interface PreGradeFlowState {
    data class Ready(val side: CardSide) : PreGradeFlowState
    data class Recording(val side: CardSide, val file: File) : PreGradeFlowState
    data class Analyzing(val side: CardSide, val progress: Float) : PreGradeFlowState
    data class CardNotFound(val side: CardSide) : PreGradeFlowState
    /** Front done: record the back too, or skip. */
    data object AskBack : PreGradeFlowState
    data object Saving : PreGradeFlowState
    /** Saved. [analysing]: a detailed check handed over to the background analysis (no estimate yet). */
    data class Done(val id: Long, val analysing: Boolean = false) : PreGradeFlowState
    data class Failed(val side: CardSide, val message: String) : PreGradeFlowState
    /** Detailed check: about to record the close-up of one quarter of a side. */
    data class CloseUpReady(val side: CardSide, val quarter: CardCorner) : PreGradeFlowState
    data class CloseUpRecording(val side: CardSide, val quarter: CardCorner, val file: File) : PreGradeFlowState
}

@HiltViewModel
class PreGradeFlowViewModel @Inject constructor(
    private val analyzer: SideVideoAnalyzer,
    private val queue: PreGradeAnalysisQueue,
    private val repository: PreGradeRepository,
    private val textReader: CardTextReader,
    private val linker: PreGradeCardLinker,
    @ApplicationContext private val context: Context,
    private val clock: Clock,
    savedState: SavedStateHandle,
) : ViewModel() {

    /** Started from a card's page ("Pre-grade it again"): that card is linked, nothing needs reading. */
    private val knownCardId: String? = savedState.get<String>(CARD_ID)

    private val _state = MutableStateFlow<PreGradeFlowState>(PreGradeFlowState.Ready(CardSide.FRONT))
    val state: StateFlow<PreGradeFlowState> = _state.asStateFlow()

    private var front: SideAnalysis? = null
    private var back: SideAnalysis? = null
    /** The front's number and name, read in the background while the rest is recorded. */
    private var frontReading: Deferred<ScanReading?>? = null
    /** Close-ups recorded so far; analysed in the background once everything is recorded. */
    private val closeUpFiles = mutableListOf<PendingCloseUp>()

    private val _detailed = MutableStateFlow(false)
    /** Detailed check: after each side's video, close-ups of its four quarters. */
    val detailed: StateFlow<Boolean> = _detailed.asStateFlow()

    /** Chosen before the front is recorded. */
    fun setDetailed(on: Boolean) {
        if (_state.value == PreGradeFlowState.Ready(CardSide.FRONT)) _detailed.value = on
    }

    /** Picks a cache file and switches to Recording; the screen then records into it. */
    fun startRecording() {
        val side = (_state.value as? PreGradeFlowState.Ready)?.side ?: return
        _state.value = PreGradeFlowState.Recording(side, RecordingFiles.newFile(context.cacheDir, clock.millis(), side.label))
    }

    /** Called by the screen when recording ends. */
    fun onRecorded(success: Boolean) {
        val recording = _state.value as? PreGradeFlowState.Recording ?: return
        if (!success) {
            recording.file.delete()
            _state.value = PreGradeFlowState.Failed(recording.side, "Recording failed. Please try again.")
            return
        }
        analyze(recording.side, recording.file)
    }

    private fun analyze(side: CardSide, file: File) {
        _state.value = PreGradeFlowState.Analyzing(side, 0f)
        viewModelScope.launch {
            val result = try {
                analyzer.analyze(file) { p -> _state.value = PreGradeFlowState.Analyzing(side, p) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.value = PreGradeFlowState.Failed(side, "Analysis failed: ${e.message ?: e.javaClass.simpleName}")
                return@launch
            }
            if (!result.cardFound || result.centering == null) {
                result.release()
                _state.value = PreGradeFlowState.CardNotFound(side)
                return@launch
            }
            when (side) {
                CardSide.FRONT -> { front?.release(); front = result; readFront(result) }
                CardSide.BACK -> { back?.release(); back = result }
            }
            if (_detailed.value) _state.value = PreGradeFlowState.CloseUpReady(side, CardCorner.entries.first()) else sideDone(side)
        }
    }

    /**
     * Reads the card's number from the front's best views (copies, as the analysis may be released before
     * reading ends), to link the pre-grade to its card once saved.
     */
    private fun readFront(result: SideAnalysis) {
        frontReading?.cancel()
        if (knownCardId != null) return
        val views = result.bestWarps.take(READ_VIEWS).map { it.clone() }
        frontReading = viewModelScope.async {
            try {
                textReader.read(views)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                null // not being able to read it never stops the pre-grade
            } finally {
                views.forEach { it.release() }
            }
        }
    }

    /** After a side (and its close-ups, if any): ask for the back, or save. */
    private fun sideDone(side: CardSide) {
        when (side) {
            CardSide.FRONT -> _state.value = PreGradeFlowState.AskBack
            CardSide.BACK -> save()
        }
    }

    fun startCloseUp() {
        val ready = _state.value as? PreGradeFlowState.CloseUpReady ?: return
        val file = RecordingFiles.newFile(context.cacheDir, clock.millis(), "${ready.side.label}_q${ready.quarter.ordinal + 1}")
        _state.value = PreGradeFlowState.CloseUpRecording(ready.side, ready.quarter, file)
    }

    /** Called by the screen when a close-up recording ends: on to the next quarter. */
    fun onCloseUpRecorded(success: Boolean) {
        val recording = _state.value as? PreGradeFlowState.CloseUpRecording ?: return
        if (!success) {
            recording.file.delete()
            _state.value = PreGradeFlowState.CloseUpReady(recording.side, recording.quarter)
            return
        }
        // Analysed in the background after the last recording (PreGradeAnalysisWorker), so the user can leave.
        val side = when (recording.side) {
            CardSide.FRONT -> front
            CardSide.BACK -> back
        }
        if (side?.centering == null) recording.file.delete() else closeUpFiles += PendingCloseUp(recording.side.face, recording.quarter, recording.file)
        val next = CardCorner.entries.getOrNull(recording.quarter.ordinal + 1)
        if (next != null) _state.value = PreGradeFlowState.CloseUpReady(recording.side, next) else sideDone(recording.side)
    }

    /** Skips the remaining close-ups of this side. */
    fun skipCloseUps() {
        val ready = _state.value as? PreGradeFlowState.CloseUpReady ?: return
        sideDone(ready.side)
    }

    fun recordBack() {
        if (_state.value == PreGradeFlowState.AskBack) _state.value = PreGradeFlowState.Ready(CardSide.BACK)
    }

    fun skipBack() {
        if (_state.value == PreGradeFlowState.AskBack) save()
    }

    /** Try the same side again (after "card not found" or a failure). */
    fun retry() {
        val side = when (val s = _state.value) {
            is PreGradeFlowState.CardNotFound -> s.side
            is PreGradeFlowState.Failed -> s.side
            else -> return
        }
        _state.value = PreGradeFlowState.Ready(side)
    }

    private fun save() {
        val f = front ?: return
        _state.value = PreGradeFlowState.Saving
        viewModelScope.launch {
            val frontResult = SideResult(f.centering, f.bestWarps.firstOrNull(), f.outline, f.surface, f.views)
            val backResult = back?.let { b -> SideResult(b.centering, b.bestWarps.firstOrNull(), b.outline, b.surface) }
            val done = if (_detailed.value && closeUpFiles.isNotEmpty()) {
                // the close-ups take minutes: saved now, analysed in the background
                val id = repository.saveForAnalysis(frontResult, backResult, closeUpFiles.toList())
                closeUpFiles.clear()
                queue.enqueue(id)
                PreGradeFlowState.Done(id, analysing = true)
            } else {
                // kept as detailed (no close-ups) when they were all skipped, so the result says so
                PreGradeFlowState.Done(repository.save(frontResult, backResult, closeUps = if (_detailed.value) emptyMap() else null))
            }
            releaseAll()
            link(done.id)
            _state.value = done
        }
    }

    /** The card it's of: the one it was started from, else what was read on the front (looked up once online). */
    private suspend fun link(id: Long) {
        if (knownCardId != null) {
            linker.link(id, knownCardId)
        } else {
            linker.attachReading(id, frontReading?.await())
            frontReading = null
        }
    }

    private fun releaseAll() {
        front?.release(); back?.release()
        front = null; back = null
    }

    override fun onCleared() {
        frontReading?.cancel()
        releaseAll()
        // left before the end: the close-ups recorded so far go (they're also in the cache, cleaned at start-up)
        closeUpFiles.forEach { it.video.delete() }
        (_state.value as? PreGradeFlowState.Recording)?.file?.delete()
        (_state.value as? PreGradeFlowState.CloseUpRecording)?.file?.delete()
    }
}

/** Navigation argument: the card a pre-grade started from its page is of. */
const val CARD_ID = "cardId"

/** Views of the front tried for reading its number. */
private const val READ_VIEWS = 3

/**
 * The buzz for moving from [previous] to [current]: a recording or close-up finished (by itself or
 * with Stop), or the card couldn't be found or analysed.
 */
fun preGradeBuzz(previous: PreGradeFlowState?, current: PreGradeFlowState): Buzz? = when {
    previous != null && previous::class == current::class -> null
    current is PreGradeFlowState.CardNotFound || current is PreGradeFlowState.Failed -> Buzz.REJECT
    previous is PreGradeFlowState.Recording || previous is PreGradeFlowState.CloseUpRecording -> Buzz.CONFIRM
    else -> null
}

/**
 * While recording: a short click each time one more tilt direction is done ([before] → [now], diagonals
 * included), and a stronger one at once when that was the last ([allDone]), rather than only when
 * recording stops (which can be a few seconds later). The recording-finished buzz is then skipped
 * ([recordingEndBuzz]), so it isn't felt twice.
 */
fun tiltBuzz(before: Int, now: Int, allDone: Boolean): Buzz? = when {
    now <= before -> null
    allDone -> Buzz.CONFIRM
    else -> Buzz.TICK
}

/** [preGradeBuzz] for a state change, unless the tilt guidance already confirmed this recording was complete. */
fun recordingEndBuzz(previous: PreGradeFlowState?, current: PreGradeFlowState, tiltConfirmed: Boolean): Buzz? {
    val buzz = preGradeBuzz(previous, current)
    return if (buzz == Buzz.CONFIRM && tiltConfirmed && previous?.isRecording == true) null else buzz
}

/** A double buzz when the phone goes past the dial's "too far" ring; nothing while it stays there or comes back. */
fun tooFarBuzz(was: Boolean, now: Boolean): Buzz? = if (now && !was) Buzz.DOUBLE else null

/** A full-card or close-up recording is running. */
/** The camera shows: recording a side or a close-up, or ready to. */
val PreGradeFlowState.isCameraStep: Boolean
    get() = this is PreGradeFlowState.Ready || this is PreGradeFlowState.Recording ||
        this is PreGradeFlowState.CloseUpReady || this is PreGradeFlowState.CloseUpRecording

val PreGradeFlowState.isRecording: Boolean
    get() = this is PreGradeFlowState.Recording || this is PreGradeFlowState.CloseUpRecording

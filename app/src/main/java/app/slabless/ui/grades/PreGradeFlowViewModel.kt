package app.slabless.ui.grades

import android.content.Context
import app.slabless.ui.components.Buzz
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.slabless.data.grading.CloseUpVideos
import app.slabless.data.grading.PreGradeRepository
import app.slabless.data.grading.RecordingFiles
import app.slabless.data.grading.SideResult
import app.slabless.data.grading.SideVideoAnalyzer
import app.slabless.grading.CardCorner
import app.slabless.grading.CardFace
import app.slabless.grading.FlawMap
import app.slabless.grading.SideAnalysis
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.time.Clock
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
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
    data class Done(val id: Long) : PreGradeFlowState
    data class Failed(val side: CardSide, val message: String) : PreGradeFlowState
    /** Detailed check: about to record the close-up of one quarter of a side. */
    data class CloseUpReady(val side: CardSide, val quarter: CardCorner) : PreGradeFlowState
    data class CloseUpRecording(val side: CardSide, val quarter: CardCorner, val file: File) : PreGradeFlowState
}

@HiltViewModel
class PreGradeFlowViewModel @Inject constructor(
    private val analyzer: SideVideoAnalyzer,
    private val closeUps: CloseUpVideos,
    private val repository: PreGradeRepository,
    @ApplicationContext private val context: Context,
    private val clock: Clock,
) : ViewModel() {

    private val _state = MutableStateFlow<PreGradeFlowState>(PreGradeFlowState.Ready(CardSide.FRONT))
    val state: StateFlow<PreGradeFlowState> = _state.asStateFlow()

    private var front: SideAnalysis? = null
    private var back: SideAnalysis? = null
    private val closeUpJobs = mutableListOf<Deferred<Unit?>>()
    /** Flaws found in each close-up, by side and corner (saved with the pre-grade). */
    private val closeUpMaps = ConcurrentHashMap<Pair<CardSide, CardCorner>, FlawMap>()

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
                CardSide.FRONT -> { front?.release(); front = result }
                CardSide.BACK -> { back?.release(); back = result }
            }
            if (_detailed.value) _state.value = PreGradeFlowState.CloseUpReady(side, CardCorner.entries.first()) else sideDone(side)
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
        // Analysis runs in the background while the next quarter is recorded; saving waits for it.
        val side = when (recording.side) {
            CardSide.FRONT -> front
            CardSide.BACK -> back
        }
        val centering = side?.centering
        if (centering == null) {
            recording.file.delete()
        } else {
            // its own copy of the side's picture: the side can be recorded again (freeing its
            // pictures) while this runs in the background
            val picture = side.bestWarps.firstOrNull()?.clone()
            closeUpJobs += viewModelScope.async {
                val map = closeUps.analyze(recording.file, recording.quarter, centering, picture)
                map?.let { closeUpMaps[recording.side to recording.quarter] = it }
            }
        }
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
            closeUpJobs.awaitAll()
            val id = repository.save(
                SideResult(f.centering, f.bestWarps.firstOrNull(), f.outline),
                back?.let { b -> SideResult(b.centering, b.bestWarps.firstOrNull(), b.outline) },
                // kept (even when none could be lined up) so the result knows a detailed check was done
                closeUps = if (_detailed.value) closeUpMaps.mapKeys { (key, _) -> key.first.face to key.second } else null,
            )
            releaseAll()
            _state.value = PreGradeFlowState.Done(id)
        }
    }

    private fun releaseAll() {
        front?.release(); back?.release()
        front = null; back = null
    }

    override fun onCleared() {
        releaseAll()
        (_state.value as? PreGradeFlowState.Recording)?.file?.delete()
        (_state.value as? PreGradeFlowState.CloseUpRecording)?.file?.delete()
    }
}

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
 * A light tick each time one more side has been tilted toward while recording ([before] → [now] sides
 * done); none for the last one, as recording then stops and that has its own buzz.
 */
fun tiltBuzz(before: Int, now: Int, allDone: Boolean): Buzz? = if (now > before && !allDone) Buzz.TICK else null

package app.slabless.ui.grades

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.slabless.data.grading.PreGradeRepository
import app.slabless.data.grading.RecordingFiles
import app.slabless.data.grading.SideResult
import app.slabless.data.grading.SideVideoAnalyzer
import app.slabless.grading.SideAnalysis
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.time.Clock
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

enum class CardSide(val label: String) { FRONT("front"), BACK("back") }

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
}

@HiltViewModel
class PreGradeFlowViewModel @Inject constructor(
    private val analyzer: SideVideoAnalyzer,
    private val repository: PreGradeRepository,
    @ApplicationContext private val context: Context,
    private val clock: Clock,
) : ViewModel() {

    private val _state = MutableStateFlow<PreGradeFlowState>(PreGradeFlowState.Ready(CardSide.FRONT))
    val state: StateFlow<PreGradeFlowState> = _state.asStateFlow()

    private var front: SideAnalysis? = null
    private var back: SideAnalysis? = null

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
                CardSide.FRONT -> { front?.release(); front = result; _state.value = PreGradeFlowState.AskBack }
                CardSide.BACK -> { back?.release(); back = result; save() }
            }
        }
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
            val id = repository.save(
                SideResult(f.centering, f.bestWarps.firstOrNull()),
                back?.let { b -> SideResult(b.centering, b.bestWarps.firstOrNull()) },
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
    }
}

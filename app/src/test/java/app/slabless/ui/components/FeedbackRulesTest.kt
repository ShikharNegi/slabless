package app.slabless.ui.components

import app.slabless.grading.CardCorner
import app.slabless.scan.ScanReading
import app.slabless.ui.grades.CardSide
import app.slabless.ui.grades.PreGradeFlowState
import app.slabless.ui.grades.preGradeBuzz
import app.slabless.ui.grades.tiltBuzz
import app.slabless.ui.scan.ScanUiState
import app.slabless.ui.scan.scanBuzz
import com.google.common.truth.Truth.assertThat
import java.io.File
import org.junit.Test

/** Which moments buzz, and how: the rules behind the vibration feedback. */
class FeedbackRulesTest {
    private val reading = ScanReading(null, "Card A")

    @Test
    fun `scanning buzzes once when a card is recognised, saved for later or not found`() {
        assertThat(scanBuzz(ScanUiState.LookingUp(reading), ScanUiState.Matches(reading, emptyList()))).isEqualTo(Buzz.CONFIRM)
        assertThat(scanBuzz(ScanUiState.LookingUp(reading), ScanUiState.SavedForLater(reading, offline = true))).isEqualTo(Buzz.DOUBLE)
        assertThat(scanBuzz(ScanUiState.LookingUp(reading), ScanUiState.NotFound(reading))).isEqualTo(Buzz.REJECT)
        assertThat(scanBuzz(ScanUiState.LookingUp(reading), ScanUiState.Error(reading, 503))).isEqualTo(Buzz.REJECT)
        // nothing while scanning or looking up, and not again for the same kind of result
        assertThat(scanBuzz(null, ScanUiState.Scanning)).isNull()
        assertThat(scanBuzz(ScanUiState.Scanning, ScanUiState.LookingUp(reading))).isNull()
        assertThat(scanBuzz(ScanUiState.Matches(reading, emptyList()), ScanUiState.Matches(reading, emptyList()))).isNull()
    }

    @Test
    fun `pre-grade buzzes when a recording ends and when something fails`() {
        val f = File("v.mp4")
        val recording = PreGradeFlowState.Recording(CardSide.FRONT, f)
        assertThat(preGradeBuzz(recording, PreGradeFlowState.Analyzing(CardSide.FRONT, 0f))).isEqualTo(Buzz.CONFIRM)
        assertThat(preGradeBuzz(PreGradeFlowState.CloseUpRecording(CardSide.FRONT, CardCorner.TOP_LEFT, f), PreGradeFlowState.CloseUpReady(CardSide.FRONT, CardCorner.TOP_RIGHT)))
            .isEqualTo(Buzz.CONFIRM)
        assertThat(preGradeBuzz(PreGradeFlowState.Analyzing(CardSide.FRONT, 1f), PreGradeFlowState.CardNotFound(CardSide.FRONT))).isEqualTo(Buzz.REJECT)
        assertThat(preGradeBuzz(recording, PreGradeFlowState.Failed(CardSide.FRONT, "x"))).isEqualTo(Buzz.REJECT)
        // starting to record, or moving between other steps, is silent
        assertThat(preGradeBuzz(PreGradeFlowState.Ready(CardSide.FRONT), recording)).isNull()
        assertThat(preGradeBuzz(PreGradeFlowState.Analyzing(CardSide.FRONT, 1f), PreGradeFlowState.AskBack)).isNull()
    }

    @Test
    fun `a tick for each side tilted toward, but not the last one (recording stops then)`() {
        assertThat(tiltBuzz(before = 0, now = 1, allDone = false)).isEqualTo(Buzz.TICK)
        assertThat(tiltBuzz(before = 2, now = 3, allDone = false)).isEqualTo(Buzz.TICK)
        assertThat(tiltBuzz(before = 3, now = 4, allDone = true)).isNull()
        assertThat(tiltBuzz(before = 2, now = 2, allDone = false)).isNull()
    }
}

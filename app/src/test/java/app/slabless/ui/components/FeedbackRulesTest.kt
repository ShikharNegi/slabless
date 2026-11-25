package app.slabless.ui.components

import app.slabless.grading.CardCorner
import app.slabless.scan.ScanReading
import app.slabless.ui.grades.CardSide
import app.slabless.ui.grades.PreGradeFlowState
import app.slabless.ui.grades.preGradeBuzz
import app.slabless.ui.grades.tiltBuzz
import app.slabless.data.batch.BatchEntry
import app.slabless.data.batch.BatchScanOutcome
import app.slabless.data.cards.CardMatch
import app.slabless.data.db.entity.ScanBatchItemEntity
import app.slabless.testing.card
import app.slabless.ui.scan.batchBuzz
import com.google.common.truth.Truth.assertThat
import java.io.File
import org.junit.Test

/** Which moments buzz, and how: the rules behind the vibration feedback. */
class FeedbackRulesTest {
    private val reading = ScanReading(null, "Card A")

    private fun entry(candidates: Int, chosen: Boolean): BatchEntry {
        val matches = (1..candidates).map { CardMatch(card("c$it"), null, null) }
        val item = ScanBatchItemEntity(
            scannedAt = 0, collectorNumber = null, printedTotal = null, nameGuess = "Card A",
            candidateIds = matches.joinToString(",") { it.card.id }, cardId = if (chosen) "c1" else null,
        )
        return BatchEntry(item, matches)
    }

    @Test
    fun `scanning buzzes for added, worth a look, or not found`() {
        assertThat(batchBuzz(BatchScanOutcome.Added(reading, entry(1, chosen = true)))).isEqualTo(Buzz.CONFIRM)
        // several printings: added, but the version has to be picked
        assertThat(batchBuzz(BatchScanOutcome.Added(reading, entry(2, chosen = false)))).isEqualTo(Buzz.DOUBLE)
        assertThat(batchBuzz(BatchScanOutcome.AddedAgain(reading, entry(1, chosen = true)))).isEqualTo(Buzz.DOUBLE)
        assertThat(batchBuzz(BatchScanOutcome.Waiting(reading, offline = true))).isEqualTo(Buzz.DOUBLE)
        assertThat(batchBuzz(BatchScanOutcome.NotFound(reading))).isEqualTo(Buzz.REJECT)
        assertThat(batchBuzz(BatchScanOutcome.Error(reading, 400))).isEqualTo(Buzz.REJECT)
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

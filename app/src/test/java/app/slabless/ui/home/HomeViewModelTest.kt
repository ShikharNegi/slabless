package app.slabless.ui.home

import androidx.test.ext.junit.runners.AndroidJUnit4
import app.slabless.data.collection.CollectionRepository
import app.slabless.data.value.ValueHistoryRepository
import app.slabless.data.db.dao.PreGradeWithCard
import app.slabless.data.db.entity.PreGradeEntity
import app.slabless.data.db.entity.PreGradeStatus
import app.slabless.data.db.entity.PriceSource
import app.slabless.data.grading.PreGradeRepository
import app.slabless.data.grading.SideResult
import app.slabless.data.grading.estimateOf
import app.slabless.grading.Centering
import java.nio.file.Files
import kotlinx.coroutines.Dispatchers
import app.slabless.testing.MainDispatcherRule
import app.slabless.testing.MutableClock
import app.slabless.testing.card
import app.slabless.testing.inMemoryDatabase
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class HomeViewModelTest {

    @get:Rule val main = MainDispatcherRule()
    private val db = inMemoryDatabase()
    private val clock = MutableClock()
    private val repo = CollectionRepository(db, clock)
    // a real repository on the in-memory database; pictures (none here) would go to a temporary folder
    private val preGrades = PreGradeRepository(db, Files.createTempDirectory("pregrades").toFile(), clock, Dispatchers.Unconfined)

    @After fun tearDown() = db.close()

    @Test
    fun `shows real collection data and hides the pre-grade card`() = runTest {
        val vm = HomeViewModel(repo, preGrades, ValueHistoryRepository(db, repo, clock))
        val empty = vm.state.filterNotNull().first()
        assertThat(empty.summary.cardCount).isEqualTo(0)
        assertThat(empty.summary.totalValueCents).isEqualTo(0)
        assertThat(empty.recentlyAdded).isEmpty()
        assertThat(empty.lastPreGrade).isNull()

        repo.addToCollection(card("a-1", name = "Leafling", number = "7", total = 100).copy(setCode = "AAA"), quantity = 2)
        repo.recordPrice("a-1", PriceSource.CARDMARKET, 150, "EUR")
        // Room re-emits the flows after each write; wait for the state that reflects both.
        val filled = vm.state.filterNotNull().first { it.summary.totalValueCents == 300L && it.recentlyAdded.isNotEmpty() }
        assertThat(filled.summary.cardCount).isEqualTo(2)
        val recent = filled.recentlyAdded.single()
        assertThat(recent.name).isEqualTo("Leafling")
        assertThat(recent.setCode).isEqualTo("AAA")
        assertThat(recent.number).isEqualTo("7/100")
        assertThat(recent.priceCents).isEqualTo(150)
    }

    @Test
    fun `the last pre-grade card shows the newest pre-grade`() = runTest {
        val vm = HomeViewModel(repo, preGrades, ValueHistoryRepository(db, repo, clock))
        assertThat(vm.state.filterNotNull().first().lastPreGrade).isNull()

        // a quick check of a slightly off-centre card: front 60/40 left/right
        val id = preGrades.save(SideResult(Centering(3.6, 2.4, 3.0, 3.0, 1.0), image = null), back = null)
        val card = vm.state.filterNotNull().first { it.lastPreGrade != null }.lastPreGrade!!
        assertThat(card.id).isEqualTo(id)
        assertThat(card.label).isEqualTo("Estimated range")
        assertThat(card.centering).isEqualTo("60/40 L/R · 50/50 T/B")
        assertThat(card.gradeRange).matches("\\d+–\\d+")
        assertThat(card.inProgress).isFalse()

        // a newer one that's still being analysed takes its place
        clock.advanceDays(1)
        val analysing = db.preGradeDao().insert(
            PreGradeEntity(imageKey = "k2", createdAt = clock.millis(), frontLeft = 250, frontRight = 250, frontTop = 250, frontBottom = 250,
                status = PreGradeStatus.ANALYSING, analysisDone = 3, analysisTotal = 8),
        )
        val newer = vm.state.filterNotNull().first { it.lastPreGrade?.id == analysing }.lastPreGrade!!
        assertThat(newer.gradeRange).isEqualTo("…")
        assertThat(newer.note).isEqualTo("3 of 8 close-ups done")
        assertThat(newer.inProgress).isTrue()
    }

    @Test
    fun `what the card says for each kind of pre-grade`() {
        fun row(status: PreGradeStatus = PreGradeStatus.READY, seen: Boolean = true, left: Int? = 250) = PreGradeWithCard(
            PreGradeEntity(id = 7, imageKey = "k", createdAt = 0, frontLeft = left, frontRight = 250, frontTop = 300, frontBottom = 200,
                status = status, seen = seen, analysisDone = 1, analysisTotal = 4),
            card = null,
        )
        // finished: the range, the ring filled to its upper end, the main reason, NEW until opened
        val ready = row(seen = false).let { it.toHomeUi(estimateOf(it.preGrade)) }
        assertThat(ready.label).isEqualTo("Estimated range")
        assertThat(ready.ringFraction).isWithin(0.001f).of(ready.gradeRange.substringAfter("–").toFloat() / 10)
        assertThat(ready.flaggedIssue).isNotNull() // a quick check never promises a 10
        assertThat(ready.isNew).isTrue()
        // no estimate (centering couldn't be measured)
        val none = row(left = null).let { it.toHomeUi(estimateOf(it.preGrade)) }
        assertThat(none.gradeRange).isEqualTo("–")
        assertThat(none.centering).isNull()
        assertThat(none.note).isEqualTo("Open it to see why")
        // failed in the background: opens the progress screen, where it can be tried again
        val failed = row(PreGradeStatus.FAILED).toHomeUi(null)
        assertThat(failed.label).isEqualTo("Couldn't finish")
        assertThat(failed.inProgress).isTrue()
    }
}

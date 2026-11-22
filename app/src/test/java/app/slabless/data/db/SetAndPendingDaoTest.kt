package app.slabless.data.db

import androidx.test.ext.junit.runners.AndroidJUnit4
import app.cash.turbine.test
import app.slabless.data.db.entity.PendingScanEntity
import app.slabless.data.db.entity.PendingScanStatus
import app.slabless.data.db.entity.SetEntity
import app.slabless.testing.inMemoryDatabase
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SetAndPendingDaoTest {

    private val db = inMemoryDatabase()
    private val sets = db.setDao()
    private val pending = db.pendingScanDao()

    @After fun tearDown() = db.close()

    private fun set(id: String, printed: Int?, listedAt: Long = 1) =
        SetEntity(id = id, name = id.uppercase(), printedTotal = printed, total = printed?.plus(20), listedAt = listedAt)

    @Test
    fun `finds sets by printed total`() = runTest {
        sets.mergeListed(listOf(set("a", 165), set("b", 197), set("c", 165)))
        assertThat(sets.findByPrintedTotal(165).map { it.id }).containsExactly("a", "c").inOrder()
        assertThat(sets.findByPrintedTotal(1)).isEmpty()
        assertThat(sets.count()).isEqualTo(3)
    }

    @Test
    fun `merging a fresh list keeps lazily fetched details`() = runTest {
        sets.mergeListed(listOf(set("a", 165, listedAt = 1)))
        sets.upsert(sets.getById("a")!!.copy(abbreviation = "MEW", serieId = "sv", detailsFetchedAt = 5))
        sets.mergeListed(listOf(set("a", 166, listedAt = 9).copy(name = "Renamed")))
        val stored = sets.getById("a")!!
        assertThat(stored.name).isEqualTo("Renamed")
        assertThat(stored.printedTotal).isEqualTo(166)
        assertThat(stored.abbreviation).isEqualTo("MEW")
        assertThat(stored.serieId).isEqualTo("sv")
        assertThat(sets.lastListedAt()).isEqualTo(9)
    }

    @Test
    fun `pending scans by status and candidate parsing`() = runTest {
        val id = pending.insert(PendingScanEntity(collectorNumber = "125", printedTotal = "197", nameGuess = "X", createdAt = 10))
        pending.insert(PendingScanEntity(collectorNumber = null, printedTotal = null, nameGuess = "Y", createdAt = 5))
        assertThat(pending.getByStatus(PendingScanStatus.PENDING).map { it.createdAt }).containsExactly(5L, 10L).inOrder()

        pending.update(pending.getById(id)!!.copy(status = PendingScanStatus.READY, candidateIds = "a-1,b-2"))
        val ready = pending.getByStatus(PendingScanStatus.READY).single()
        assertThat(ready.candidates).containsExactly("a-1", "b-2").inOrder()
    }

    @Test
    fun `observeAll emits newest first and reacts to deletes`() = runTest {
        pending.observeAll().test {
            assertThat(awaitItem()).isEmpty()
            val first = pending.insert(PendingScanEntity(collectorNumber = "1", printedTotal = "100", nameGuess = null, createdAt = 1))
            assertThat(awaitItem()).hasSize(1)
            pending.insert(PendingScanEntity(collectorNumber = "2", printedTotal = "100", nameGuess = null, createdAt = 2))
            assertThat(awaitItem().map { it.collectorNumber }).containsExactly("2", "1").inOrder()
            pending.deleteById(first)
            assertThat(awaitItem().map { it.collectorNumber }).containsExactly("2")
        }
    }
}

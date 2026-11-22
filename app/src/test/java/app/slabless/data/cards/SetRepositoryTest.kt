package app.slabless.data.cards

import androidx.test.ext.junit.runners.AndroidJUnit4
import app.slabless.testing.FakeTcgdex
import app.slabless.testing.MutableClock
import app.slabless.testing.inMemoryDatabase
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SetRepositoryTest {

    private val db = inMemoryDatabase()
    private val clock = MutableClock()
    private val tcgdex = FakeTcgdex()
    private val repo = SetRepository(tcgdex.api(), db.setDao(), clock)

    @After fun tearDown() { db.close(); tcgdex.close() }

    private fun list(vararg sets: Pair<String, Int>) = sets.joinToString(",", "[", "]") { (id, n) ->
        """{"id":"$id","name":"$id","cardCount":{"total":${n + 10},"official":$n}}"""
    }

    @Test
    fun `fetches the set list once per week`() = runTest {
        tcgdex.routes["sets"] = 200 to list("a" to 100, "A1" to 100)
        repo.ensureFresh()
        repo.ensureFresh()
        assertThat(tcgdex.server.requestCount).isEqualTo(1)
        assertThat(repo.setsWithPrintedTotal(100).map { it.id }).containsExactly("a") // Pocket set excluded

        tcgdex.routes["sets"] = 200 to list("a" to 100, "b" to 100)
        clock.advanceDays(8)
        repo.ensureFresh()
        assertThat(tcgdex.server.requestCount).isEqualTo(2)
        assertThat(repo.setsWithPrintedTotal(100).map { it.id }).containsExactly("a", "b")
    }

    @Test
    fun `a stale list is used when the refresh fails, but no list at all is an error`() = runTest {
        tcgdex.failAll = 503
        assertThrows(retrofit2.HttpException::class.java) { kotlinx.coroutines.runBlocking { repo.ensureFresh() } }

        tcgdex.failAll = null
        tcgdex.routes["sets"] = 200 to list("a" to 100)
        repo.ensureFresh()
        clock.advanceDays(30)
        tcgdex.server.close()
        repo.ensureFresh() // offline: keeps the old list instead of throwing
        assertThat(repo.setsWithPrintedTotal(100)).hasSize(1)
    }

    @Test
    fun `set details are fetched once`() = runTest {
        tcgdex.routes["sets/a"] = 200 to """{"id":"a","name":"A","serie":{"id":"s","name":"S"},"abbreviation":{"official":"AAA"}}"""
        assertThat(repo.details("a")!!.abbreviation).isEqualTo("AAA")
        assertThat(repo.details("a")!!.serieName).isEqualTo("S")
        assertThat(tcgdex.server.requestCount).isEqualTo(1)
    }

    @Test
    fun `pocket ids are recognised`() {
        assertThat(TcgdexFilters.isPocketSet("A1")).isTrue()
        assertThat(TcgdexFilters.isPocketSet("A2a")).isTrue()
        assertThat(TcgdexFilters.isPocketSet("P-A")).isTrue()
        assertThat(TcgdexFilters.isPocketSet("sv03.5")).isFalse()
        assertThat(TcgdexFilters.isPocketCard("P-A-007", null)).isTrue()
        assertThat(TcgdexFilters.isPocketCard("sv01-189", "https://x/en/sv/sv01/189")).isFalse()
    }

}

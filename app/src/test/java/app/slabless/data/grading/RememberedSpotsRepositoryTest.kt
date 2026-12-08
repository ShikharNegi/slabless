package app.slabless.data.grading

import app.slabless.grading.RememberedSpot
import app.slabless.grading.SurfaceMark
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import com.google.common.truth.Truth.assertThat
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import kotlinx.coroutines.test.runTest
import org.junit.Test

class RememberedSpotsRepositoryTest {
    /** In memory: a file-backed DataStore can't rename its file on Windows test runs. */
    private class MemoryStore : DataStore<Preferences> {
        private val state = MutableStateFlow<Preferences>(emptyPreferences())
        override val data: Flow<Preferences> = state
        override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences =
            transform(state.value).also { state.value = it }
    }
    private val clock = Clock.fixed(Instant.ofEpochMilli(1_000), ZoneOffset.UTC)
    private fun mark(x: Double, y: Double, angle: Double) = SurfaceMark(x, y, 4.0, angle, 6.0, 5)

    @Test
    fun `spots are remembered, counted again and forgotten`() = runTest {
        val repo = RememberedSpotsRepository(MemoryStore(), clock)
        assertThat(repo.current()).isEmpty()
        repo.remember(mark(12.0, 39.0, 90.0))
        repo.remember(mark(30.0, 50.0, 45.0))
        repo.remember(mark(63.0 - 12.4, 88.0 - 39.2, 92.0)) // the first spot, card turned round
        val first = RememberedSpot(12.0, 39.0, 90.0, 2, 1_000)
        assertThat(repo.current()).containsExactly(first, RememberedSpot(30.0, 50.0, 45.0, 1, 1_000)).inOrder()
        repo.forget(first)
        assertThat(repo.current()).hasSize(1)
        repo.forgetAll()
        assertThat(repo.current()).isEmpty()
    }
}

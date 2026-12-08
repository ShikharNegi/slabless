package app.slabless.data.grading

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import app.slabless.grading.RememberedSpot
import app.slabless.grading.RememberedSpots
import app.slabless.grading.SurfaceMark
import java.io.IOException
import java.time.Clock
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/**
 * The spots on card backs the user called "Not a flaw" and asked to remember ([RememberedSpot]), kept as JSON in
 * the app's settings (DataStore): a short list that belongs to the phone, not to any one pre-grade.
 */
@Singleton
class RememberedSpotsRepository @Inject constructor(
    private val dataStore: DataStore<Preferences>,
    private val clock: Clock,
) {
    val spots: Flow<List<RememberedSpot>> = dataStore.data
        .catch { e -> if (e is IOException) emit(emptyPreferences()) else throw e }
        .map { decode(it[KEY]) }
        .distinctUntilChanged()

    suspend fun current(): List<RememberedSpot> = spots.first()

    /** A back mark the user called Not a flaw: its spot is remembered, or counted once more. */
    suspend fun remember(mark: SurfaceMark) = change { RememberedSpots.remember(it, mark, clock.millis()) }

    suspend fun forget(spot: RememberedSpot) = change { list -> list.filterNot { it == spot } }

    suspend fun forgetAll() = change { emptyList() }

    private suspend fun change(f: (List<RememberedSpot>) -> List<RememberedSpot>) {
        dataStore.edit { prefs ->
            val next = f(decode(prefs[KEY]))
            if (next.isEmpty()) prefs.remove(KEY) else prefs[KEY] = json.encodeToString(ListSerializer(Stored.serializer()), next.map(Stored::of))
        }
    }

    @Serializable
    private data class Stored(val x: Double, val y: Double, val angle: Double, val cards: Int, val last: Long) {
        fun toSpot() = RememberedSpot(x, y, angle, cards, last)

        companion object {
            fun of(s: RememberedSpot) = Stored(s.xMm, s.yMm, s.angleDeg, s.cards, s.lastMillis)
        }
    }

    private companion object {
        val KEY = stringPreferencesKey("remembered_back_spots")
        val json = Json { ignoreUnknownKeys = true }

        fun decode(text: String?): List<RememberedSpot> =
            text?.let { runCatching { json.decodeFromString(ListSerializer(Stored.serializer()), it) }.getOrNull() }?.map { it.toSpot() }.orEmpty()
    }
}

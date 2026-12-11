package app.slabless.data.grading

import android.util.Log
import app.slabless.BuildConfig
import app.slabless.data.db.SlablessDatabase
import app.slabless.data.db.entity.PreGradeStatus
import app.slabless.data.db.entity.CardEntity
import app.slabless.di.IoDispatcher
import java.io.IOException
import javax.inject.Inject
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

/** Measures linked full-art fronts again, against the card's official picture ([PreGradeRepository.measureOnPrint]). */
class PreGradePrintCentering @Inject constructor(
    private val db: SlablessDatabase,
    private val repository: PreGradeRepository,
    private val http: OkHttpClient,
    @IoDispatcher private val io: CoroutineDispatcher,
) {
    /** False: a picture couldn't be fetched, try again later. */
    suspend fun measureLinked(): Boolean = withContext(io) {
        for (row in db.preGradeDao().all()) {
            // close-ups are lined up against the saved picture: not changed under them (their worker schedules this again)
            if (row.status == PreGradeStatus.ANALYSING || !repository.hasViews(row)) continue
            val card = row.cardId?.let { db.cardDao().getById(it) } ?: continue
            // TCGdex's own picture only: the app's other fallbacks are the user's photo or another printing's picture
            val url = card.imageLargeUrl?.takeIf { card.isFullArt }
            val official = try {
                if (url == null) null else http.newCall(Request.Builder().url(url).build()).execute().use { r ->
                    if (r.isSuccessful) r.body?.bytes() else if (r.code >= 500 || r.code == 429) return@withContext false else null
                }
            } catch (e: IOException) {
                return@withContext false
            }
            val before = row.frontCentering()
            if (official != null) repository.measureOnPrint(row.id, official)
            repository.dropViews(row)
            if (BuildConfig.DEBUG) Log.d("PrintCentering", "${card.id}: url $url, ${official?.size} bytes, $before -> ${repository.get(row.id)?.frontCentering()}")
        }
        true
    }
}

/**
 * shortcut: numbered above the set's printed total; widen to subsets ("GG44") and reprints when a recording shows
 * their borders misread too.
 */
internal val CardEntity.isFullArt: Boolean
    get() = setPrintedTotal != null && (number.toIntOrNull() ?: 0) > setPrintedTotal

package app.slabless.data.cards

import app.slabless.data.db.dao.SetDao
import app.slabless.data.db.entity.SetEntity
import app.slabless.data.remote.TcgdexApi
import java.io.IOException
import java.time.Clock
import java.time.Duration
import javax.inject.Inject
import javax.inject.Singleton
import retrofit2.HttpException

/** Local copy of TCGdex's set list, refreshed at most weekly, plus lazily fetched set details. */
@Singleton
class SetRepository @Inject constructor(
    private val api: TcgdexApi,
    private val dao: SetDao,
    private val clock: Clock,
) {
    /**
     * Refreshes the set list if it is missing or older than a week. If the refresh fails but
     * an older list exists, the old one is used; with no list at all the error propagates.
     */
    suspend fun ensureFresh() {
        val last = dao.lastListedAt()
        if (last != null && clock.millis() - last < MAX_AGE.toMillis()) return
        try {
            val now = clock.millis()
            dao.mergeListed(
                api.sets().map {
                    SetEntity(
                        id = it.id,
                        name = it.name,
                        printedTotal = it.cardCount.official,
                        total = it.cardCount.total,
                        listedAt = now,
                    )
                },
            )
        } catch (e: IOException) {
            if (last == null) throw e
        } catch (e: HttpException) {
            if (last == null) throw e
        }
    }

    suspend fun setsWithPrintedTotal(total: Int): List<SetEntity> =
        dao.findByPrintedTotal(total).filterNot { TcgdexFilters.isPocketSet(it.id) }

    /**
     * How new each set is: its place in TCGdex's set list (oldest first), higher = newer. Refreshes the list
     * if it's stale; an empty map when there is none (offline on first use).
     */
    suspend fun listOrder(): Map<String, Int> {
        try {
            ensureFresh()
        } catch (e: IOException) {
            return emptyMap()
        }
        return dao.idsInListOrder().withIndex().associate { (i, id) -> id to i }
    }

    /** Set with series and code filled in; fetched once and then served from the database. */
    suspend fun details(setId: String): SetEntity? {
        val cached = dao.getById(setId)
        if (cached?.detailsFetchedAt != null) return cached
        val remote = api.set(setId)
        val merged = (cached ?: SetEntity(
            id = remote.id,
            name = remote.name,
            printedTotal = remote.cardCount.official,
            total = remote.cardCount.total,
            listedAt = 0,
        )).copy(
            serieId = remote.serie?.id,
            serieName = remote.serie?.name,
            abbreviation = remote.abbreviation?.official,
            releaseDate = remote.releaseDate,
            detailsFetchedAt = clock.millis(),
        )
        dao.upsert(merged)
        return merged
    }

    companion object {
        val MAX_AGE: Duration = Duration.ofDays(7)
    }
}

/** TCGdex also hosts cards from the separate mobile "Pocket" game; those are never physical cards. */
object TcgdexFilters {
    private val POCKET_SET = Regex("^(A\\d+[a-z]?|B\\d+[a-z]?|P-[A-Z])$")

    fun isPocketSet(setId: String): Boolean = POCKET_SET.matches(setId)

    fun isPocketCard(id: String, image: String?): Boolean =
        image?.contains("/tcgp/") == true || isPocketSet(id.substringBeforeLast('-'))
}

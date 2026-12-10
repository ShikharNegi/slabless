package app.slabless.data.sets

import app.slabless.data.cards.TcgdexFilters
import app.slabless.data.collection.CollectionRepository
import app.slabless.data.db.SlablessDatabase
import app.slabless.data.db.entity.SetCardEntity
import app.slabless.data.db.entity.SetEntity
import app.slabless.data.remote.TcgdexApi
import java.io.IOException
import java.time.Clock
import java.time.Duration
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import retrofit2.HttpException

/**
 * Set progress: which sets you own cards from, how complete each is, and a set's full card list. The list comes from
 * TCGdex (one request per set, when its page is first opened), is saved in `set_cards` and refreshed weekly, like the
 * set list. Everything else is worked out from the collection on the phone.
 */
@Singleton
class SetProgressRepository @Inject constructor(
    private val api: TcgdexApi,
    private val db: SlablessDatabase,
    private val collection: CollectionRepository,
    private val clock: Clock,
) {
    enum class ListLoad { FRESH, LOADED, OFFLINE, FAILED }

    /** Every set in the local set list, by id (names, codes, release dates). */
    fun observeSets(): Flow<Map<String, SetEntity>> = db.setDao().observeAll().map { sets -> sets.associateBy { it.id } }

    @OptIn(ExperimentalCoroutinesApi::class)
    fun observePage(setId: String): Flow<SetPageModel> =
        db.setDao().observeAll().map { SetProgress.classicOf(setId, it)?.id }.distinctUntilChanged().flatMapLatest { classicId ->
            if (classicId == null) {
                observeOne(setId)
            } else {
                combine(observeOne(setId), observeOne(classicId)) { page, classic -> page.copy(classic = classic) }
            }
        }

    private fun observeOne(setId: String): Flow<SetPageModel> = combine(
        db.setDao().observe(setId),
        db.setCardDao().observeForSet(setId),
        collection.observeCollection().map { cards -> cards.filter { it.setId == setId } },
    ) { set, list, owned -> SetProgress.page(setId, set, list, owned) }

    /** The set's Classic Collection, if it has one (from the local set list). */
    suspend fun classicOf(setId: String): SetEntity? = SetProgress.classicOf(setId, db.setDao().classicCollections())

    /** Loads the set's card list (and its details) if it was never loaded or is over a week old. One request at most. */
    suspend fun ensureCards(setId: String): ListLoad {
        val set = db.setDao().getById(setId)
        val fetched = set?.cardsFetchedAt
        if (fetched != null && clock.millis() - fetched < MAX_AGE.toMillis()) return ListLoad.FRESH
        return try {
            val remote = api.set(setId)
            val now = clock.millis()
            val cards = remote.cards
                .filterNot { TcgdexFilters.isPocketCard(it.id, it.image) }
                .mapIndexed { i, c -> SetCardEntity(c.id, setId, c.localId, c.name, c.image, i) }
            db.setCardDao().replaceForSet(setId, cards)
            db.reprintPictureDao().applyToSetCards()
            db.setDao().upsert(
                (set ?: SetEntity(remote.id, remote.name, remote.cardCount.official, remote.cardCount.total, listedAt = 0)).copy(
                    serieId = remote.serie?.id,
                    serieName = remote.serie?.name,
                    abbreviation = remote.abbreviation?.official,
                    releaseDate = remote.releaseDate,
                    detailsFetchedAt = now,
                    cardsFetchedAt = now,
                ),
            )
            ListLoad.LOADED
        } catch (e: CancellationException) {
            throw e
        } catch (e: IOException) {
            ListLoad.OFFLINE
        } catch (e: HttpException) {
            ListLoad.FAILED
        }
    }

    companion object {
        val MAX_AGE: Duration = Duration.ofDays(7)
    }
}

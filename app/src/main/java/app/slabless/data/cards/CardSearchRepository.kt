package app.slabless.data.cards

import app.slabless.data.db.SlablessDatabase
import app.slabless.data.remote.TcgdexApi
import app.slabless.scan.CollectorNumberParser
import app.slabless.scan.NameSimilarity
import app.slabless.scan.ScanReading
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import retrofit2.HttpException

/** One search result row. Price is only known for cards already stored on the phone. */
data class SearchHit(
    val cardId: String,
    val name: String,
    val setName: String?,
    val setCode: String?,
    /** As printed, e.g. "125/197". */
    val number: String,
    val imageUrl: String?,
    val priceCents: Long?,
    val priceCurrency: String?,
    val ownedQuantity: Int,
)

sealed interface SearchOutcome {
    data class Results(val hits: List<SearchHit>) : SearchOutcome
    data object Offline : SearchOutcome
    data class Failed(val code: Int) : SearchOutcome
}

/**
 * Manual card search by name or collector number.
 * - [local]: live while typing, over cards stored on the phone (works offline).
 * - [remote]: on submit. A number ("125/197", "TG12") uses the scanner's lookup; a name uses
 *   one TCGdex search request whose results are named via the locally stored set list.
 *   Full details/prices load when a card's page opens.
 */
@Singleton
class CardSearchRepository @Inject constructor(
    private val api: TcgdexApi,
    private val lookup: CardLookupRepository,
    private val sets: SetRepository,
    private val db: SlablessDatabase,
) {
    fun local(query: String): Flow<List<SearchHit>> {
        val q = query.trim()
        val number = CollectorNumberParser.parse(q)
        val numberInt = number?.number?.toIntOrNull() ?: q.toIntOrNull() ?: 0
        val numberRaw = number?.number?.takeIf { it.toIntOrNull() == null } ?: ""
        val name = if (number != null || q.toIntOrNull() != null) "" else q
        return db.cardDao().searchLocal(name, numberInt, numberRaw, number?.numericTotal).map { rows ->
            rows.map { row ->
                val c = row.card
                SearchHit(
                    cardId = c.id, name = c.name, setName = c.setName, setCode = c.setCode,
                    number = CollectorNumberFormat.display(c.number, c.setPrintedTotal),
                    imageUrl = c.imageSmallUrl, priceCents = c.latestPriceCents, priceCurrency = c.latestPriceCurrency,
                    ownedQuantity = row.ownedQuantity,
                )
            }
        }
    }

    suspend fun remote(query: String): SearchOutcome {
        val q = query.trim()
        if (q.isEmpty()) return SearchOutcome.Results(emptyList())
        val number = CollectorNumberParser.parse(q)
        return if (number != null) byNumber(ScanReading(number, null)) else byName(q)
    }

    private suspend fun byNumber(reading: ScanReading): SearchOutcome =
        when (val result = lookup.lookup(reading)) {
            is LookupResult.Found -> {
                val owned = ownedById(result.matches.map { it.card.id })
                SearchOutcome.Results(
                    result.matches.map { m ->
                        val c = m.card
                        SearchHit(
                            cardId = c.id, name = c.name, setName = c.setName, setCode = c.setCode,
                            number = CollectorNumberFormat.display(c.number, c.setPrintedTotal),
                            imageUrl = c.imageSmallUrl, priceCents = c.latestPriceCents,
                            priceCurrency = c.latestPriceCurrency, ownedQuantity = owned[c.id] ?: 0,
                        )
                    },
                )
            }
            LookupResult.NotFound -> SearchOutcome.Results(emptyList())
            LookupResult.Offline -> SearchOutcome.Offline
            is LookupResult.Failed -> SearchOutcome.Failed(result.code)
        }

    private suspend fun byName(name: String): SearchOutcome = try {
        sets.ensureFresh()
        val briefs = api.searchByName("like:$name", perPage = NAME_RESULTS)
            .filterNot { TcgdexFilters.isPocketCard(it.id, it.image) }
            .sortedByDescending { NameSimilarity.score(name, it.name) }
        val owned = ownedById(briefs.map { it.id })
        val cached = db.cardDao().getByIds(briefs.map { it.id }).associateBy { it.id }
        SearchOutcome.Results(
            briefs.map { b ->
                val setId = b.id.substringBeforeLast('-')
                val set = db.setDao().getById(setId)
                val total = set?.printedTotal?.takeUnless { setId in CollectorNumberFormat.PROMO_SETS }
                val stored = cached[b.id]
                SearchHit(
                    cardId = b.id, name = b.name, setName = set?.name, setCode = set?.abbreviation,
                    number = CollectorNumberFormat.display(b.localId, total),
                    imageUrl = b.image?.let { "$it/low.webp" },
                    priceCents = stored?.latestPriceCents, priceCurrency = stored?.latestPriceCurrency,
                    ownedQuantity = owned[b.id] ?: 0,
                )
            },
        )
    } catch (e: CancellationException) {
        throw e
    } catch (e: IOException) {
        SearchOutcome.Offline
    } catch (e: HttpException) {
        SearchOutcome.Failed(e.code())
    }

    private suspend fun ownedById(ids: List<String>): Map<String, Int> =
        if (ids.isEmpty()) emptyMap() else db.cardDao().ownedQuantities(ids).associate { it.cardId to it.quantity }

    companion object {
        const val NAME_RESULTS = 60
    }
}

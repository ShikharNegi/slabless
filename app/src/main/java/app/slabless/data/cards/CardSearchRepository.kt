package app.slabless.data.cards

import app.slabless.data.db.SlablessDatabase
import app.slabless.data.db.entity.CardLanguage
import app.slabless.data.db.entity.reprintName
import app.slabless.data.remote.TcgdexApi
import app.slabless.data.remote.TcgdexCardBrief
import app.slabless.data.remote.TcgdexLanguages
import app.slabless.data.sets.SetProgressRepository
import app.slabless.scan.NameSimilarity
import app.slabless.scan.ScanReading
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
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
    /** The name in another language that the search matched ("Glutgeweih"), shown with the English one. */
    val printedName: String? = null,
)

sealed interface SearchOutcome {
    data class Results(val hits: List<SearchHit>) : SearchOutcome
    data object Offline : SearchOutcome
    data class Failed(val code: Int) : SearchOutcome
}

/**
 * Manual card search by name, collector number, or both ([SearchQuery]: "greninja 100").
 * - [local]: live while typing, over cards stored on the phone (works offline).
 * - [remote]: on submit; see there. Name searches are one TCGdex request whose results are
 *   named via the locally stored set list.
 *   Full details/prices load when a card's page opens.
 */
@Singleton
class CardSearchRepository @Inject constructor(
    private val api: TcgdexApi,
    private val lookup: CardLookupRepository,
    private val sets: SetRepository,
    private val db: SlablessDatabase,
    private val setCards: SetProgressRepository,
    /** TCGdex in the other languages; null: English only. */
    private val languages: TcgdexLanguages? = null,
) {
    fun local(query: String): Flow<List<SearchHit>> {
        val q = SearchQuery.parse(query)
        val number = q.number
        val numberInt = number?.number?.toIntOrNull() ?: 0
        val numberRaw = number?.number?.takeIf { it.toIntOrNull() == null } ?: ""
        return db.cardDao().searchLocal(q.name, numberInt, numberRaw, number?.numericTotal).map { rows ->
            rows.map { row ->
                val c = row.card
                SearchHit(
                    cardId = c.id, name = c.displayName, setName = c.setName, setCode = c.setCode,
                    number = CollectorNumberFormat.display(c.number, c.setPrintedTotal),
                    imageUrl = c.smallPicture, priceCents = c.latestPriceCents, priceCurrency = c.latestPriceCurrency,
                    ownedQuantity = row.ownedQuantity,
                    printedName = row.printedName,
                )
            }
        }
    }

    /**
     * - number only ("125/197", "TG12"): the scanner's lookup.
     * - name and a full number ("greninja 100/086"): the lookup, cards with that name first.
     * - name and a plain number ("greninja 100"): one name search narrowed by number; if that
     *   finds nothing (e.g. a mistyped number), the plain name search.
     * - name only: one name search.
     * - name (and maybe a plain number) with a word or two of a set's name or its code ("leafling ember", "crown
     *   leafling 7"): the card lists of the sets those words fit ([SetNameMatch], one request per set the first time,
     *   then kept a week), cards with that name in them. The whole text is still searched as a name too, and cards
     *   really named that way come first (a set word can be part of a card's name).
     *
     * Nothing found by an English name: the name is searched in the other languages ([inOtherLanguages]).
     */
    suspend fun remote(query: String): SearchOutcome {
        val q = SearchQuery.parse(query)
        val outcome = inEnglish(q)
        val none = outcome is SearchOutcome.Results && outcome.hits.isEmpty()
        return if (none && languages != null && q.name.length >= MIN_FOREIGN_NAME) inOtherLanguages(q, languages) else outcome
    }

    /**
     * The name in each other language, until one knows it (at most one request each); shown under the cards' English
     * names, with the name typed. The ids are the same in every language.
     */
    private suspend fun inOtherLanguages(q: SearchQuery, languages: TcgdexLanguages): SearchOutcome = try {
        val number = q.plainNumber ?: q.number?.number?.filter(Char::isDigit)?.toIntOrNull()
        var hits = emptyList<SearchHit>()
        for (language in CardLanguage.TRANSLATIONS) {
            val found = languages.of(language).searchByName("like:${q.name}", perPage = NAME_RESULTS, localId = number?.let { "like:$it" })
                .filterNot { TcgdexFilters.isPocketCard(it.id, it.image) }
                .filter { number == null || it.localId.filter(Char::isDigit).toIntOrNull() == number }
                .sortedByDescending { NameSimilarity.score(q.name, it.name) }
            if (found.isEmpty()) continue
            hits = hitsOf(found, printed = true)
            break
        }
        SearchOutcome.Results(hits)
    } catch (e: IOException) {
        SearchOutcome.Offline
    } catch (e: HttpException) {
        SearchOutcome.Failed(e.code())
    }

    private suspend fun inEnglish(q: SearchQuery): SearchOutcome {
        val number = q.number
        val setMatch = if (q.name.isNotEmpty() && (number == null || q.plainNumber != null)) setMatch(q.name) else null
        return when {
            q.isEmpty -> SearchOutcome.Results(emptyList())
            setMatch != null -> withSet(q, setMatch)
            number == null -> byName(q.name)
            q.name.isEmpty() -> byNumber(ScanReading(number, null))
            q.plainNumber != null -> byNameAndNumber(q.name, q.plainNumber!!)
            else -> byNumber(ScanReading(number, q.name)).let { outcome ->
                if (outcome !is SearchOutcome.Results) return outcome
                val (named, others) = outcome.hits.partition { it.name.contains(q.name, ignoreCase = true) }
                SearchOutcome.Results(named + others)
            }
        }
    }

    private suspend fun setMatch(name: String): SetNameMatch? {
        sets.ensureFresh()
        return SetNameMatch.find(name, db.setDao().observeAll().first())
    }

    private suspend fun withSet(q: SearchQuery, match: SetNameMatch): SearchOutcome {
        val whole = q.plainNumber?.let { byNameAndNumber(q.name, it) } ?: byName(q.name)
        val inSets = inSets(match, q.plainNumber)
        val wholeHits = (whole as? SearchOutcome.Results)?.hits.orEmpty()
        return when {
            inSets == null && whole !is SearchOutcome.Results -> whole
            else -> SearchOutcome.Results((wholeHits + inSets.orEmpty()).distinctBy { it.cardId })
        }
    }

    /** Cards of [match]'s sets whose name holds its name part (and with that number); null when no list could load. */
    private suspend fun inSets(match: SetNameMatch, number: Int?): List<SearchHit>? {
        var anyList = false
        val rows = match.sets.flatMap { set ->
            setCards.ensureCards(set.id)
            val list = db.setCardDao().forSet(set.id)
            if (list.isNotEmpty()) anyList = true
            list.filter { c ->
                NameSimilarity.normalize(c.name).contains(NameSimilarity.normalize(match.name)) &&
                    (number == null || c.localId.filter(Char::isDigit).toIntOrNull() == number) &&
                    !TcgdexFilters.isPocketCard(c.cardId, c.image)
            }.map { set to it }
        }
        if (!anyList) return null
        val owned = ownedById(rows.map { it.second.cardId })
        val cached = db.cardDao().getByIds(rows.map { it.second.cardId }).associateBy { it.id }
        return rows.map { (s0, c) ->
            // the set row may have gained its details (code, release date) while its list loaded
            val set = db.setDao().getById(s0.id) ?: s0
            val total = set.printedTotal?.takeUnless { set.id in CollectorNumberFormat.PROMO_SETS }
            val stored = cached[c.cardId]
            SearchHit(
                cardId = c.cardId, name = if (c.showsStandIn && !c.cardId.startsWith("ja@")) reprintName(c.name) else c.name, setName = set.name, setCode = set.abbreviation,
                number = CollectorNumberFormat.display(c.localId, total),
                imageUrl = c.picture,
                priceCents = stored?.latestPriceCents, priceCurrency = stored?.latestPriceCurrency,
                ownedQuantity = owned[c.cardId] ?: 0,
            )
        }
    }

    private suspend fun byNameAndNumber(name: String, number: Int): SearchOutcome {
        val narrowed = byName(name, localId = "like:$number") { brief -> brief.localId.filter(Char::isDigit).toIntOrNull() == number }
        return if (narrowed is SearchOutcome.Results && narrowed.hits.isEmpty()) byName(name) else narrowed
    }

    private suspend fun byNumber(reading: ScanReading): SearchOutcome =
        when (val result = lookup.lookup(reading)) {
            is LookupResult.Found -> {
                val owned = ownedById(result.matches.map { it.card.id })
                SearchOutcome.Results(
                    result.matches.map { m ->
                        val c = m.card
                        SearchHit(
                            cardId = c.id, name = c.displayName, setName = c.setName, setCode = c.setCode,
                            number = CollectorNumberFormat.display(c.number, c.setPrintedTotal),
                            imageUrl = c.smallPicture, priceCents = c.latestPriceCents,
                            priceCurrency = c.latestPriceCurrency, ownedQuantity = owned[c.id] ?: 0,
                        )
                    },
                )
            }
            LookupResult.NotFound -> SearchOutcome.Results(emptyList())
            LookupResult.Offline -> SearchOutcome.Offline
            is LookupResult.Failed -> SearchOutcome.Failed(result.code)
        }

    private suspend fun byName(
        name: String,
        localId: String? = null,
        keep: (TcgdexCardBrief) -> Boolean = { true },
    ): SearchOutcome = try {
        sets.ensureFresh()
        val briefs = api.searchByName("like:$name", perPage = NAME_RESULTS, localId = localId)
            .filterNot { TcgdexFilters.isPocketCard(it.id, it.image) }
            .filter(keep)
            .sortedByDescending { NameSimilarity.score(name, it.name) }
        SearchOutcome.Results(hitsOf(briefs))
    } catch (e: CancellationException) {
        throw e
    } catch (e: IOException) {
        SearchOutcome.Offline
    } catch (e: HttpException) {
        SearchOutcome.Failed(e.code())
    }

    /** [printed]: the briefs come from another language; their name is the printed one, the English one is what's stored. */
    private suspend fun hitsOf(briefs: List<TcgdexCardBrief>, printed: Boolean = false): List<SearchHit> {
        val owned = ownedById(briefs.map { it.id })
        val cached = db.cardDao().getByIds(briefs.map { it.id }).associateBy { it.id }
        return briefs.map { b ->
            val setId = b.id.substringBeforeLast('-')
            val set = db.setDao().getById(setId)
            val total = set?.printedTotal?.takeUnless { setId in CollectorNumberFormat.PROMO_SETS }
            val stored = cached[b.id]
            val english = if (printed) stored?.name ?: db.setCardDao().getById(b.id)?.name else null
            SearchHit(
                cardId = b.id, name = english ?: b.name, setName = set?.name, setCode = set?.abbreviation,
                number = CollectorNumberFormat.display(b.localId, total),
                imageUrl = b.image?.let { "$it/low.webp" },
                priceCents = stored?.latestPriceCents, priceCurrency = stored?.latestPriceCurrency,
                ownedQuantity = owned[b.id] ?: 0,
                printedName = b.name.takeIf { english != null && it != english },
            )
        }
    }

    private suspend fun ownedById(ids: List<String>): Map<String, Int> =
        if (ids.isEmpty()) emptyMap() else db.cardDao().ownedQuantities(ids).associate { it.cardId to it.quantity }

    companion object {
        const val NAME_RESULTS = 60
        /** Names shorter than this aren't tried in the other languages. */
        private const val MIN_FOREIGN_NAME = 4
    }
}

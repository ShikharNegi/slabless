package app.slabless.data.cards

import app.slabless.data.db.SlablessDatabase
import app.slabless.data.db.entity.CardEntity
import app.slabless.data.db.entity.CardVariantEntity
import app.slabless.data.db.entity.PriceSource
import app.slabless.data.db.entity.details
import app.slabless.data.remote.TcgdexApi
import app.slabless.data.remote.TcgdexCard
import app.slabless.data.remote.TcgdexPrices
import app.slabless.data.remote.TcgdexVariants
import app.slabless.scan.CollectorNumber
import app.slabless.scan.NameSimilarity
import app.slabless.scan.ScanReading
import androidx.room.withTransaction
import java.io.IOException
import java.time.Clock
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import retrofit2.HttpException

/** A candidate card for a scan, already cached in the `cards` table, with its variants. */
data class CardMatch(
    val card: CardEntity,
    val cardmarketEurCents: Long?,
    val tcgplayerUsdCents: Long?,
    /** Printing variants, plain ones first; empty if TCGdex lists none. */
    val variants: List<CardVariantEntity> = emptyList(),
) {
    /** The variant most people own (plain normal, else plain holo). */
    val defaultVariant: CardVariantEntity? get() = variants.minByOrNull { it.sortOrder }
}

/** What screens and the pending-scan queue need from card lookup; faked in ViewModel tests. */
interface CardLookup {
    suspend fun lookup(reading: ScanReading): LookupResult
    suspend fun cachedMatches(ids: List<String>): List<CardMatch>
}

sealed interface LookupResult {
    data class Found(val matches: List<CardMatch>) : LookupResult
    data object NotFound : LookupResult
    /** No connection: the scan should be saved as pending. */
    data object Offline : LookupResult
    /** TCGdex answered with an error. [retryable] for 5xx/429 (also saved as pending). */
    data class Failed(val code: Int, val retryable: Boolean) : LookupResult
}

/**
 * Turns a scan reading into candidate cards:
 * 1. "125/197": the sets whose printed total is 197, then that number in each set.
 * 2. Subset/promo numbers ("TG12", "SWSH123"): exact search on the number.
 * 3. Otherwise, or if nothing matched: search by the OCR'd name.
 * Candidates are ranked by name similarity and cached locally so they can be shown offline.
 */
@Singleton
class CardLookupRepository @Inject constructor(
    private val api: TcgdexApi,
    private val sets: SetRepository,
    private val db: SlablessDatabase,
    private val clock: Clock,
) : CardLookup {
    override suspend fun lookup(reading: ScanReading): LookupResult = try {
        val cards = findCandidates(reading)
        val physical = cards.filterNot { TcgdexFilters.isPocketCard(it.id, it.image) }.distinctBy { it.id }
        if (physical.isEmpty()) LookupResult.NotFound else LookupResult.Found(cacheAndRank(physical, reading.name))
    } catch (e: CancellationException) {
        throw e
    } catch (e: IOException) {
        LookupResult.Offline
    } catch (e: HttpException) {
        LookupResult.Failed(e.code(), retryable = e.code() >= 500 || e.code() == 429)
    }

    /** Rebuilds matches for cached card ids (pending scans), keeping the given order. */
    override suspend fun cachedMatches(ids: List<String>): List<CardMatch> {
        val byId = db.cardDao().getByIds(ids).associateBy { it.id }
        return ids.mapNotNull { byId[it] }.map { card ->
            CardMatch(
                card = card,
                cardmarketEurCents = card.latestPriceCents.takeIf { card.latestPriceSource == PriceSource.CARDMARKET },
                tcgplayerUsdCents = card.latestPriceCents.takeIf { card.latestPriceSource == PriceSource.TCGPLAYER },
                variants = db.cardVariantDao().forCard(card.id),
            )
        }
    }

    private suspend fun findCandidates(reading: ScanReading): List<TcgdexCard> {
        val number = reading.collectorNumber
        val byNumber = when {
            number == null -> emptyList()
            number.numericTotal != null -> bySetTotal(number, number.numericTotal!!)
            else -> byExactNumber(number, reading.name)
        }
        if (byNumber.isNotEmpty()) return byNumber
        val name = reading.name?.takeIf { it.isNotBlank() } ?: return emptyList()
        return byName(name)
    }

    private suspend fun bySetTotal(number: CollectorNumber, total: Int): List<TcgdexCard> {
        sets.ensureFresh()
        return sets.setsWithPrintedTotal(total).take(MAX_SETS).mapNotNull { set ->
            notFoundAsNull { api.cardInSet(set.id, number.normalizedNumber) }
        }
    }

    private suspend fun byExactNumber(number: CollectorNumber, name: String?): List<TcgdexCard> {
        // Newer promo sets store the bare number ("049" in set "svp"); older ones keep the
        // prefix in the number ("SWSH123" in "swshp"), which the search below finds.
        DIGIT_ONLY_PROMO_SETS.entries.firstOrNull { number.number.startsWith(it.key) }?.let { (prefix, setId) ->
            return listOfNotNull(notFoundAsNull { api.cardInSet(setId, number.number.removePrefix(prefix)) })
        }
        val briefs = api.searchByLocalId("eq:${number.number}")
            .filterNot { TcgdexFilters.isPocketCard(it.id, it.image) }
        val ranked = if (name == null) briefs else briefs.sortedByDescending { NameSimilarity.score(name, it.name) }
        return ranked.take(MAX_DETAILS).mapNotNull { notFoundAsNull { api.card(it.id) } }
    }

    private suspend fun byName(name: String): List<TcgdexCard> =
        api.searchByName("like:$name")
            .filterNot { TcgdexFilters.isPocketCard(it.id, it.image) }
            .sortedByDescending { NameSimilarity.score(name, it.name) }
            .take(MAX_DETAILS)
            .mapNotNull { notFoundAsNull { api.card(it.id) } }

    /**
     * Stores candidates (with set code and prices) in `cards`, without touching owned copies,
     * and orders them: best name match first, then newest set (ties are common, e.g. two
     * different sets both have 165 cards).
     */
    private suspend fun cacheAndRank(cards: List<TcgdexCard>, name: String?): List<CardMatch> {
        val setInfo = cards.map { it.set.id }.distinct().associateWith { setId ->
            // Best effort: missing set details must not fail the whole lookup.
            runCatching { sets.details(setId) }.getOrNull()
        }
        val now = clock.millis()
        val matches = cards.map { remote ->
            val variantInfos = TcgdexVariants.parse(remote.variantsDetailed)
            val default = TcgdexVariants.default(variantInfos)
            // Headline price = the default variant's, so a reverse-holo price never stands in
            // for the normal card. Cards without variant data use the card-level price.
            val eur = if (default != null) default.cardmarketEurCents else TcgdexPrices.cardmarketEurCents(remote.pricing)
            val usd = if (default != null) default.tcgplayerUsdCents else TcgdexPrices.tcgplayerUsdCents(remote.pricing)
            val variantRows = variantInfos.map {
                CardVariantEntity(
                    cardId = remote.id,
                    variantId = it.key,
                    type = it.type,
                    label = it.label,
                    sortOrder = it.sortOrder,
                    cardmarketEurCents = it.cardmarketEurCents,
                    tcgplayerUsdCents = it.tcgplayerUsdCents,
                    pricesUpdatedAt = now,
                )
            }
            val card = CardEntity(
                id = remote.id,
                name = remote.name,
                setId = remote.set.id,
                setName = remote.set.name,
                setCode = setInfo[remote.set.id]?.abbreviation,
                number = remote.localId,
                setPrintedTotal = remote.set.cardCount.official
                    .takeUnless { remote.set.id in CollectorNumberFormat.PROMO_SETS },
                rarity = remote.rarity,
                imageSmallUrl = remote.image?.let { "$it/low.webp" },
                imageLargeUrl = remote.image?.let { "$it/high.webp" },
                latestPriceCents = eur ?: usd,
                latestPriceCurrency = when { eur != null -> "EUR"; usd != null -> "USD"; else -> null },
                latestPriceSource = when { eur != null -> PriceSource.CARDMARKET; usd != null -> PriceSource.TCGPLAYER; else -> null },
                priceUpdatedAt = if (eur != null || usd != null) now else null,
            )
            CardMatch(card, eur, usd, variantRows)
        }
        db.withTransaction {
            val dao = db.cardDao()
            matches.forEach { (card, _, _, variantRows) ->
                val existing = dao.getById(card.id)
                if (existing == null) {
                    dao.insertIfAbsent(card)
                } else {
                    dao.updateDetails(card.details())
                    // Same rule as CollectionRepository: a TCGplayer price never replaces a Cardmarket one.
                    val replaces = card.latestPriceSource == PriceSource.CARDMARKET ||
                        existing.latestPriceSource != PriceSource.CARDMARKET
                    if (card.latestPriceCents != null && replaces) {
                        dao.updateLatestPrice(card.id, card.latestPriceCents, card.latestPriceCurrency!!, card.latestPriceSource!!, now)
                    }
                }
                db.cardVariantDao().upsertAll(variantRows)
            }
        }
        return matches.sortedWith(
            compareByDescending<CardMatch> { m -> name?.let { NameSimilarity.score(it, m.card.name) } ?: 0.0 }
                .thenByDescending { m -> setInfo[m.card.setId]?.releaseDate.orEmpty() },
        )
    }

    private suspend fun <T> notFoundAsNull(block: suspend () -> T): T? = try {
        block()
    } catch (e: HttpException) {
        if (e.code() == 404) null else throw e
    }

    private companion object {
        const val MAX_SETS = 6
        const val MAX_DETAILS = 8
        val DIGIT_ONLY_PROMO_SETS = mapOf("SVP" to "svp", "MEP" to "mep")
    }
}

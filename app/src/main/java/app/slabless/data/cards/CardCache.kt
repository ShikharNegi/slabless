package app.slabless.data.cards

import androidx.room.withTransaction
import app.slabless.data.db.SlablessDatabase
import app.slabless.data.db.entity.CardEntity
import app.slabless.data.db.entity.CardVariantEntity
import app.slabless.data.db.entity.PriceSource
import app.slabless.data.db.entity.details
import app.slabless.data.remote.TcgdexCard
import app.slabless.data.remote.TcgdexCardBrief
import app.slabless.data.remote.TcgdexPrices
import app.slabless.data.remote.TcgdexVariants
import java.time.Clock
import javax.inject.Inject
import javax.inject.Singleton

/** A TCGdex card after mapping and storing, plus its set's release date (for ranking). */
data class StoredCard(val match: CardMatch, val setReleaseDate: String?)

/**
 * Maps TCGdex cards to our entities and stores them: card details, set code, headline price
 * and every variant with its own prices. Used by scanning (candidates) and by the daily
 * price refresh, so both write exactly the same way. Owned copies are never touched.
 */
@Singleton
class CardCache @Inject constructor(
    private val db: SlablessDatabase,
    private val sets: SetRepository,
    private val clock: Clock,
) {
    suspend fun store(cards: List<TcgdexCard>): List<StoredCard> {
        val setInfo = cards.map { it.set.id }.distinct().associateWith { setId ->
            // Best effort: missing set details must not fail the whole operation.
            runCatching { sets.details(setId) }.getOrNull()
        }
        val now = clock.millis()
        val stored = cards.map { remote ->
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
                    cardmarketAvg7Cents = it.cardmarketAvg7Cents,
                    cardmarketAvg30Cents = it.cardmarketAvg30Cents,
                    cardmarketProductId = it.cardmarketProductId,
                    tcgplayerProductId = it.tcgplayerProductId,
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
                // Marks the card as refreshed even when TCGdex has no price, so the daily
                // refresh doesn't retry a priceless card every run.
                priceUpdatedAt = now,
            )
            StoredCard(CardMatch(card, eur, usd, variantRows), setInfo[remote.set.id]?.releaseDate)
        }
        db.withTransaction {
            val dao = db.cardDao()
            stored.forEach { (match) ->
                val card = match.card
                val existing = dao.getById(card.id)
                if (existing == null) {
                    dao.insertIfAbsent(card)
                } else {
                    dao.updateDetails(card.details())
                    // TCGdex has a picture now: it replaces the user's own (the file goes at the next start-up clean-up)
                    if (card.imageSmallUrl != null && existing.ownPicture != null) dao.setOwnPicture(card.id, null)
                    // Same rule as CollectionRepository: a TCGplayer price never replaces a Cardmarket one.
                    val replaces = card.latestPriceSource == PriceSource.CARDMARKET ||
                        existing.latestPriceSource != PriceSource.CARDMARKET
                    if (card.latestPriceCents != null && replaces) {
                        dao.updateLatestPrice(card.id, card.latestPriceCents, card.latestPriceCurrency!!, card.latestPriceSource!!, now)
                    } else {
                        dao.markPriceChecked(card.id, now)
                    }
                }
                db.cardVariantDao().upsertAll(match.variants)
                // Stored before TcgdexVariants.PLACEHOLDER_ID was left out: drop it, and its copies and tray rows
                // become "no printing chosen", priced at the card's own price
                db.cardVariantDao().delete(card.id, TcgdexVariants.PLACEHOLDER_ID)
                db.collectionDao().clearVariant(card.id, TcgdexVariants.PLACEHOLDER_ID)
                db.scanBatchDao().clearVariant(card.id, TcgdexVariants.PLACEHOLDER_ID)
            }
            db.reprintPictureDao().applyToCards() // a reprint stored again keeps its original's picture
        }
        return stored
    }

    /**
     * Cards known only from a search's briefs (name, number, picture), stored without prices so they can be offered
     * by their picture; the set's name and code come from the local set list. Cards already stored are left as they
     * are. Details and prices follow when one is chosen ([CardLookup.completeDetails]) or its page opens.
     */
    suspend fun storeBriefs(briefs: List<TcgdexCardBrief>): List<CardMatch> = db.withTransaction {
        val dao = db.cardDao()
        briefs.map { brief ->
            val existing = dao.getById(brief.id)
            if (existing != null) {
                CardMatch(
                    card = existing,
                    cardmarketEurCents = existing.latestPriceCents.takeIf { existing.latestPriceSource == PriceSource.CARDMARKET },
                    tcgplayerUsdCents = existing.latestPriceCents.takeIf { existing.latestPriceSource == PriceSource.TCGPLAYER },
                    variants = db.cardVariantDao().forCard(existing.id),
                )
            } else {
                val setId = brief.id.substringBeforeLast('-')
                val set = db.setDao().getById(setId)
                val card = CardEntity(
                    id = brief.id,
                    name = brief.name,
                    setId = setId,
                    setName = set?.name ?: setId,
                    setCode = set?.abbreviation,
                    number = brief.localId,
                    setPrintedTotal = set?.printedTotal?.takeUnless { setId in CollectorNumberFormat.PROMO_SETS },
                    rarity = null,
                    imageSmallUrl = brief.image?.let { "$it/low.webp" },
                    imageLargeUrl = brief.image?.let { "$it/high.webp" },
                )
                dao.insertIfAbsent(card)
                CardMatch(card, null, null, emptyList())
            }
        }.also { db.reprintPictureDao().applyToCards() }
    }
}

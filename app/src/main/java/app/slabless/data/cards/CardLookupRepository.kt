package app.slabless.data.cards

import app.slabless.data.db.SlablessDatabase
import app.slabless.data.db.entity.CardEntity
import app.slabless.data.db.entity.CardLanguage
import app.slabless.data.db.entity.CardVariantEntity
import app.slabless.data.db.entity.PriceSource
import app.slabless.data.remote.TcgdexApi
import app.slabless.data.remote.TcgdexCard
import app.slabless.data.remote.TcgdexCardBrief
import app.slabless.data.remote.TcgdexLanguages
import app.slabless.scan.CardNameGuesser
import app.slabless.scan.CollectorNumber
import app.slabless.scan.DebugScanLog
import app.slabless.scan.LanguageDetector
import app.slabless.scan.NameSimilarity
import app.slabless.scan.ScanEvidence
import app.slabless.scan.ScanReading
import app.slabless.scan.TwoHalfCards
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.async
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
    /** With everything else read off the card ([ScanEvidence]) to check the candidates against. */
    suspend fun lookup(reading: ScanReading, evidence: ScanEvidence): LookupResult = lookup(reading)
    suspend fun cachedMatches(ids: List<String>): List<CardMatch>
    /** Fetches a card's details and prices when only its brief is stored (a printing offered by picture). */
    suspend fun completeDetails(cardId: String) {}
}

sealed interface LookupResult {
    /**
     * [closest]: set when every printing of a name is offered (no number read, the text can't tell them apart):
     * the first [closest] of [matches] fit something besides the name, the rest are newest first.
     */
    data class Found(
        val matches: List<CardMatch>,
        val closest: Int? = null,
        /** Anniversary reprints among [matches] (no picture of their own) and the original whose art they share. */
        val reprintOf: Map<String, String> = emptyMap(),
        /** The language the card is printed in, by the text read ([LanguageDetector]). [matches] keep their English names. */
        val language: CardLanguage = CardLanguage.ENGLISH,
    ) : LookupResult
    data object NotFound : LookupResult
    /** No connection: the scan should be saved as pending. */
    data object Offline : LookupResult
    /** TCGdex answered with an error. [retryable] for 5xx/429 (also saved as pending). */
    data class Failed(val code: Int, val retryable: Boolean) : LookupResult
}

/**
 * Turns a scan reading into candidate cards:
 * 1. "125/197": the sets whose printed total is 197, then that number in each set, plus anniversary reprints of
 *    what it found (they print the original's number).
 * 2. Subset/promo numbers ("TG12", "SWSH123"): exact search on the number.
 * 3. Nothing found by number but a name was read: the name with that number, then sets whose printed total is
 *    one digit off (a misread total), then the name alone (newest sets first among equal names).
 * A card printed in another language ([LanguageDetector]) goes through the same steps on TCGdex in that language
 * ([inLanguage]): same ids and numbers, with the names and attacks as printed on it.
 * Candidates are ranked by name similarity and cached locally so they can be shown offline.
 */
@Singleton
class CardLookupRepository @Inject constructor(
    private val api: TcgdexApi,
    private val sets: SetRepository,
    private val db: SlablessDatabase,
    private val cache: CardCache,
    /** Null in tests that don't need it. */
    private val reprints: ClassicReprints? = null,
    /** TCGdex in the other languages, and the names found there; null: English only. */
    private val languages: TcgdexLanguages? = null,
    private val names: CardNames? = null,
) : CardLookup {
    override suspend fun lookup(reading: ScanReading): LookupResult = lookup(reading, ScanEvidence.EMPTY)

    override suspend fun lookup(reading: ScanReading, evidence: ScanEvidence): LookupResult = try {
        val read = if (languages == null) CardLanguage.ENGLISH else reading.language ?: LanguageDetector.detect(evidence.lines)
        when (read) {
            CardLanguage.ENGLISH -> inEnglish(reading, evidence)
            // its own catalogue (other sets and ids): never looked for in English
            CardLanguage.JAPANESE -> inJapanese(reading, evidence)
            null -> inEnglish(reading, evidence).let { if (evidence.isEmpty) it else checkLanguage(it, reading, evidence) }
            // not listed in that language (or nothing fits): the number may still find it in English
            else -> inLanguage(read, reading, evidence) ?: inEnglish(reading, evidence).printedIn(read)
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: IOException) {
        LookupResult.Offline
    } catch (e: HttpException) {
        LookupResult.Failed(e.code(), retryable = e.code() >= 500 || e.code() == 429)
    }

    private val others = java.util.concurrent.ConcurrentHashMap<CardLanguage, CardLookupRepository>()

    private val japanese by lazy { languages?.let { JapaneseLookup(it.of(CardLanguage.JAPANESE)) } }

    /** A Japanese card ([JapaneseLookup]): set code and number, else the name; stored with its "ja@" id. */
    private suspend fun inJapanese(reading: ScanReading, evidence: ScanEvidence): LookupResult {
        val found = japanese?.find(reading, evidence.lines).orEmpty()
        if (found.isEmpty()) return LookupResult.NotFound
        val scores = found.associate { c -> c.id to (reading.name?.let { NameSimilarity.score(it, c.name) } ?: 0.0) }
        return LookupResult.Found(cacheAndRank(found, reading.name, scores), language = CardLanguage.JAPANESE)
    }

    /**
     * The same search on TCGdex in [language], where names, attacks and texts read as printed; null when nothing fits.
     * The cards found are then fetched in English (same ids) for storing, with their printed names kept in [CardNames].
     */
    private suspend fun inLanguage(language: CardLanguage, reading: ScanReading, evidence: ScanEvidence): LookupResult.Found? {
        val there = others.getOrPut(language) { CardLookupRepository(languages!!.of(language), sets, db, cache) }
        val found = there.candidates(reading, evidence).sortedByDescending { it.score }.take(MAX_HP_DETAILS)
        if (found.isEmpty()) return null
        val english = found.mapNotNull { s -> notFoundAsNull { api.card(s.card.id) }?.let { s.copy(card = it) } }
        if (english.isEmpty()) return null
        // anniversary reprints are recognised by their English texts; each scores as its original
        val extra = physical(withReprints(english.map { it.card })).filter { c -> english.none { it.card.id == c.id } }
            .map { c -> CardScorer.Scored(c, english.firstOrNull { isReprintOf(c, it.card) }?.score ?: 0.0, "reprint") }
        val scored = english + extra
        names?.remember(language, found.associate { it.card.id to it.card.name })
        val ranked = cacheAndRank(scored.map { it.card }, null, scored.associate { it.card.id to it.score })
        val offered = if (evidence.isEmpty) null else allPrintings(ranked, scored, reading)
        return withPairs(offered ?: LookupResult.Found(ranked), scored.map { it.card }).copy(language = language)
    }

    /** The cards that fit, checked against the text read when there is any; nothing is stored. */
    private suspend fun candidates(reading: ScanReading, evidence: ScanEvidence): List<CardScorer.Scored> {
        val found = physical(findCandidates(reading))
        if (!evidence.isEmpty) return byEvidence(found, reading, evidence)
        return found.map { c -> CardScorer.Scored(c, reading.name?.let { NameSimilarity.score(it, c.name) } ?: 0.0, "name") }
    }

    /**
     * The text was too short to tell the language. English unless the card found doesn't read like its English self:
     * then it's compared as printed in the other languages (names and attacks), and the clearly better fit wins. With
     * nothing found in English, the language the text hints at is searched. A card already found is never lost to a
     * request failing here.
     */
    private suspend fun checkLanguage(result: LookupResult, reading: ScanReading, evidence: ScanEvidence): LookupResult =
        try {
            compareLanguages(result, reading, evidence)
        } catch (e: IOException) {
            if (result is LookupResult.Found) result else throw e
        } catch (e: HttpException) {
            if (result is LookupResult.Found) result else throw e
        }

    private suspend fun compareLanguages(result: LookupResult, reading: ScanReading, evidence: ScanEvidence): LookupResult {
        val hint = LanguageDetector.hint(evidence.lines)
        if (result is LookupResult.NotFound) return hint?.let { inLanguage(it, reading, evidence) } ?: result
        if (result !is LookupResult.Found || reading.name.isNullOrBlank()) return result
        val best = result.matches.first().card
        if (hint == null && nameFit(best.name, reading, evidence) >= CLOSE_ENOUGH) return result
        fun fit(card: TcgdexCard) = CardScorer.score(card, null, reading, evidence).score
        // all at once: one after the other took 2 s on the phone's hardest cards
        val cards = coroutineScope {
            (listOf(CardLanguage.ENGLISH) + (hint?.let(::listOf) ?: CardLanguage.TRANSLATIONS)).map { l ->
                async { notFoundAsNull { (if (l == CardLanguage.ENGLISH) api else languages!!.of(l)).card(best.id) }?.let { l to it } }
            }.awaitAll().filterNotNull()
        }
        val english = cards.firstOrNull { it.first == CardLanguage.ENGLISH }?.second?.let(::fit) ?: return result
        val tried = cards.filter { it.first != CardLanguage.ENGLISH }
        val (language, card) = tried.maxByOrNull { (_, card) -> fit(card) } ?: return result
        // the number and HP count the same in every language: what's left is the name and the attacks
        if (fit(card) < english + CLEARLY_BETTER) return result
        // with every clue readable now, look again: the English names may have kept the wrong cards
        return inLanguage(language, reading, evidence) ?: result.printedIn(language).also { names?.remember(language, mapOf(card.id to card.name)) }
    }

    private fun nameFit(name: String, reading: ScanReading, evidence: ScanEvidence): Double =
        maxOf(reading.name?.let { NameSimilarity.score(it, name) } ?: 0.0, evidence.mention(name))

    private fun LookupResult.printedIn(language: CardLanguage): LookupResult =
        if (this is LookupResult.Found) copy(language = language) else this

    private suspend fun inEnglish(reading: ScanReading, evidence: ScanEvidence): LookupResult {
        val physical = physical(withReprints(findCandidates(reading)))
        return if (evidence.isEmpty) {
            if (physical.isEmpty()) LookupResult.NotFound else withPairs(LookupResult.Found(cacheAndRank(physical, reading.name)), physical)
        } else {
            val scored = byEvidence(physical, reading, evidence)
            if (scored.isEmpty()) LookupResult.NotFound
            else {
                val ranked = cacheAndRank(scored.map { it.card }, reading.name, scored.associate { it.card.id to it.score })
                withPairs(allPrintings(ranked, scored, reading) ?: LookupResult.Found(ranked), scored.map { it.card })
            }
        }
    }

    override suspend fun completeDetails(cardId: String) {
        if (db.cardDao().getById(cardId)?.priceUpdatedAt != null) return
        try {
            cache.store(listOf(api.card(cardId)))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // offline or TCGdex busy: the card page or the daily refresh fetches it later
        }
    }

    /**
     * No number read and nothing but the name fits well (best below [CONFIDENT]): rather than a guess among the few
     * printings fetched in detail (picture test, Dec 7: ~11 of 37 misses), every printing of the name, to pick by its
     * picture. The ones something besides the name fits (HP, an attack) come first, the rest newest first; one
     * request per name, the rest are stored from the search's briefs ([CardCache.storeBriefs]).
     */
    private suspend fun allPrintings(ranked: List<CardMatch>, scored: List<CardScorer.Scored>, reading: ScanReading): LookupResult.Found? {
        if (reading.collectorNumber != null || scored.maxOf { it.score } >= CONFIDENT) return null
        val known = ranked.map { it.card.id }.toSet()
        val briefs = ranked.map { it.card.name }.distinct().take(MAX_NAMES)
            .flatMap { name -> notFoundAsNull { api.searchByName("eq:$name", perPage = NAME_RESULTS) }.orEmpty() }
            .filterNot { TcgdexFilters.isPocketCard(it.id, it.image) || it.id in known }
            .distinctBy { it.id }
        if (briefs.isEmpty()) return null
        // "name +3.0, hp +1.0": a clue besides the name
        val closer = scored.filter { s -> s.why.split(", ").any { !it.startsWith("name") } }.map { it.card.id }.toSet()
        val closest = ranked.filter { it.card.id in closer }
        val age = sets.listOrder()
        val rest = (ranked.filterNot { it.card.id in closer } + cache.storeBriefs(briefs)).sortedByDescending { age[it.card.setId] ?: -1 }
        return LookupResult.Found(closest + rest, closest = closest.size)
    }

    /**
     * Which candidates are anniversary reprints TCGdex has no picture of, and of which pictured original (same card:
     * [ClassicReprints.sameCard]): the picture check compares the frame with the original's picture for its stamp.
     */
    private suspend fun withPairs(found: LookupResult.Found, cards: List<TcgdexCard>): LookupResult.Found {
        val classic = db.setDao().classicCollections().map { it.id }.toSet()
        if (classic.isEmpty()) return found
        val ids = found.matches.map { it.card.id }.toSet()
        val offered = cards.filter { it.id in ids }
        val pairs = offered.filter { it.set.id in classic && it.image == null }.mapNotNull { reprint ->
            offered.firstOrNull { o -> o.set.id !in classic && o.image != null && isReprintOf(reprint, o) }?.let { reprint.id to it.id }
        }.toMap()
        return if (pairs.isEmpty()) found else found.copy(reprintOf = pairs)
    }

    private suspend fun isReprintOf(reprint: TcgdexCard, original: TcgdexCard): Boolean =
        reprints?.isReprintOf(reprint, original) ?: ClassicReprints.sameCard(reprint, original)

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
        // readings stored before names were tidied may still have the mark glued on
        val name = reading.name?.takeIf { it.isNotBlank() }?.let(CardNameGuesser::tidy)
        if (byNumber.isNotEmpty()) {
            if (name == null) return byNumber
            // other sets' cards with that number and another name are left out (4 sets print a "57/111")
            val agreeing = byNumber.filter { NameSimilarity.score(name, it.name) >= NAME_AGREES }
            if (agreeing.isNotEmpty()) return agreeing
            // The name says it's another card: the total was probably misread ("086" as "088" found a
            // different set's card 100), or a digit was lost to the set code printed before it ("119" read as
            // "19"). A card with the read name and that number wins; otherwise keep what the number found (the
            // name may be what was misread).
            for (spelling in spellingsOf(name)) byNameAndNumber(spelling, number!!, name).ifEmpty { null }?.let { return it }
            return byNumber
        }
        name ?: return emptyList()
        val spellings = spellingsOf(name)
        if (number != null) {
            // The number found nothing (no set with that printed total, or no such card in it): the total was
            // probably misread ("089/084" as "089/080"). A card with the read name and that number is the one.
            for (spelling in spellings) byNameAndNumber(spelling, number, name).ifEmpty { null }?.let { return it }
            nearTotal(number, name).ifEmpty { null }?.let { return it }
        }
        for (spelling in spellings.filterNot { it == stem(name) }) byName(spelling).ifEmpty { null }?.let { return it }
        return emptyList()
    }

    /**
     * Ways to search for a name as read: as is, with stray reads dropped, with the card-type mark joined, and last
     * the start of its longest word ("Velvet"), for a name read with junk glued on ("VelvetailCK", "VelvetaileX");
     * only used together with a number.
     */
    private fun spellingsOf(name: String): List<String> =
        listOfNotNull(name, CardNameGuesser.searchName(name), CardNameGuesser.joined(name), stem(name)).distinct()

    private fun stem(name: String): String? =
        name.split(Regex("[^\\p{L}]+")).maxByOrNull { it.length }?.takeIf { it.length >= STEM_FROM }?.take(STEM_LENGTH)

    private fun physical(cards: List<TcgdexCard>) = cards.filterNot { TcgdexFilters.isPocketCard(it.id, it.image) }.distinctBy { it.id }

    /**
     * Checks the candidates against everything read ([CardScorer]); when none fits well, looks further (by the
     * set code printed before the number), then keeps the cards scoring about as well as the best: one card when
     * the text tells it apart, several (to pick from) when it can't, e.g. a reprint and its original.
     */
    private suspend fun byEvidence(found: List<TcgdexCard>, reading: ScanReading, evidence: ScanEvidence): List<CardScorer.Scored> {
        var pool = found
        var scored = scoreAll(pool, reading, evidence)
        if (!confident(scored, reading)) {
            // the number (or the set code) may have found another card: also look by the set code and the name read
            val more = physical(withReprints(bySetCode(reading, evidence) + nearTotalAnyName(reading) + byNameAndHp(reading, evidence) +
                byNameAndTotal(reading) + byReadName(reading.name, evidence, reading.collectorNumber)))
                .filter { m -> pool.none { it.id == m.id } }
            if (more.isNotEmpty()) {
                pool = pool + more
                scored = scoreAll(pool, reading, evidence)
            }
        }
        val best = scored.maxOfOrNull { it.score } ?: return emptyList()
        DebugScanLog.note(scored.sortedByDescending { it.score }.joinToString("; ") { "%s %.1f (%s)".format(it.card.id, it.score, it.why) })
        // nothing read fits any of them (a stray word taken for the name): not found, rather than a guess
        if (best < MIN_SCORE) return emptyList()
        return scored.filter { it.score >= best - KEEP_MARGIN }
    }

    /**
     * The best card is confident when it scores [CONFIDENT] and, when a printed total was read, is in a set printing
     * that total: a misread number ("5/64" for 51/64) finds another printing of the same name numbered 5, which the name
     * and number alone score as 6 (picture test, Dec 7: 8 of 37 misses).
     */
    private fun confident(scored: List<CardScorer.Scored>, reading: ScanReading): Boolean {
        val best = scored.maxByOrNull { it.score } ?: return false
        if (best.score < CONFIDENT) return false
        val total = reading.collectorNumber?.numericTotal ?: return true
        val printed = best.card.set.cardCount.official ?: return true
        return printed == total
    }

    /**
     * Printings of the name read in the sets printing the total read ("/64"), whatever their number: the card when
     * its number was misread. One request ([TcgdexApi.searchByName] filters by the set's printed total).
     */
    private suspend fun byNameAndTotal(reading: ScanReading): List<TcgdexCard> {
        val number = reading.collectorNumber ?: return emptyList()
        val total = number.numericTotal ?: return emptyList()
        val name = reading.name?.takeIf { it.isNotBlank() }?.let(CardNameGuesser::tidy) ?: return emptyList()
        val spelling = CardNameGuesser.searchName(name) ?: name
        return notFoundAsNull { api.searchByName("like:$spelling", perPage = NAME_RESULTS, setTotal = "eq:$total") }.orEmpty()
            .filterNot { TcgdexFilters.isPocketCard(it.id, it.image) }
            .filter { NameSimilarity.score(name, it.name) >= NAME_AGREES }
            .sortedWith(compareByDescending<TcgdexCardBrief> { NameSimilarity.score(name, it.name) }.thenByDescending { numberFit(it, number) })
            .take(MAX_DETAILS)
            .mapNotNull { notFoundAsNull { api.card(it.id) } }
    }

    private suspend fun scoreAll(cards: List<TcgdexCard>, reading: ScanReading, evidence: ScanEvidence): List<CardScorer.Scored> {
        val codes = cards.map { it.set.id }.distinct().associateWith { id -> runCatching { sets.details(id)?.abbreviation }.getOrNull() }
        val scored = cards.map { CardScorer.score(it, codes[it.set.id], reading, evidence) }
        // an anniversary reprint prints its original's number and total (TCGdex numbers it 001-030), and the
        // text can't tell them apart: it scores as its original does
        val classic = db.setDao().classicCollections().map { it.id }.toSet()
        return scored.map { s ->
            if (s.card.set.id !in classic) return@map s
            val original = scored.filter { o -> o.card.set.id !in classic && isReprintOf(s.card, o.card) }.maxByOrNull { it.score }
            if (original != null && original.score > s.score) s.copy(score = original.score, why = "reprint of ${original.card.id}: ${original.why}") else s
        }
    }

    /**
     * With no number read, a common name has dozens of printings and only the newest few are fetched, so an old
     * one is never among them: the printings with the name and the HP read (one search per HP, at most
     * [MAX_HP_READ]) are fetched too, every one of them, for the text to tell apart.
     */
    private suspend fun byNameAndHp(reading: ScanReading, evidence: ScanEvidence): List<TcgdexCard> {
        if (reading.collectorNumber != null) return emptyList()
        val name = reading.name?.takeIf { it.isNotBlank() }?.let(CardNameGuesser::tidy) ?: return emptyList()
        val spelling = CardNameGuesser.searchName(name) ?: name
        return evidence.hpRead().take(MAX_HP_READ).flatMap { hp ->
            notFoundAsNull { api.searchByName("like:$spelling", perPage = NAME_RESULTS, hp = "eq:$hp") }.orEmpty()
        }.filterNot { TcgdexFilters.isPocketCard(it.id, it.image) }
            .filter { NameSimilarity.score(name, it.name) >= NAME_AGREES }
            .distinctBy { it.id }.take(MAX_HP_DETAILS)
            .mapNotNull { notFoundAsNull { api.card(it.id) } }
    }

    /**
     * Cards found through a set code read before the number ("CRI" in "JCRI19/086") with that number, or one
     * ending in it (a digit lost to the code). Codes are looked up once per run of the app.
     */
    private suspend fun bySetCode(reading: ScanReading, evidence: ScanEvidence): List<TcgdexCard> {
        val digits = reading.collectorNumber?.number?.filter(Char::isDigit)?.trimStart('0')?.takeIf { it.isNotEmpty() } ?: return emptyList()
        val setIds = evidence.codeCandidates().take(MAX_CODES).flatMap { code ->
            setsByCode.getOrPut(code) { notFoundAsNull { api.setsByCode("eq:$code") }.orEmpty().map { it.id } }
        }.distinct().filterNot { TcgdexFilters.isPocketSet(it) }
        return setIds.flatMap { id ->
            notFoundAsNull { api.searchInSet("eq:$id", "like:$digits") }.orEmpty().filter { b ->
                val own = b.localId.filter(Char::isDigit).trimStart('0')
                own == digits || own.endsWith(digits)
            }
        }.take(MAX_DETAILS).mapNotNull { notFoundAsNull { api.card(it.id) } }
    }

    /**
     * Cards with the name read. Names come from the reading and from the names guessed in the frames read before
     * it (most often read first): each tried as read and tidied, then as its longest word alone (a name read with junk
     * before it, "SAce Velvetail", finds nothing as a whole) and that word with a letter or two cut off either end (a
     * short name with its card-type mark misread onto it: "ZapeX", "ZapR" for "Zap ex"), until a name that clearly
     * fits is found. The names found are ranked by how well they fit what was read (the reading, or anywhere in the
     * text); the best few within [CLOSE_NAME] (all of them on a tie, up to [MAX_TIED_NAMES]; "… EX" and "… ex" are
     * one search) are searched on their own, so all their printings are fetched rather than the first few of every
     * card containing the word.
     */
    private suspend fun byReadName(read: String?, evidence: ScanEvidence, number: CollectorNumber? = null): List<TcgdexCard> {
        // the name as this frame read it, then as other frames read it
        val sources = (listOfNotNull(read) + evidence.names).filter { it.isNotBlank() }.map(CardNameGuesser::tidy)
            .distinct().take(MAX_NAME_SOURCES)
        if (sources.isEmpty()) return emptyList()
        val spellings = sources.flatMap { name ->
            val longest = name.split(Regex("[^\\p{L}]+")).maxByOrNull { it.length }?.takeIf { it.length >= LONGEST_WORD_FROM }
            // junk read onto either end of the name: "ZapeX", "IZap", "ATSZap"
            val trimmed = (1..MARK_LETTERS).flatMap { n -> listOfNotNull(longest?.dropLast(n), longest?.drop(n)) } +
                listOfNotNull(longest?.drop(MARK_LETTERS + 1))
            // a label's capitals read glued on ("AEGAMVelvetail"), or a junk word before the name ("BASIG Zap")
            val glued = GLUED_CAPITALS.find(name)?.groupValues?.get(1)
            val afterFirst = name.split(' ').takeIf { it.size >= 2 }?.drop(1)?.joinToString(" ")
                ?.takeIf { rest -> rest.count(Char::isLetter) >= LONGEST_WORD_FROM }
            // a two-half card with its name misread: every card of that type (about 20), the closest name wins
            val halves = "LEGEND".takeIf { TwoHalfCards.isOne(name) }
            spellingsOf(name).filterNot { it == stem(name) } + listOfNotNull(halves, glued, afterFirst, longest) +
                trimmed.filter { it.length >= LONGEST_WORD_FROM }
        }.distinct().take(MAX_SPELLINGS) +
            // last, an "i" read as "l" (the name search wants exact letters): "Velvetall" for "Velvetail"
            // (one "l" at a time, as a name can have a real one too; up to [MAX_L_SWAPS] per name read)
            sources.flatMap { name ->
                val word = name.split(Regex("[^\\p{L}]+")).maxByOrNull { it.length }.orEmpty()
                // also without the last two letters: a card-type mark read glued on ("Velvetallex")
                listOf(word, word.dropLast(MARK_LETTERS)).filter { it.length >= LONGEST_WORD_FROM }.flatMap { w ->
                    w.indices.filter { w[it] == 'l' }.take(MAX_L_SWAPS).map { i -> w.substring(0, i) + 'i' + w.substring(i + 1) }
                }
            }.distinct()
        val rank = { found: String -> maxOf(sources.maxOf { NameSimilarity.score(it, found) }, evidence.mention(found)) }
        val names = LinkedHashSet<String>()
        for (spelling in spellings) {
            notFoundAsNull { api.searchByName("like:$spelling", perPage = NAME_RESULTS) }.orEmpty()
                .filterNot { TcgdexFilters.isPocketCard(it.id, it.image) }.mapTo(names) { it.name }
            // a name that clearly appears in what was read: no need to try more spellings
            if ((names.maxOfOrNull(rank) ?: 0.0) >= CLEARLY_READ) break
        }
        val top = names.maxOfOrNull(rank) ?: return emptyList()
        // the names that appear about as well ("… ex" and "…-EX" read the same; "VelvetailX" fits the plain name as
        // well as "… ex") are all searched, best first: the attacks read tell them apart
        val close = names.filter { rank(it) >= top - CLOSE_NAME }
            // a TCGdex name search ignores case, so "… EX" and "… ex" are one search
            .distinctBy { it.lowercase() }
            // on a tie, a name without letters a reading can't hold ("… ex δ" squashes to "… ex"), then the longer
            .sortedWith(
                compareByDescending<String> { rank(it) }
                    .thenBy { n -> n.count { it.isLetter() && it.code > LATIN_1_END } }
                    .thenByDescending { it.length },
            )
            // names that fit equally well ("… ex", "… EX", "… GX" against "…OX") all go, or the right one may be cut
            .let { sorted -> sorted.filterIndexed { i, it -> i < MAX_NAMES || rank(it) >= rank(sorted[MAX_NAMES - 1]) - TIED } }
            .take(MAX_TIED_NAMES)
        val each = maxOf(MIN_PER_NAME, MAX_DETAILS / close.size)
        return close.flatMap { byName(it, rank, number, if (TwoHalfCards.isOne(it)) maxOf(each, HALVES_AND_REPRINTS) else each) }
    }

    /** Card N of the sets whose printed total is one digit off the one read ("152/129" for a set of 128). */
    private suspend fun nearTotalAnyName(reading: ScanReading): List<TcgdexCard> =
        reading.collectorNumber?.takeIf { it.numericTotal != null }?.let { nearTotal(it, null) }.orEmpty()

    private val setsByCode = java.util.concurrent.ConcurrentHashMap<String, List<String>>()

    /** The cards a number found, plus anniversary reprints that print the same number ([ClassicReprints]). */
    private suspend fun withReprints(cards: List<TcgdexCard>): List<TcgdexCard> = cards + (reprints?.of(cards) ?: emptyList())

    /**
     * The number's card in sets whose printed total is one digit off the one read ("080" for "084"), kept only
     * when its name agrees with what was read (otherwise any set with a similar total would do).
     */
    private suspend fun nearTotal(number: CollectorNumber, name: String?): List<TcgdexCard> {
        val total = number.printedTotal?.takeIf { t -> t.isNotEmpty() && t.all(Char::isDigit) } ?: return emptyList()
        sets.ensureFresh()
        val read = total.toInt()
        val totals = (oneDigitOff(total) - read).sortedBy { kotlin.math.abs(it - read) }
        return totals.flatMap { sets.setsWithPrintedTotal(it) }.take(MAX_NEAR_SETS)
            .mapNotNull { set -> notFoundAsNull { api.cardInSet(set.id, number.normalizedNumber) } }
            // with the text read to score them, any name: a garbled name ("dewar") mustn't hide the card
            .filter { name == null || NameSimilarity.score(name, it.name) >= NAME_AGREES }
    }

    /**
     * Cards named like [spelling] with the number read: that number, or, when the number was read with fewer
     * digits than the total ("19/086"), one ending in it (a leading digit lost to the set code printed just before
     * it). When some are in a set with the printed total read, only those. A stem spelling must still resemble the
     * name read ([read]).
     */
    private suspend fun byNameAndNumber(spelling: String, number: CollectorNumber, read: String = spelling): List<TcgdexCard> {
        val digits = number.number.filter(Char::isDigit).trimStart('0')
        val n = digits.toIntOrNull() ?: return emptyList()
        val total = number.printedTotal?.takeIf { t -> t.isNotEmpty() && t.all(Char::isDigit) }
        val digitLost = total != null && digits.length < total.length
        fun fits(localId: String): Boolean {
            val id = localId.filter(Char::isDigit).trimStart('0')
            return id == digits || (digitLost && id.length > digits.length && id.endsWith(digits))
        }
        val isStem = spelling != read && spelling == stem(read)
        return api.searchByName("like:$spelling", localId = "like:$n")
            .filterNot { TcgdexFilters.isPocketCard(it.id, it.image) }
            .filter { fits(it.localId) }
            .filter { !isStem || NameSimilarity.score(read, it.name) >= NAME_AGREES }
            .sortedByDescending { NameSimilarity.score(read, it.name) }
            .take(MAX_DETAILS)
            .mapNotNull { notFoundAsNull { api.card(it.id) } }
            .let { found -> found.filter { total != null && it.set.cardCount.official == total.toInt() }.ifEmpty { found } }
    }

    private suspend fun bySetTotal(number: CollectorNumber, total: Int): List<TcgdexCard> {
        sets.ensureFresh()
        val digits = number.number.filter(Char::isDigit).trimStart('0')
        // one digit shorter than the total ("50/128"): may be a card above the total ("150", a special illustration
        // rare) whose first digit was lost to the set code before it; the text read then tells them apart
        val lostDigit = number.number.all(Char::isDigit) && digits.isNotEmpty() &&
            digits.length == number.printedTotal.orEmpty().length - 1
        return sets.setsWithPrintedTotal(total).take(MAX_SETS).flatMap { set ->
            val above = if (!lostDigit) emptyList() else (1..9).map { "$it$digits".toInt() }
                .filter { it > total && it <= (set.total ?: total) }.take(MAX_ABOVE)
            (listOf(number.normalizedNumber) + above.map(Int::toString)).mapNotNull { n -> notFoundAsNull { api.cardInSet(set.id, n) } }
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

    /** Cards named like [name]: best name match first, then newest set (a common name has 40+ printings). */
    private suspend fun byName(
        name: String,
        rank: (String) -> Double = { NameSimilarity.score(name, it) },
        number: CollectorNumber? = null,
        limit: Int = MAX_DETAILS,
    ): List<TcgdexCard> {
        val briefs = api.searchByName("like:$name", perPage = NAME_RESULTS)
            .filterNot { TcgdexFilters.isPocketCard(it.id, it.image) }
        if (briefs.isEmpty()) return emptyList()
        val age = sets.listOrder()
        return briefs
            .sortedWith(
                compareByDescending<TcgdexCardBrief> { rank(it.name) }
                    .thenByDescending { numberFit(it, number) }
                    .thenByDescending { age[it.id.substringBeforeLast('-')] ?: -1 },
            )
            .take(limit)
            .mapNotNull { notFoundAsNull { api.card(it.id) } }
    }

    /**
     * How well a card's number fits a partly read one, so a common name's right printing is among the few fetched:
     * "MEP05" (the last digit lost) fits "mep-057" by its start and its set's prefix.
     */
    private fun numberFit(brief: TcgdexCardBrief, number: CollectorNumber?): Int {
        number ?: return 0
        val read = number.number.filter(Char::isDigit)
        val own = brief.localId.filter(Char::isDigit)
        var fit = when {
            read.isEmpty() -> 0
            own.trimStart('0') == read.trimStart('0') -> 2
            own.startsWith(read) || own.endsWith(read.trimStart('0').ifEmpty { read }) -> 1
            else -> 0
        }
        val prefix = number.number.takeWhile(Char::isLetter).lowercase()
        if (prefix.isNotEmpty() && brief.id.lowercase().startsWith(prefix)) fit++
        return fit
    }

    /** Stores candidates, then orders them: best score (when checked against the text read), best name match, newest set. */
    private suspend fun cacheAndRank(cards: List<TcgdexCard>, name: String?, scores: Map<String, Double> = emptyMap()): List<CardMatch> {
        val stored = cache.store(cards)
        // sets whose details couldn't be fetched have no date: their place in the set list says how new they are
        val age = if (stored.any { it.setReleaseDate == null } && stored.size > 1) sets.listOrder() else emptyMap()
        return stored
            .sortedWith(
                compareByDescending<StoredCard> { s -> scores[s.match.card.id] ?: 0.0 }
                    .thenByDescending { s -> name?.let { NameSimilarity.score(it, s.match.card.name) } ?: 0.0 }
                    .thenByDescending { it.setReleaseDate.orEmpty() }
                    .thenByDescending { age[it.match.card.setId] ?: -1 },
            )
            .map { it.match }
    }

    private suspend fun <T> notFoundAsNull(block: suspend () -> T): T? = try {
        block()
    } catch (e: HttpException) {
        if (e.code() == 404) null else throw e
    }

    companion object {
        /** Totals that differ from [total] (digits as printed, e.g. "080") in exactly one digit. */
        fun oneDigitOff(total: String): Set<Int> = total.indices.flatMap { i ->
            ('0'..'9').filter { it != total[i] }.map { d -> total.substring(0, i) + d + total.substring(i + 1) }
        }.mapNotNull { it.toIntOrNull() }.filter { it > 0 }.toSet()

        const val MAX_SETS = 6
        /** A name read this close to the card's English one: an English card, even with no other text read. */
        private const val CLOSE_ENOUGH = 0.7
        /** How many points ([CardScorer]) a card must fit better in another language than in English. */
        private const val CLEARLY_BETTER = 1.0
        /** Below this score no candidate clearly fits the text read: look further ([CardScorer]). */
        const val CONFIDENT = 6.0
        /** Cards above a set's printed total tried for a number that may have lost its first digit. */
        private const val MAX_ABOVE = 2
        /** Below this nothing read fits: a whole name read scores 3, a number and total 4. */
        const val MIN_SCORE = 2.75
        /** Names within this of the best fit are all searched. */
        private const val CLOSE_NAME = 0.15
        private const val MIN_PER_NAME = 3
        /** A two-half card's printings: both halves and both reprints. */
        private const val HALVES_AND_REPRINTS = 4
        private const val MAX_NAME_SOURCES = 3
        private const val MAX_SPELLINGS = 8
        private const val CLEARLY_READ = 0.95
        private const val MAX_NAMES = 3
        private const val MAX_TIED_NAMES = 5
        private const val MAX_HP_READ = 2
        private const val MAX_HP_DETAILS = 16
        private const val TIED = 0.01
        private const val LATIN_1_END = 0xFF
        /** A name's longest word is searched alone from this many letters. */
        const val LONGEST_WORD_FROM = 3
        /** A card-type mark misread onto a name ("eX", "ER", "@R") is up to this many letters. */
        const val MARK_LETTERS = 2
        /** Cards scoring within this of the best are kept (they can't be told apart by the text). */
        const val KEEP_MARGIN = 1.0

        /** Spellings tried with one "l" read for an "i", per name read. */
        private const val MAX_L_SWAPS = 3

        /** Capitals read glued before a capitalised name: "AEGAMVelvetail" → "Velvetail". */
        private val GLUED_CAPITALS = Regex("^\\p{Lu}{2,}(\\p{Lu}\\p{Ll}{2,}.*)$")
        const val MAX_CODES = 6
        const val MAX_DETAILS = 8
        const val MAX_NEAR_SETS = 12
        /** Name-only results to rank: enough for the commonest names, so the newest sets aren't cut off. */
        const val NAME_RESULTS = 100
        /** A name's longest word this long or longer is also searched by its first [STEM_LENGTH] letters. */
        const val STEM_FROM = 7
        const val STEM_LENGTH = 6
        /** A number match whose name scores below this disagrees with what was read (a clean "Sparkmouse" read
         *  scores ~0.6 against "Mega Sparkmouse ex"; a different card's name ~0.3). */
        const val NAME_AGREES = 0.5
        val DIGIT_ONLY_PROMO_SETS = mapOf("SVP" to "svp", "MEP" to "mep")
    }
}

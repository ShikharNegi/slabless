package app.slabless.data.remote

import app.slabless.data.db.entity.CardLanguage

/**
 * Japanese cards are a catalogue of their own on TCGdex (`/v2/ja/`): other sets, numbers and prices, and no English
 * card they're a translation of (unlike German or French, which share the English ids). They're kept apart by
 * storing their ids with [JAPANESE_PREFIX] ("ja@M1L-046" for TCGdex's "M1L-046", set "ja@M1L"): an id can't collide
 * with an English one, and anything that fetches by id goes to the right catalogue ([RoutingTcgdexApi]). "@" because
 * ids also end up in file names, backups and navigation routes, and TCGdex ids never contain it.
 */
object TcgdexCatalog {
    const val JAPANESE_PREFIX = "ja@"

    fun isJapanese(id: String): Boolean = id.startsWith(JAPANESE_PREFIX)

    /** The catalogue a stored card or set id comes from. */
    fun languageOf(id: String): CardLanguage = if (isJapanese(id)) CardLanguage.JAPANESE else CardLanguage.ENGLISH
}

/**
 * TCGdex in one catalogue whose ids are stored with [prefix]: requests get the prefix taken off, and every id in an
 * answer (cards, sets, the cards listed in a set) gets it put on, so stored rows, prices and pictures all use it.
 */
class PrefixedTcgdexApi(private val inner: TcgdexApi, private val prefix: String) : TcgdexApi {
    private fun bare(id: String) = id.removePrefix(prefix)
    private fun tagged(id: String) = if (id.startsWith(prefix)) id else prefix + id

    /** A TCGdex filter on an id ("eq:ja@M1L") without the prefix. */
    private fun bareFilter(filter: String): String {
        val op = filter.substringBefore(':', "")
        return if (op.isEmpty()) bare(filter) else "$op:${bare(filter.substringAfter(':'))}"
    }

    private fun TcgdexCardBrief.tag() = copy(id = tagged(id))
    private fun TcgdexSetBrief.tag() = copy(id = tagged(id))
    private fun TcgdexCard.tag() = copy(id = tagged(id), set = set.copy(id = tagged(set.id)))
    private fun TcgdexSet.tag() = copy(id = tagged(id), cards = cards.map { it.tag() })

    override suspend fun sets() = inner.sets().map { it.tag() }
    override suspend fun set(id: String) = inner.set(bare(id)).tag()
    override suspend fun cardInSet(setId: String, localId: String) = inner.cardInSet(bare(setId), localId).tag()
    override suspend fun card(id: String) = inner.card(bare(id)).tag()
    override suspend fun searchByLocalId(filter: String, perPage: Int) = inner.searchByLocalId(filter, perPage).map { it.tag() }
    override suspend fun searchByName(filter: String, perPage: Int, localId: String?, hp: String?, setTotal: String?, illustrator: String?) =
        inner.searchByName(filter, perPage, localId, hp, setTotal, illustrator).map { it.tag() }
    override suspend fun setsByCode(filter: String) = inner.setsByCode(filter).map { it.tag() }
    override suspend fun searchByArt(dexId: String, illustrator: String, hp: String?, perPage: Int) =
        inner.searchByArt(dexId, illustrator, hp, perPage).map { it.tag() }
    override suspend fun searchInSet(setFilter: String, localId: String, perPage: Int) =
        inner.searchInSet(bareFilter(setFilter), localId, perPage).map { it.tag() }
}

/**
 * The API the app injects: English, except that a card or set fetched by a Japanese id ([TcgdexCatalog]) is asked of
 * the Japanese catalogue. So price refreshes, card pages and set pages work for Japanese cards unchanged; searches
 * (by name, number or set code) stay English, and the Japanese scan path asks [japanese] itself.
 */
class RoutingTcgdexApi(private val english: TcgdexApi, private val japanese: TcgdexApi) : TcgdexApi {
    private fun forId(id: String) = if (TcgdexCatalog.isJapanese(id)) japanese else english
    private fun forFilter(filter: String) = forId(filter.substringAfter(':'))

    override suspend fun sets() = english.sets()
    override suspend fun set(id: String) = forId(id).set(id)
    override suspend fun cardInSet(setId: String, localId: String) = forId(setId).cardInSet(setId, localId)
    override suspend fun card(id: String) = forId(id).card(id)
    override suspend fun searchByLocalId(filter: String, perPage: Int) = english.searchByLocalId(filter, perPage)
    override suspend fun searchByName(filter: String, perPage: Int, localId: String?, hp: String?, setTotal: String?, illustrator: String?) =
        english.searchByName(filter, perPage, localId, hp, setTotal, illustrator)
    override suspend fun setsByCode(filter: String) = english.setsByCode(filter)
    override suspend fun searchByArt(dexId: String, illustrator: String, hp: String?, perPage: Int) =
        english.searchByArt(dexId, illustrator, hp, perPage)
    override suspend fun searchInSet(setFilter: String, localId: String, perPage: Int) =
        forFilter(setFilter).searchInSet(setFilter, localId, perPage)
}

package app.slabless.data.sets

import app.slabless.data.collection.OwnedCard
import app.slabless.data.db.entity.SetCardEntity
import app.slabless.data.db.entity.SetEntity
import app.slabless.data.db.entity.reprintName

/**
 * One set on Collection's "By set" view (approved mockup, Dec 2026). Progress counts different numbers owned, any
 * version: a holo and a reverse holo of 125 count once. Numbers outside 1..[printedTotal] (secret rares, subsets)
 * are counted apart ([extra]), so a set is complete without them. Promo sets have no printed total: a count only.
 */
data class SetProgressRow(
    val setId: String,
    val name: String,
    val code: String?,
    /** The "197" in "125/197"; null for promos. */
    val printedTotal: Int?,
    /** Different numbers owned within 1..[printedTotal] (all of them when there is no total). */
    val owned: Int,
    /** Different numbers owned outside it. */
    val extra: Int,
    val valueEurCents: Long,
    /** "yyyy-mm-dd" from TCGdex, once the set's details have been fetched. */
    val releaseDate: String?,
) {
    val hasTotal: Boolean get() = (printedTotal ?: 0) > 0
    /** 0..1, how far the bar is filled. */
    val share: Float get() = if (hasTotal) (owned.toFloat() / printedTotal!!).coerceAtMost(1f) else 0f
    val complete: Boolean get() = hasTotal && owned >= printedTotal!!
    /** Whole percent, rounded down so 196 of 197 never shows 100%. */
    val percent: Int get() = if (hasTotal) (owned * 100 / printedTotal!!).coerceAtMost(100) else 0
}

enum class SetSort(val label: String) { COMPLETE("Most complete"), NAME("Name"), NEWEST("Newest set") }

/** A slot on a set's page: a card of its list (owned or missing), or a bare number while the list isn't loaded. */
data class SetTile(
    /** null = a numbered slot with no card known yet (offline before the list was loaded): not tappable. */
    val cardId: String?,
    /** As shown: "001", "TG12", with "*" when outside the printed total. */
    val label: String,
    val name: String?,
    val picture: String?,
    /** Copies owned (any version); 0 = missing. */
    val owned: Int,
    /** Within 1..printed total. */
    val inSet: Boolean,
)

/** A set's page: header, progress and every slot. */
data class SetPageModel(
    val setId: String,
    val name: String,
    val code: String?,
    val serieName: String?,
    val releaseDate: String?,
    val printedTotal: Int?,
    val owned: Int,
    val extraOwned: Int,
    /** Cards in TCGdex's list outside the printed total; null while the list isn't loaded. */
    val extraInList: Int?,
    val valueEurCents: Long,
    val tiles: List<SetTile>,
    /** The card list has been loaded at least once. */
    val listKnown: Boolean,
    /**
     * The set's own Classic Collection (30th Celebration → 30th Classic Collection), shown at the end of its page:
     * sold in the same packs, but TCGdex files it as a set of its own. Null when the set has none.
     */
    val classic: SetPageModel? = null,
) {
    val hasTotal: Boolean get() = (printedTotal ?: 0) > 0
    val complete: Boolean get() = hasTotal && owned >= printedTotal!!
    val percent: Int get() = if (hasTotal) (owned * 100 / printedTotal!!).coerceAtMost(100) else 0
    val haveCount: Int get() = tiles.count { it.owned > 0 }
    val missingCount: Int get() = tiles.count { it.owned == 0 }
}

/** Pure set-progress maths, so it's tested without a database. */
object SetProgress {

    /**
     * A set's Classic Collection: one named "… Classic Collection" whose TCGdex id starts with the set's own
     * ("30th" → "30th-c", "cel25" → "cel25cc").
     */
    fun classicOf(setId: String, sets: Collection<SetEntity>): SetEntity? =
        sets.firstOrNull { it.id != setId && it.id.startsWith(setId) && it.name.endsWith("Classic Collection") }

    /** The number within the set, or null when outside 1..[printedTotal] (or not a plain number). */
    fun numberInSet(number: String, printedTotal: Int?): Int? {
        val n = number.toIntOrNull() ?: return null
        return n.takeIf { printedTotal != null && printedTotal > 0 && n in 1..printedTotal }
    }

    /** "25" and "025" are the same number; "TG12" stays as it is. */
    private fun key(number: String): String = number.toIntOrNull()?.toString() ?: number.uppercase()

    fun rows(cards: List<OwnedCard>, sets: Map<String, SetEntity>): List<SetProgressRow> =
        cards.groupBy { it.setId }.map { (setId, copies) ->
            val first = copies.first()
            val set = sets[setId]
            val total = first.setPrintedTotal?.takeIf { it > 0 }
            val numbers = copies.map { key(it.number) }.toSet()
            val inSet = if (total != null) numbers.count { numberInSet(it, total) != null } else numbers.size
            SetProgressRow(
                setId = setId,
                name = first.setName,
                code = first.setCode ?: set?.abbreviation,
                printedTotal = total,
                owned = inSet,
                extra = numbers.size - inSet,
                valueEurCents = copies.filter { it.latestPriceCurrency == "EUR" }.sumOf { (it.latestPriceCents ?: 0) * it.quantity },
                releaseDate = set?.releaseDate,
            )
        }

    fun sort(rows: List<SetProgressRow>, sort: SetSort): List<SetProgressRow> = when (sort) {
        // by share (complete sets first); promos (no total) after, by count
        SetSort.COMPLETE -> rows.sortedWith(
            compareByDescending<SetProgressRow> { it.hasTotal }.thenByDescending { it.share }.thenByDescending { it.owned }
                .thenBy { it.name.lowercase() },
        )
        SetSort.NAME -> rows.sortedBy { it.name.lowercase() }
        // a set whose release date isn't known yet goes last
        SetSort.NEWEST -> rows.sortedWith(compareByDescending<SetProgressRow> { it.releaseDate ?: "" }.thenBy { it.name.lowercase() })
    }

    /** Pads a number to the printed total's width ("1" of 197 → "001"), as cards print it; "*" outside the total. */
    fun label(number: String, printedTotal: Int?): String {
        val total = printedTotal?.takeIf { it > 0 } ?: return number
        val n = number.toIntOrNull()
        val shown = n?.toString()?.padStart(maxOf(3, total.toString().length), '0') ?: number
        return if (numberInSet(number, total) == null) "$shown*" else shown
    }

    /**
     * The set page from the set's row, its saved card list (may be empty: not loaded yet) and the copies owned of it.
     * Without a list, the page shows numbered slots 1..printed total with the owned ones filled in.
     */
    fun page(setId: String, set: SetEntity?, list: List<SetCardEntity>, owned: List<OwnedCard>): SetPageModel {
        val first = owned.firstOrNull()
        val total = (first?.setPrintedTotal ?: set?.printedTotal)?.takeIf { it > 0 }
        val byCard = owned.groupBy { it.cardId }
        val tiles = mutableListOf<SetTile>()
        if (list.isNotEmpty()) {
            list.forEach { c ->
                val mine = byCard[c.cardId].orEmpty()
                tiles += SetTile(
                    c.cardId, label(c.localId, total), if (c.showsStandIn && !c.cardId.startsWith("ja@")) reprintName(c.name) else c.name,
                    mine.firstOrNull()?.imageUrl ?: c.picture,
                    mine.sumOf { it.quantity }, total == null || numberInSet(c.localId, total) != null,
                )
            }
            // owned cards TCGdex's list doesn't have (rare: added to the set since it was loaded)
            val listed = list.map { it.cardId }.toSet()
            byCard.filterKeys { it !in listed }.values.forEach { tiles += ownedTile(it, total) }
        } else {
            if (total != null) {
                val byNumber = owned.filter { numberInSet(it.number, total) != null }.groupBy { it.number.toInt() }
                (1..total).forEach { n ->
                    val mine = byNumber[n].orEmpty()
                    tiles += if (mine.isEmpty()) SetTile(null, label(n.toString(), total), null, null, 0, true) else ownedTile(mine, total)
                }
            }
            owned.filter { total == null || numberInSet(it.number, total) == null }.groupBy { it.cardId }.values
                .sortedBy { it.first().number.toIntOrNull() ?: Int.MAX_VALUE }
                .forEach { tiles += ownedTile(it, total) }
        }
        val ownedNumbers = owned.map { key(it.number) }.toSet()
        val inSet = if (total != null) ownedNumbers.count { numberInSet(it, total) != null } else ownedNumbers.size
        return SetPageModel(
            setId = setId,
            name = first?.setName ?: set?.name ?: setId,
            code = first?.setCode ?: set?.abbreviation,
            serieName = set?.serieName,
            releaseDate = set?.releaseDate,
            printedTotal = total,
            owned = inSet,
            extraOwned = ownedNumbers.size - inSet,
            extraInList = if (list.isEmpty() || total == null) null else list.count { numberInSet(it.localId, total) == null },
            valueEurCents = owned.filter { it.latestPriceCurrency == "EUR" }.sumOf { (it.latestPriceCents ?: 0) * it.quantity },
            tiles = tiles,
            listKnown = list.isNotEmpty(),
        )
    }

    private fun ownedTile(copies: List<OwnedCard>, total: Int?): SetTile {
        val c = copies.first()
        return SetTile(
            c.cardId, label(c.number, total), c.name, c.imageUrl, copies.sumOf { it.quantity },
            total == null || numberInSet(c.number, total) != null,
        )
    }
}

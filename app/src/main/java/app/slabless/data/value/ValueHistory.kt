package app.slabless.data.value

import app.slabless.data.collection.OwnedCard
import app.slabless.data.db.dao.DayPrice

/** A printing that moved in price over the period (per copy), for "Biggest moves". */
data class ValueMove(
    val cardId: String,
    val name: String,
    val setCode: String?,
    val displayNumber: String,
    val variantLabel: String?,
    val picture: String?,
    /** Copies you own of this printing. */
    val copies: Int,
    val deltaPerCopyCents: Long,
    val nowPerCopyCents: Long,
)

/**
 * The collection value line (approved mockup, Dec 2026): the cards you own today at each day's Cardmarket price, each
 * printing at its own price. Adding or removing cards doesn't make it jump; it shows how the market moved for what you
 * have. Before a printing's first recorded price it's held at that first price.
 */
data class ValueSeries(
    val fromDay: Long,
    val toDay: Long,
    /** One value per day, [fromDay]..[toDay]. */
    val values: List<Long>,
    /** The first day any owned printing had a price; null = none yet. */
    val trackedSince: Long?,
    val moves: List<ValueMove>,
) {
    val start: Long get() = values.firstOrNull() ?: 0
    val end: Long get() = values.lastOrNull() ?: 0
    val change: Long get() = end - start
    val high: Long get() = values.maxOrNull() ?: 0
    val low: Long get() = values.minOrNull() ?: 0
    /** Tracking started inside the period: the line is level before [trackedSince]. */
    val partial: Boolean get() = trackedSince != null && trackedSince > fromDay
    /** Enough to draw: prices on at least two different days. */
    val hasLine: Boolean get() = trackedSince != null && trackedSince < toDay
}

/** Pure maths for the value line, so it's tested without a database. */
object ValueHistory {

    private class Position(val copies: List<OwnedCard>, val points: List<DayPrice>) {
        val quantity = copies.sumOf { it.quantity }

        /** The last price on or before [day]; before the first one, the first one (held level); null = never priced. */
        fun priceAt(day: Long): Long? = points.lastOrNull { it.day <= day }?.cents ?: points.firstOrNull()?.cents
    }

    fun build(owned: List<OwnedCard>, prices: List<DayPrice>, fromDay: Long, toDay: Long, trackedSince: Long?): ValueSeries {
        val byPrinting = prices.groupBy { it.cardId to it.variantId }.mapValues { (_, p) -> p.sortedBy { it.day } }
        val positions = owned.groupBy { it.cardId to it.variantId }.map { (key, copies) -> Position(copies, byPrinting[key].orEmpty()) }
        val values = (fromDay..toDay).map { day -> positions.sumOf { p -> (p.priceAt(day) ?: 0) * p.quantity } }
        val startDay = maxOf(fromDay, trackedSince ?: fromDay)
        val moves = positions.mapNotNull { p ->
            val now = p.priceAt(toDay) ?: return@mapNotNull null
            val then = p.priceAt(startDay) ?: return@mapNotNull null
            if (now == then) return@mapNotNull null
            val c = p.copies.first()
            ValueMove(c.cardId, c.name, c.setCode, c.displayNumber, c.variantLabel, c.imageUrl, p.quantity, now - then, now)
        }
        // the five largest moves, rises first (largest first), then falls (largest first)
        val top = moves.sortedByDescending { kotlin.math.abs(it.deltaPerCopyCents) }.take(MAX_MOVES)
        return ValueSeries(
            fromDay, toDay, values, trackedSince,
            top.filter { it.deltaPerCopyCents > 0 }.sortedByDescending { it.deltaPerCopyCents } +
                top.filter { it.deltaPerCopyCents < 0 }.sortedBy { it.deltaPerCopyCents },
        )
    }

    const val MAX_MOVES = 5
}

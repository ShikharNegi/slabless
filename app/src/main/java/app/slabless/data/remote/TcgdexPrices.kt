package app.slabless.data.remote

import java.math.BigDecimal
import java.math.RoundingMode
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** Extracts prices from a TCGdex `pricing` block as whole cents. */
object TcgdexPrices {

    /** Cardmarket trend price (EUR), falling back to the average, then the holo prices. */
    fun cardmarketEurCents(pricing: JsonObject?): Long? {
        val cm = pricing?.get("cardmarket") as? JsonObject ?: return null
        if ((cm["unit"] as? JsonPrimitive)?.content?.equals("EUR", ignoreCase = true) == false) return null
        return listOf("trend", "avg", "trend-holo", "avg-holo").firstNotNullOfOrNull { cents(cm[it]) }
    }

    /** TCGplayer market price (USD) of the first variant that has one. */
    fun tcgplayerUsdCents(pricing: JsonObject?): Long? {
        val tp = pricing?.get("tcgplayer") as? JsonObject ?: return null
        val preferred = listOf("normal", "holofoil", "reverse-holofoil", "1st-edition", "1st-edition-holofoil", "unlimited")
        val variants = preferred.mapNotNull { tp[it] as? JsonObject } +
            tp.filterKeys { it !in preferred }.values.filterIsInstance<JsonObject>()
        return variants.firstNotNullOfOrNull { cents(it["marketPrice"]) ?: cents(it["midPrice"]) }
    }

    /** Reads the number's literal text (e.g. "0.17") into BigDecimal, so no float rounding. */
    internal fun cents(element: JsonElement?): Long? {
        val primitive = element as? JsonPrimitive ?: return null
        if (primitive.isString) return null
        val value = primitive.content.toBigDecimalOrNull() ?: return null
        if (value.signum() <= 0) return null
        return value.setScale(2, RoundingMode.HALF_UP).movePointRight(2).longValueExact()
    }

    private fun String.toBigDecimalOrNull(): BigDecimal? = runCatching { BigDecimal(this) }.getOrNull()
}

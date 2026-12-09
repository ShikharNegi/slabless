package app.slabless.data.remote

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.longOrNull

/** A variant as the app uses it: a readable label and its own prices (cents). */
data class VariantInfo(
    /** TCGdex variantId; with the card id it identifies this variant. */
    val key: String,
    val type: String,
    val label: String,
    val cardmarketEurCents: Long?,
    val tcgplayerUsdCents: Long?,
    val sortOrder: Int,
    /** Cardmarket 7- and 30-day average sale prices (EUR cents), when known. */
    val cardmarketAvg7Cents: Long? = null,
    val cardmarketAvg30Cents: Long? = null,
    /** The marketplaces' product numbers, for links to the listing ([PriceLinks]). */
    val cardmarketProductId: Long? = null,
    val tcgplayerProductId: Long? = null,
)

/**
 * Reads TCGdex's per-variant data.
 *
 * Price rules, based on how TCGdex maps marketplace products:
 * - Cardmarket lists a normal card and its plain reverse holo as one product: `trend` is the
 *   normal price and `trend-holo` the reverse price. Patterned reverses are separate products
 *   whose price may sit in either field. A holo-only card's `trend` is the holo price.
 * - TCGplayer has one entry per finish: "normal", "reverse-holofoil", "holofoil",
 *   "1st-edition-holofoil" and so on.
 *
 * Labels are built from the API's identifiers, never from a hard-coded list of names.
 */
object TcgdexVariants {

    /**
     * TCGdex's stand-in while a new set's printings aren't worked out yet (Delta Reign, Dec 2026): one entry with
     * this id and no prices, while the card itself has prices. It's left out, so such a card works like one without
     * printing details (the card's own price, copies with no printing chosen) and nothing is tied to an id that
     * disappears once the real printings arrive.
     */
    const val PLACEHOLDER_ID = "generated"

    fun parse(variants: List<TcgdexVariant>): List<VariantInfo> =
        variants
            .filter { it.variantId != PLACEHOLDER_ID }
            .distinctBy { it.variantId }
            .map { v ->
                VariantInfo(
                    key = v.variantId,
                    type = v.type,
                    label = label(v),
                    cardmarketEurCents = cardmarketEurCents(v),
                    tcgplayerUsdCents = tcgplayerUsdCents(v),
                    sortOrder = sortOrder(v),
                    cardmarketAvg7Cents = cardmarketAverage(v, "avg7"),
                    cardmarketAvg30Cents = cardmarketAverage(v, "avg30"),
                    cardmarketProductId = cardmarketProductId(v),
                    tcgplayerProductId = tcgplayerProductId(v),
                )
            }
            .sortedBy { it.sortOrder }

    /** The variant most people own: plain normal, else plain holo, else the first standard-size one. */
    fun default(variants: List<VariantInfo>): VariantInfo? = variants.minByOrNull { it.sortOrder }

    fun label(v: TcgdexVariant): String = buildList {
        add(
            when (v.type) {
                "normal" -> "Normal"
                "reverse" -> "Reverse holo"
                "holo" -> "Holo"
                else -> humanize(v.type)
            },
        )
        v.subtype?.takeIf { it.isNotBlank() }?.let { add(humanize(it)) }
        v.foil?.takeIf { it.isNotBlank() }?.let { add("${humanize(it)} pattern") }
        v.stamp.filter { it.isNotBlank() }.forEach { add(if (it == "1st-edition") "1st edition" else "${humanize(it)} stamp") }
        v.size?.takeIf { it.isNotBlank() && it != "standard" }?.let { add(humanize(it)) }
    }.joinToString(" · ")

    fun cardmarketEurCents(v: TcgdexVariant): Long? {
        val cm = v.pricing?.get("cardmarket") as? JsonObject ?: return null
        val keys = when {
            // Patterned reverse: its own product, price may be in either field.
            v.type == "reverse" && v.foil != null -> listOf("trend-holo", "avg-holo", "trend", "avg")
            // Plain reverse shares the product with the normal card: only the holo fields apply.
            v.type == "reverse" -> listOf("trend-holo", "avg-holo")
            else -> listOf("trend", "avg")
        }
        return keys.firstNotNullOfOrNull { TcgdexPrices.cents(cm[it]) }
    }

    /** `thirdParty.cardmarket`, else the pricing block's `idProduct`. */
    fun cardmarketProductId(v: TcgdexVariant): Long? =
        v.thirdParty?.cardmarket ?: ((v.pricing?.get("cardmarket") as? JsonObject)?.get("idProduct") as? JsonPrimitive)?.longOrNull

    /** `thirdParty.tcgplayer`, else the `productId` of the TCGplayer entry its price comes from. */
    fun tcgplayerProductId(v: TcgdexVariant): Long? {
        v.thirdParty?.tcgplayer?.let { return it }
        val tp = v.pricing?.get("tcgplayer") as? JsonObject ?: return null
        return tcgplayerKeys(v).firstNotNullOfOrNull { ((tp[it] as? JsonObject)?.get("productId") as? JsonPrimitive)?.longOrNull }
    }

    /** Same product/field logic as [cardmarketEurCents], for the "avg7"/"avg30" fields. */
    fun cardmarketAverage(v: TcgdexVariant, field: String): Long? {
        val cm = v.pricing?.get("cardmarket") as? JsonObject ?: return null
        val keys = when {
            v.type == "reverse" && v.foil != null -> listOf("$field-holo", field)
            v.type == "reverse" -> listOf("$field-holo")
            else -> listOf(field)
        }
        return keys.firstNotNullOfOrNull { TcgdexPrices.cents(cm[it]) }
    }

    fun tcgplayerUsdCents(v: TcgdexVariant): Long? {
        val tp = v.pricing?.get("tcgplayer") as? JsonObject ?: return null
        return tcgplayerKeys(v).firstNotNullOfOrNull { key ->
            (tp[key] as? JsonObject)?.let { TcgdexPrices.cents(it["marketPrice"]) ?: TcgdexPrices.cents(it["midPrice"]) }
        }
    }

    private fun tcgplayerKeys(v: TcgdexVariant): List<String> {
        val firstEdition = "1st-edition" in v.stamp
        return when (v.type) {
            "normal" -> if (firstEdition) listOf("1st-edition", "1st-edition-normal") else listOf("normal", "unlimited")
            "reverse" -> if (v.foil != null) listOf("reverse-holofoil", "holofoil") else listOf("reverse-holofoil")
            "holo" -> if (firstEdition) listOf("1st-edition-holofoil") else listOf("holofoil", "unlimited-holofoil")
            else -> emptyList()
        }
    }

    /** Plain normal → plain holo → plain reverse → special variants → jumbo. */
    private fun sortOrder(v: TcgdexVariant): Int {
        val typeRank = when (v.type) { "normal" -> 0; "holo" -> 1; "reverse" -> 2; else -> 3 }
        val special = (if (v.foil != null) 10 else 0) + (if (v.stamp.isNotEmpty()) 20 else 0) +
            (if (v.subtype != null && v.subtype != "unlimited") 5 else 0)
        val jumbo = if (v.size != null && v.size != "standard") 100 else 0
        return jumbo + special + typeRank
    }

    /** "1999-2000-copyright" → "1999-2000 copyright", "cosmos" → "Cosmos". */
    internal fun humanize(id: String): String =
        id.split('-', '_')
            .filter { it.isNotBlank() }
            .joinToString(" ")
            .replace(Regex("(\\d) (\\d)"), "$1-$2")
            .replaceFirstChar { it.uppercase() }
}

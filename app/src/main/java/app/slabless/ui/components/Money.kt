package app.slabless.ui.components

import java.text.NumberFormat
import java.util.Currency
import java.util.Locale

/** Formats minor units (cents) for display in the user's locale, e.g. 123456 EUR → "€1,234.56". */
fun formatMoney(cents: Long, currencyCode: String, locale: Locale = Locale.getDefault()): String {
    val format = NumberFormat.getCurrencyInstance(locale)
    val currency = Currency.getInstance(currencyCode)
    format.currency = currency
    format.minimumFractionDigits = currency.defaultFractionDigits
    format.maximumFractionDigits = currency.defaultFractionDigits
    val divisor = Math.pow(10.0, currency.defaultFractionDigits.toDouble())
    return format.format(cents / divisor)
}

/** Signed variant for changes: "+€12.40" / "−€3.10". */
fun formatMoneyChange(cents: Long, currencyCode: String, locale: Locale = Locale.getDefault()): String {
    val sign = if (cents >= 0) "+" else "−"
    return sign + formatMoney(kotlin.math.abs(cents), currencyCode, locale)
}

/**
 * Parses what a user typed as a price ("4.50", "4,50", "€ 12") into cents.
 * Returns null for blank input, and throws [IllegalArgumentException] for anything invalid.
 */
fun parseMoneyInput(text: String): Long? {
    val cleaned = text.trim().removePrefix("€").removeSuffix("€").trim().replace(',', '.')
    if (cleaned.isEmpty()) return null
    val value = cleaned.toBigDecimalOrNull() ?: throw IllegalArgumentException("Not a price: $text")
    require(value.signum() >= 0 && value.scale() <= 2) { "Not a price: $text" }
    return value.movePointRight(2).longValueExact()
}

package app.slabless.scan

import app.slabless.data.db.entity.CardLanguage

/**
 * One line of recognised text with its vertical position in the image (pixels).
 * Decoupled from ML Kit's classes so all parsing is plain, unit-testable Kotlin.
 */
data class TextLine(val text: String, val top: Int, val height: Int)

/**
 * A collector number as printed on the card, e.g. "125/197" → number "125", total "197";
 * "TG12/TG30" → "TG12", "TG30"; promo "SWSH123" → "SWSH123", no total.
 */
data class CollectorNumber(val number: String, val printedTotal: String?) {
    /** Numeric set total (e.g. 197), or null for subsets like "TG30" and for promos. */
    val numericTotal: Int? get() = printedTotal?.toIntOrNull()

    /** Number without leading zeros when purely numeric ("025" → "25"), for comparing ids. */
    val normalizedNumber: String get() = number.toIntOrNull()?.toString() ?: number

    override fun toString(): String = if (printedTotal != null) "$number/$printedTotal" else number
}

/** What a frame (or a typed-in entry) yielded. Either part may be missing. */
data class ScanReading(
    val collectorNumber: CollectorNumber?,
    val name: String?,
    /** The language the card is printed in, when worked out already (a stored scan looked up later). */
    val language: CardLanguage? = null,
) {
    val isEmpty: Boolean get() = collectorNumber == null && name.isNullOrBlank()
}

package app.slabless.data.db.entity

/**
 * The language a copy is printed in. For the European languages the card itself is the same in every language (TCGdex
 * uses one id, number and price for all of them), so it's a detail of the copy, like its condition. Japanese cards are
 * a catalogue of their own ([ownCatalog]: other sets, ids and prices; see `TcgdexCatalog`): a Japanese card is only
 * ever Japanese. [code] is TCGdex's, e.g. ".../v2/de/cards". Room stores the name (TEXT).
 */
enum class CardLanguage(val code: String, val label: String, val ownCatalog: Boolean = false) {
    ENGLISH("en", "English"),
    GERMAN("de", "German"),
    FRENCH("fr", "French"),
    SPANISH("es", "Spanish"),
    ITALIAN("it", "Italian"),
    PORTUGUESE("pt", "Portuguese"),
    JAPANESE("ja", "Japanese", ownCatalog = true);

    /** The short mark on tiles and rows ("DE"); null for English, which shows none. */
    val chip: String? get() = if (this == ENGLISH) null else code.uppercase()

    companion object {
        /** By stored name; English when unknown (a backup from a newer version). */
        fun of(name: String?): CardLanguage = entries.firstOrNull { it.name == name } ?: ENGLISH
        fun ofCode(code: String): CardLanguage? = entries.firstOrNull { it.code.equals(code, ignoreCase = true) }

        /** The languages that are translations of the English cards (same ids): what a copy of an English card can be. */
        val TRANSLATIONS: List<CardLanguage> = entries.filter { it != ENGLISH && !it.ownCatalog }

        /** The languages a copy of [cardId] can be printed in: its own catalogue's, or English and its translations. */
        fun choicesFor(cardId: String): List<CardLanguage> =
            if (cardId.startsWith("ja@")) listOf(JAPANESE) else listOf(ENGLISH) + TRANSLATIONS
    }
}

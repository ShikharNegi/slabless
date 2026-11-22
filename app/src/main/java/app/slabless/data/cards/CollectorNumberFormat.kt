package app.slabless.data.cards

/** Formats a stored number/total the way it is printed on the card. */
object CollectorNumberFormat {

    /** TCGdex promo sets: their cards show no "/total". */
    val PROMO_SETS = setOf("basep", "wp", "np", "dpp", "hgssp", "bwp", "xyp", "smp", "swshp", "svp", "mep", "miscp")

    fun display(number: String, printedTotal: Int?): String {
        if (printedTotal == null) return number
        // Subset cards repeat their prefix on the total: "TG12/TG30", "GG01/GG70".
        val prefix = number.takeWhile { it.isLetter() }
        return "$number/$prefix$printedTotal"
    }
}

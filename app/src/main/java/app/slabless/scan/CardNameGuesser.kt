package app.slabless.scan

/**
 * Guesses the card name: the tallest text line in the top part of the card that isn't
 * one of the fixed labels printed around it (stage, HP, card type).
 */
object CardNameGuesser {

    private val LABELS = Regex(
        "^(BASIC|STAGE\\s*[12I]|VSTAR|VMAX|TRAINER|SUPPORTER|ITEM|STADIUM|TOOL|ENERGY|" +
            "SPECIAL ENERGY|POKEMON TOOL|TERA|ACE SPEC|RULE|EVOLVES FROM.*|PUT .*|HP\\s*\\d*|" +
            // older layouts: "Basic Pokémon", "Stage 1 Pokémon", "LV.X" printed by the name
            "(BASIC|STAGE\\s*[12I])\\s+POK.MON|LV\\.?\\s*X|" +
            // the same labels on cards in other languages (a letter with an accent may be read without it)
            "BASIS|BASE|B.SIC[OA]|PHASE\\s*[12I]|NIVEAU\\s*[12I]|FASE\\s*[12I]|LIVELLO\\s*[12I]|EST.GIO\\s*[12I]|" +
            "DRESSEUR|ENTRENADOR|ALLENATORE|TREINADOR|UNTERST.TZER|PARTIDARIO|AIUTO|APOIADOR|OBJE[TC]T?O?|STRUMENTO|" +
            "STADION|STADE|ESTADIO|EST.DIO|STADIO|ENERGIE|.NERGIE|ENERG.A|SPEZIAL-ENERGIE|.NERGIE SP.CIALE|ENERG.A ESPECIAL|ENERGIA SPECIALE|" +
            "ENTWICK.*|.VOLUTION DE.*|EVOLUCIONA DE.*|(SI )?EVOLVE DA.*|EVOLUI DE.*|" +
            // Japanese cards: basic, stage 1 / 2, "evolves from …", and the trainer kinds
            "たね|[12]\\s*進化|.*から進化|グッズ|サポート|スタジアム|ポケモンのどうぐ|トレーナーズ|特殊エネルギー|基本エネルギー)$",
        RegexOption.IGNORE_CASE,
    )
    private val TRAILING_HP = Regex("\\s*(HP|KP|PV|PS)?\\s*\\d{2,3}\\s*(HP|KP|PV|PS)?$", RegexOption.IGNORE_CASE)

    /** An HP figure anywhere in a line: older cards print "60 HP" right after the name, then an energy symbol. */
    private val HP_ANYWHERE = Regex("\\b\\d{2,3}\\s*(HP|KP|PV|PS)\\b|\\b(HP|KP|PV|PS)\\s*\\d{2,3}\\b", RegexOption.IGNORE_CASE)

    /** An energy symbol read as one small letter after the name ("Sparkmouse w"). */
    private val TRAILING_SYMBOL = Regex("\\s+[a-z]$")

    /** "BASIC" or "STAGE" with a letter misread ("EASIC", "RASIG"): a label, not a name. */
    private fun isMisreadLabel(text: String): Boolean {
        val t = text.trim()
        // the labels are printed in capitals; a name in ordinary case one letter from them stays a name
        if (t != t.uppercase()) return false
        return listOf("BASIC", "STAGE").any { label ->
            kotlin.math.abs(label.length - t.length) <= 1 && ScanEvidence.substringDistance(label, t) <= 1 &&
                ScanEvidence.substringDistance(t, label) <= 1
        }
    }

    fun guess(lines: List<TextLine>): String? {
        if (lines.isEmpty()) return null
        // a two-half card's name, on any line: its text runs sideways, so height and position say nothing
        TwoHalfCards.nameIn(lines)?.let { return it }
        val top = lines.minOf { it.top }
        val bottom = lines.maxOf { it.top + it.height }
        val cutoff = top + (bottom - top) * 0.3
        return lines
            .filter { it.top <= cutoff }
            .map { l -> l.copy(text = l.text.replace(TRAILING_HP, "").replace(HP_ANYWHERE, " ").trim().replace(TRAILING_SYMBOL, "").trim()) }
            .filter { line ->
                line.text.count(Char::isLetter) >= 3 &&
                    !LABELS.matches(line.text) && !isMisreadLabel(line.text) && !TwoHalfCards.isOnlyType(line.text) &&
                    CollectorNumberParser.parse(line.text) == null
            }
            .maxByOrNull { it.height }
            ?.text
            ?.let(::stripReadJunk)
            ?.let(::tidy)
    }

    /**
     * Drops what the reader often glues around a name (owner's real scans, Dec 2026: ~1 frame in 5 of a readable
     * name had some): a stage/VSTAR label before it, misread ("VTAR Sparkmouse", "CASIS Sparkmouse", "ASICSparkmouse"),
     * an "LV.X" mark after it read as "w.X"/"uX", a card-type mark read as "K", "@X" or "OX" (left off: the name
     * search finds the marked names too), and an HP figure or short symbol run with junk after it ("Sparkmouse280*",
     * "Sparkmouse wA4"). Keeps the name as read when that would leave fewer than 3 letters.
     */
    fun stripReadJunk(name: String): String {
        var s = name.trim()
        // a misread label word in front: mostly capitals, close to BASIC / STAGE / VSTAR
        val first = s.substringBefore(' ')
        if (first != s && looksLikeLabel(first.trim { !it.isLetter() })) s = s.substringAfter(' ').trim()
        // a misread label glued on in capitals: "ASICSparkmouse"
        LEADING_CAPITALS.find(s)?.let { m -> if (looksLikeLabel(m.groupValues[1])) s = s.substring(m.groupValues[1].length) }
        s = s.replace(TRAILING_HP_JUNK, "").trim()
        repeat(2) { s = s.replace(TRAILING_DIGIT_WORD, "").trim() }
        s = s.replace(LEVEL_X, "$1").replace(MISREAD_MARK, "").trim()
        return if (s.count(Char::isLetter) >= 3) s else name.trim()
    }

    private fun looksLikeLabel(word: String): Boolean {
        val letters = word.filter(Char::isLetter)
        if (letters.length < 4 || letters.count(Char::isUpperCase) < letters.length - 1) return false
        if (letters.uppercase() == "MEGA") return false
        val w = letters.uppercase()
        return listOf("BASIC", "STAGE", "VSTAR").any { label ->
            minOf(ScanEvidence.substringDistance(label, w), ScanEvidence.substringDistance(w, label)) <= 2
        }
    }

    private val LEADING_CAPITALS = Regex("^([A-Z]{3,6})(?=[A-Z][a-z]{2})")
    private val TRAILING_HP_JUNK = Regex("\\s*\\d{2,3}\\s*[^\\p{L}\\d\\s]+$")
    private val TRAILING_DIGIT_WORD = Regex("(?<=\\S)\\s+(?=\\S{0,4}\\d)\\S{1,5}$")
    // "w"/"v"/"u" only with a dot or space: a name can end in one ("…ewX" is a name plus a mark)
    private val LEVEL_X = Regex("(\\p{Ll})(\\s(LV\\.?|[wvu]\\.?)|LV\\.?|[wvu]\\.)X$")
    private val MISREAD_MARK = Regex("(?<=\\p{Ll})(\\s[@eoO0]?|[@O0])?[XK]$")

    /**
     * The card-type mark after a name is printed as a stylised logo that the text reader often joins onto the
     * name ("Greninjaex" for "Greninja ex"): split it off again. These are the game's card-type terms, never
     * part of a creature's name in capitals ("GX", "V", ...); lower-case "ex" could end a name, so the lookup
     * also tries the joined spelling when the split one finds nothing ([joined]).
     */
    fun tidy(name: String): String = name.trim().replace(GLUED_SUFFIX, "$1 $2")

    /** The name as read before [tidy] split a card-type mark off it, or null if it didn't. */
    fun joined(name: String): String? = SPLIT_SUFFIX.find(name)?.let { name.removeRange(it.range.first, it.range.first + 1) }

    /**
     * The name for a name search with stray reads around it dropped: words without letters (HP figures, energy
     * symbols read as "@" or "4") at either end, and symbols stuck to the ends ("Voltfang:"). Null if that changes
     * nothing or leaves no name.
     */
    fun searchName(name: String): String? {
        val words = name.trim().split(Regex("\\s+")).map { it.trim { c -> !c.isLetterOrDigit() } }
        val kept = words.dropWhile { w -> w.none(Char::isLetter) }.dropLastWhile { w -> w.none(Char::isLetter) }
        return kept.joinToString(" ").takeIf { it.count(Char::isLetter) >= 3 && it != name.trim() }
    }

    private val GLUED_SUFFIX = Regex("([a-z])(ex|EX|GX|VMAX|VSTAR|V)$")
    private val SPLIT_SUFFIX = Regex(" (ex|EX|GX|VMAX|VSTAR|V)$")
}

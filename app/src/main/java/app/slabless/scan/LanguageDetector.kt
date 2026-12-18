package app.slabless.scan

import app.slabless.data.db.entity.CardLanguage
import java.text.Normalizer

/**
 * Works out the language a card is printed in from the text read off it, on the phone: every card's attack and rules
 * text uses a small set of ordinary words ("Schadenspunkte", "votre", "oponente"), and the ones below belong to one
 * of the languages only. They were picked from 260 cards read in all six (words of 4+ letters, accents dropped, that
 * none of the other five uses nor the text of real scans of English cards). On 1,178 other English cards and 23,421
 * logged frames of English ones: never called anything but English; on ~360 cards per other language: 85-95% right,
 * the rest undecided, never another language.
 */
object LanguageDetector {
    private const val MIN_WORDS = 2
    private val ACCENTS = Regex("\\p{Mn}+")
    private val NOT_LETTERS = Regex("[^a-z]+")

    private val WORDS: Map<CardLanguage, Set<String>> = mapOf(
        // words of English cards that none of the others prints: they speak against a stray match
        CardLanguage.ENGLISH to words(
            "attacks bench benched coin evolves flip heads heal into knocked search shuffle than then weakness " +
            "with ",
        ),
        CardLanguage.GERMAN to words(
            "ablagestapel aktive aktiven aktives angelegt angelegte angelegten angriff anschliessend anzahl " +
            "attacken auch beliebig bevor dein deine deinem deinen deiner deines diese diesem dieser dieses durch " +
            "durchsuche effekte eine einmal einsetzen energiekarten energien entwickelt fugt gegen gegner gegners " +
            "heile itemkarten jede jedes jetzt kann kannst karte karten keine kopf lege mehr mindestens mische " +
            "munze munzen nach nachsten nicht nimm nimmt paralysiert preiskarten resistenz ruckzug ruckzugskosten " +
            "runde schaden schadensmarken schadenspunkte schwache selbst spiel spielen spielst unterstutzerkarte " +
            "verhindere verteidigende wahrend weitere wende weniger werden wird wirf zugefugt zuges ",
        ),
        CardLanguage.FRENCH to words(
            "actif adversaire affectes ajoutez appliquez attachee attachees attaque attaquer attaques aussi " +
            "autant autres avant avec cartes cette chacun chaque cherchez dans defausse defaussez defenseur " +
            "degats deplacez dessus echangez effets empoisonne endormi energies ensuite evitez evoluer facon " +
            "faiblesse fois inflige infliges joueur jouez jusqu lancez lorsque maintenant marqueur marqueurs " +
            "melangez meme moins montrez multiplies niveau paralyse pendant peut piece pieces piocher piochez " +
            "placer placez pouvez prochain puis recompense regardez reste retraite soignez sont subit " +
            "supplementaires toutes utiliser votre voulez vous ",
        ),
        CardLanguage.SPANISH to words(
            "afectado alguna apliques banca baraja barajalas busca cabeza cambia cambiar cantidad cualquier " +
            "cuando debilidad descarta descartes desees despues dormido efecto efectos ellas ellos encuentres " +
            "ensena ensenar estar evita evoluciona evolucionar fuera habilidad hace hacen hacer haces hasta hayas " +
            "infligido infligidos juegas juego jugador jugadores lanza manera mientras mismo moneda monedas mueve " +
            "ninguna nuevo paralizado pasa ponerlo ponlas ponlo primeras puede puedes puntos quedan queden " +
            "quemado resto resulta retirada rival roba robar tambien tenga tiene tienes unida unidas ",
        ),
        CardLanguage.ITALIAN to words(
            "abilita addormentato aggiungile anche applicare applicato assegnata assegnate attaccare attacchi " +
            "attacco attivo aver avvelenato avversario azione bruciato cerca ciascuno dagli dalla danni danno " +
            "debolezza degli della delle difensore effetti effetto esce evoluzione giochi guarda infligge " +
            "inflitti lancia livello mazzo meno messo metti modo moneta nella ogni panchina paralizzato pescare " +
            "prendi presente previeni prima prossimo puoi qualsiasi quel quelle questa questo resistenza " +
            "rimanenti rimischia ritirata scambia scarta scarti segnalini segnalino sposta stesso testa tuoi " +
            "tutte tutti usare viene volte ",
        ),
        CardLanguage.PORTUGUESE to words(
            "adicionais adormecido afetado agora algum alguma aplique aquele ativo baixo banco baralho causa " +
            "causado causados causar causara coloca colocar coloque comprar compre danificado danos descartada " +
            "desejar desta deste efeitos embaralha embaralhe enquanto estagio estiver evolucao evolui evoluir " +
            "fara fizer fraqueza habilidade inves jogador jogadores jogar jogo jogue ligada ligadas mais mesmo " +
            "moeda moedas neste nocauteado olhe oponente paralisado pilha pode podera pontos previna procure " +
            "propria proxima qualquer quantidade queimado recuo revelar revele sair seguida seus tambem tiver " +
            "troque viradas voce ",
        ),
    )

    /** The language box newer cards print between the set code and the number ("CRI DE 119/086"). */
    private val BOX = Regex("(?<![A-Za-z])(EN|DE|FR|IT|ES|PT)\\s?[0-9OIl]{1,3}\\s*/\\s*\\d")

    /** The language of a card with these lines on it; null when there isn't enough text to tell. */
    fun detect(lines: List<String>): CardLanguage? {
        // Japanese cards print their stage, attacks and rules in kana, which no other language here uses
        if (isJapanese(lines)) return CardLanguage.JAPANESE
        val found = counts(lines)
        val box = lines.firstNotNullOfOrNull { BOX.find(it) }?.let { CardLanguage.ofCode(it.groupValues[1]) }
        val (best, most) = found.entries.maxByOrNull { it.value } ?: return box
        val next = found.filterKeys { it != best }.values.maxOrNull() ?: 0
        return when {
            most >= MIN_WORDS && most >= 2 * next -> best
            // the box is small print: it decides only when the words don't speak for another language
            box != null && found.keys.all { it == box } -> box
            else -> null
        }
    }

    /** A language the text hints at (one word of it, none of any other), for a card [detect] can't decide. */
    fun hint(lines: List<String>): CardLanguage? = counts(lines).keys.singleOrNull()?.takeIf { it != CardLanguage.ENGLISH }

    /**
     * Japanese: at least [MIN_KANA] hiragana or katakana read. A Japanese card has dozens (stage "たね", attack names,
     * rules); a stray OCR misread of Latin text gives none. Kanji alone (Chinese cards) doesn't count.
     */
    fun isJapanese(lines: List<String>): Boolean =
        lines.sumOf { line -> line.count { it in '\u3041'..'\u30FA' } } >= MIN_KANA

    private const val MIN_KANA = 4

    private fun counts(lines: List<String>): Map<CardLanguage, Int> {
        val read = lines.flatMap { plain(it).split(NOT_LETTERS) }.toSet()
        return WORDS.mapValues { (_, words) -> words.count { it in read } }.filterValues { it > 0 }
    }

    /** Lower case without accents, which are often misread ("dégâts" → "degats"). */
    private fun plain(text: String): String =
        Normalizer.normalize(text, Normalizer.Form.NFD).replace(ACCENTS, "").lowercase().replace("ß", "ss")

    private fun words(list: String): Set<String> = list.trim().split(' ').toSet()
}

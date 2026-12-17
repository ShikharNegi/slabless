package app.slabless.scan

import app.slabless.data.db.entity.CardLanguage
import com.google.common.truth.Truth.assertThat
import org.junit.Test

class LanguageDetectorTest {

    private fun detect(vararg lines: String) = LanguageDetector.detect(lines.toList())

    @Test
    fun `tells the languages apart by their ordinary words`() {
        assertThat(detect("Wirf eine Münze. Bei Kopf fügt diese Attacke", "20 Schadenspunkte mehr zu.")).isEqualTo(CardLanguage.GERMAN)
        assertThat(detect("Lancez une pièce. Si c'est face, cette attaque inflige", "20 dégâts supplémentaires.")).isEqualTo(CardLanguage.FRENCH)
        assertThat(detect("Lanza 1 moneda. Si sale cara, este ataque hace", "20 puntos de daño más.")).isEqualTo(CardLanguage.SPANISH)
        assertThat(detect("Lancia una moneta. Se esce testa, questo attacco", "infligge 20 danni in più.")).isEqualTo(CardLanguage.ITALIAN)
        assertThat(detect("Jogue 1 moeda. Se sair cara, este ataque causa", "20 pontos de dano a mais.")).isEqualTo(CardLanguage.PORTUGUESE)
    }

    @Test
    fun `an English card is English, and a bare one undecided`() {
        assertThat(detect("Flip a coin. If heads, this attack does 20 more damage.", "weakness")).isEqualTo(CardLanguage.ENGLISH)
        assertThat(detect("Cinderhorn", "125/197", "HP 120")).isNull()
        assertThat(detect()).isNull()
    }

    @Test
    fun `accents may be lost, one stray word is not enough`() {
        assertThat(detect("inflige 20 degats")).isEqualTo(CardLanguage.FRENCH)
        assertThat(detect("degats")).isNull()
        assertThat(LanguageDetector.hint(listOf("degats"))).isEqualTo(CardLanguage.FRENCH)
        assertThat(LanguageDetector.hint(listOf("degats", "shuffle"))).isNull()
    }

    @Test
    fun `the language box by the number counts unless the words say otherwise`() {
        assertThat(detect("EMC DE 125/197")).isEqualTo(CardLanguage.GERMAN)
        assertThat(detect("EMC EN 125/197")).isEqualTo(CardLanguage.ENGLISH)
        assertThat(detect("EMC IT 125/197", "votre adversaire")).isEqualTo(CardLanguage.FRENCH)
    }
}

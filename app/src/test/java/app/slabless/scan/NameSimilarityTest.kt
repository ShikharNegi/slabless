package app.slabless.scan

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class NameSimilarityTest {
    @Test
    fun `ignores case, punctuation and accents`() {
        assertThat(NameSimilarity.score("PROFESSORS RESEARCH", "Professor's Research")).isEqualTo(1.0)
        assertThat(NameSimilarity.score("Flabebe", "Flabébé")).isEqualTo(1.0)
    }

    @Test
    fun `close OCR reads beat unrelated names`() {
        val close = NameSimilarity.score("Flarebeast cx", "Flarebeast ex")
        val far = NameSimilarity.score("Flarebeast cx", "Mossling")
        assertThat(close).isGreaterThan(0.8)
        assertThat(far).isLessThan(0.4)
    }

    @Test
    fun `a prefix read scores well`() {
        assertThat(NameSimilarity.score("Professor", "Professor's Research")).isGreaterThan(0.5)
        assertThat(NameSimilarity.score("", "x")).isEqualTo(0.0)
    }
}

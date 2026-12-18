package app.slabless.scan

import app.slabless.scan.ReaderChoice.Reader
import com.google.common.truth.Truth.assertThat
import org.junit.Test

class ReaderChoiceTest {
    private var now = 0L
    private val choice = ReaderChoice { now }

    @Test
    fun `English cards go to the Latin reader, with an occasional Japanese probe that is dropped`() {
        val readers = List(16) { choice.next().also { r -> assertThat(choice.read(r, japanese = false)).isEqualTo(r == Reader.LATIN) } }
        assertThat(readers.count { it == Reader.JAPANESE_PROBE }).isEqualTo(2)
        assertThat(readers.count { it == Reader.LATIN }).isEqualTo(14)
    }

    @Test
    fun `once Japanese text is seen, every frame goes to the Japanese reader until it's gone for a while`() {
        repeat(7) { choice.read(choice.next(), japanese = false) }
        val probe = choice.next()
        assertThat(probe).isEqualTo(Reader.JAPANESE_PROBE)
        assertThat(choice.read(probe, japanese = true)).isTrue()
        now += 1_000
        assertThat(choice.next()).isEqualTo(Reader.JAPANESE)
        now += ReaderChoice.JAPANESE_HOLD_MS
        assertThat(choice.next()).isNotEqualTo(Reader.JAPANESE)
    }
}

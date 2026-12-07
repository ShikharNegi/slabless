package app.slabless.scan

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class ScanEvidenceTest {

    @Test
    fun `phrases are found inside lines, ignoring spaces and symbols`() {
        val seen = ScanEvidence(listOf("Ability Smooth Coat", "Night Veil 130+"))
        assertThat(seen.mention("Smooth Coat")).isEqualTo(1.0)
        assertThat(seen.mention("night-veil")).isEqualTo(1.0)
    }

    @Test
    fun `a few misread letters still count as read`() {
        val seen = ScanEvidence(listOf("Ablity Smooth Goat"))
        assertThat(seen.mention("Smooth Coat")).isAtLeast(0.8)
        assertThat(seen.mention("Thunder Crash")).isLessThan(0.5)
    }

    @Test
    fun `short phrases must be a whole word`() {
        val seen = ScanEvidence(listOf("Rocky Slam", "Bite"))
        assertThat(seen.mention("Bite")).isEqualTo(1.0)
        assertThat(seen.mention("Rock")).isEqualTo(0.0)
    }

    @Test
    fun `a short name with its mark may be read squashed into a line`() {
        val seen = ScanEvidence(listOf("oAeZap eX", "Rocky Slam"))
        assertThat(seen.mention("Zap ex")).isEqualTo(1.0)
        // one short word still has to stand alone
        assertThat(seen.mention("Zap")).isEqualTo(0.0)
    }

    @Test
    fun `HP is found on its own or joined to the letters`() {
        assertThat(ScanEvidence(listOf("Velvetail HP240")).hasNumber(240)).isTrue()
        assertThat(ScanEvidence(listOf("240HP")).hasNumber(240)).isTrue()
        assertThat(ScanEvidence(listOf("240 ×2")).hasNumber(240)).isTrue()
        assertThat(ScanEvidence(listOf("1240")).hasNumber(240)).isFalse()
    }

    @Test
    fun `HP read either way round, most often first`() {
        val seen = ScanEvidence(listOf("Sparkmouse 60 HP", "HP 60", "HP70", "1240", "25 HP"))
        assertThat(seen.hpRead()).containsExactly(60, 70).inOrder()
    }

    @Test
    fun `set codes are three-capital runs on a line with a number`() {
        val seen = ScanEvidence(listOf("JCRI19/086", "OPBLa g15/084", "WEAKNESS"))
        assertThat(seen.codeCandidates()).containsExactly("JCR", "CRI", "OPB", "PBL")
    }

    @Test
    fun `the collector keeps the last few seconds and can be cleared`() {
        val collector = ScanEvidenceCollector(windowMs = 5_000)
        collector.add(listOf(TextLine("Old card", 0, 10)), now = 0)
        collector.add(listOf(TextLine("New card", 0, 10)), now = 4_000)
        assertThat(collector.snapshot(now = 6_000).lines).containsExactly("New card")
        collector.clear()
        assertThat(collector.snapshot(now = 6_000).isEmpty).isTrue()
    }

    @Test
    fun `the collector keeps the names guessed, most often read first`() {
        val collector = ScanEvidenceCollector(windowMs = 5_000)
        val name = { text: String -> listOf(TextLine(text, 0, 40)) }
        val first = CardNameGuesser.guess(name("Velvetail"))
        val second = CardNameGuesser.guess(name("Velvetal"))
        collector.add(name("Velvetal"), now = 0)
        collector.add(name("Velvetail"), now = 1_000)
        collector.add(name("Velvetail"), now = 2_000)
        assertThat(collector.snapshot(now = 2_000).names).containsExactlyElementsIn(listOfNotNull(first, second).distinct()).inOrder()
        assertThat(collector.snapshot(now = 6_500).names).containsExactlyElementsIn(listOfNotNull(first)).inOrder()
        collector.clear()
        assertThat(collector.snapshot(now = 6_500).names).isEmpty()
    }

    @Test
    fun `the collector keeps at most the newest lines`() {
        val collector = ScanEvidenceCollector(maxLines = 2)
        collector.add(listOf(TextLine("a", 0, 1), TextLine("b", 0, 1), TextLine("c", 0, 1)), now = 0)
        assertThat(collector.snapshot(now = 0).lines).containsExactly("b", "c")
    }
}

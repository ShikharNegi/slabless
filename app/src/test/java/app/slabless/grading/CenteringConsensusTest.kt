package app.slabless.grading

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class CenteringConsensusTest {
    @Test
    fun `the border most frames agree on wins, even when nearly half misread it`() {
        // the holo front's top border (card-videos14): silver border, then a light-grey name bar;
        // some frames miss that faint boundary and run on to the next one
        val top = listOf(2.8, 4.7, 2.7, 4.7, 5.6, 2.8, 2.8, 5.4, 2.7, 5.5, 5.3, 2.7)
        assertThat(CenteringMeasurer.consensus(top)).isWithin(0.05).of(2.75)
        assertThat(CenteringMeasurer.median(top)).isGreaterThan(3.5) // what the old rule gave
    }

    @Test
    fun `readings that all agree give their mean, and a few strays are ignored`() {
        assertThat(CenteringMeasurer.consensus(listOf(3.4, 3.3, 7.9, 3.4, 3.3, 8.8, 3.4))).isWithin(0.05).of(3.36)
        assertThat(CenteringMeasurer.consensus(listOf(3.0))).isEqualTo(3.0)
        assertThat(CenteringMeasurer.consensus(emptyList()).isNaN()).isTrue()
    }
}

package app.slabless.grading

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class EdgeLinesTest {
    private val centering = Centering(3.6, 2.4, 3.2, 2.8, 0.9)
    private val lines = EdgeLines.of(centering, CardGeometry.MARGIN_PX)

    @Test
    fun `round-trips the saved centering`() {
        val c = lines.centering()
        assertThat(c.leftMm).isWithin(1e-9).of(3.6)
        assertThat(c.rightMm).isWithin(1e-9).of(2.4)
        assertThat(c.topMm).isWithin(1e-9).of(3.2)
        assertThat(c.bottomMm).isWithin(1e-9).of(2.8)
        assertThat(lines.edgesMoved).isFalse()
        assertThat(lines.width).isEqualTo(630.0 + 2 * CardGeometry.MARGIN_PX)
    }

    @Test
    fun `lines stay in order and inside the picture`() {
        assertThat(lines.moved(EdgeLine.INNER_LEFT, 0.0).innerLeft).isEqualTo(lines.outerLeft + 2)
        assertThat(lines.moved(EdgeLine.OUTER_RIGHT, 5000.0).outerRight).isEqualTo(lines.width)
        assertThat(lines.moved(EdgeLine.INNER_BOTTOM, 2000.0).innerBottom).isEqualTo(lines.outerBottom - 2)
        assertThat(lines.moved(EdgeLine.OUTER_TOP, -9.0).outerTop).isEqualTo(0.0)
    }

    @Test
    fun `picks the nearest line within reach`() {
        assertThat(lines.nearest(lines.innerLeft + 3, 400.0, 10.0)).isEqualTo(EdgeLine.INNER_LEFT)
        assertThat(lines.nearest(300.0, lines.outerBottom - 1, 10.0)).isEqualTo(EdgeLine.OUTER_BOTTOM)
        assertThat(lines.nearest(300.0, 400.0, 10.0)).isNull()
    }

    @Test
    fun `moving an edge rescales so the card stays 63 mm wide`() {
        // Real left edge 1 mm further out: the card spans 640 units, so 10.16 units per mm.
        val moved = lines.moved(EdgeLine.OUTER_LEFT, lines.outerLeft - 10)
        assertThat(moved.edgesMoved).isTrue()
        val c = moved.centering()
        assertThat(c.leftMm).isWithin(1e-6).of(46.0 / (640.0 / 63))
        assertThat(c.rightMm).isWithin(1e-6).of(24.0 / (640.0 / 63))
        val r = moved.recrop()
        // The new edge maps to the standard place, and the right edge stays put.
        assertThat(moved.outerLeft * r.scaleX + r.offsetX).isWithin(1e-9).of(CardGeometry.MARGIN_PX.toDouble())
        assertThat(moved.outerRight * r.scaleX + r.offsetX).isWithin(1e-9).of(CardGeometry.MARGIN_PX + 630.0)
    }
}

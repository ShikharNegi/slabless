package app.slabless.grading

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class ReportCropsTest {
    private val m = CardGeometry.MARGIN_PX

    @Test
    fun `corner crops hold the corner 3 mm in from two sides`() {
        assertThat(ReportCrops.corner(CardCorner.TOP_LEFT, m)).isEqualTo(UnitRect(m - 30.0, m - 30.0, 120.0, 120.0))
        val br = ReportCrops.corner(CardCorner.BOTTOM_RIGHT, m)
        assertThat(br.x + br.width).isEqualTo(m + 630.0 + 30)
        assertThat(br.y + br.height).isEqualTo(m + 880.0 + 30)
    }

    @Test
    fun `edge strips run the full length with a little table outside`() {
        val top = ReportCrops.edge(CardEdge.TOP, m)
        assertThat(top.width).isEqualTo(690.0)
        assertThat(top.height).isEqualTo(90.0)
        val right = ReportCrops.edge(CardEdge.RIGHT, m)
        assertThat(right.x + right.width).isEqualTo(m + 630.0 + 30)
        assertThat(right.height).isEqualTo(940.0)
    }

    @Test
    fun `older pictures without margin are clamped to the picture`() {
        assertThat(ReportCrops.corner(CardCorner.TOP_LEFT, 0)).isEqualTo(UnitRect(0.0, 0.0, 90.0, 90.0))
        val bottom = ReportCrops.edge(CardEdge.BOTTOM, 0)
        assertThat(bottom.y + bottom.height).isEqualTo(880.0)
    }
}

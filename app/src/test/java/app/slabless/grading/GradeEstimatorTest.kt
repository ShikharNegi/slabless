package app.slabless.grading

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class GradeEstimatorTest {
    private fun centering(l: Double, r: Double, t: Double, b: Double) = Centering(l, r, t, b, 1.0)
    private val perfect = centering(2.5, 2.5, 2.5, 2.5)
    private fun mark(x: Double, y: Double, area: Double, kind: MarkKind = MarkKind.PERSISTENT, w: Double = 1.0, h: Double = 1.0) =
        FlawMark(kind, x, y, w, h, area)
    private fun clean(unchecked: Double = 0.0) = CardCorner.entries.associateWith { FlawMap(emptyList(), unchecked) }

    @Test
    fun `a clean, well centred card checked in detail is 9 to 10, most likely 10`() {
        val e = GradeEstimator.estimate(SideInput(perfect, clean()), SideInput(perfect, clean()))
        assertThat(e.likely).isEqualTo(10)
        assertThat(e.low to e.high).isEqualTo(9 to 10)
        assertThat(e.confidence).isEqualTo(Confidence.HIGH)
        assertThat(e.categories[GradeCategory.SURFACE]).isNull()
        assertThat(e.reasons).isEmpty()
        assertThat(e.corners).hasSize(8)
        assertThat(e.edges).hasSize(8)
    }

    @Test
    fun `a quick check can't promise a top grade and says why`() {
        val e = GradeEstimator.estimate(SideInput(centering(2.4, 2.5, 3.0, 2.3)))
        assertThat(e.confidence).isEqualTo(Confidence.LOW)
        assertThat(e.categories[GradeCategory.CENTERING]).isEqualTo(9) // 57/43
        assertThat(e.categories[GradeCategory.CORNERS]).isNull()
        assertThat(e.likely).isEqualTo(9)
        assertThat(e.low to e.high).isEqualTo(7 to 9)
        assertThat(e.reasons.first().text).isEqualTo("Front centering: left/right 49/51, top/bottom 57/43")
        assertThat(e.reasons.last().text).contains("detailed check")
    }

    @Test
    fun `the back is allowed more off-centre than the front`() {
        assertThat(GradeEstimator.centeringGrade(centering(2.0, 3.0, 2.5, 2.5), CardFace.FRONT)).isEqualTo(9) // 60/40
        assertThat(GradeEstimator.centeringGrade(centering(1.5, 3.5, 2.5, 2.5), CardFace.FRONT)).isEqualTo(7) // 70/30
        assertThat(GradeEstimator.centeringGrade(centering(1.5, 3.5, 2.5, 2.5), CardFace.BACK)).isEqualTo(10)
        assertThat(GradeEstimator.centeringGrade(centering(0.4, 4.6, 2.5, 2.5), CardFace.BACK)).isEqualTo(8) // 92/8
    }

    @Test
    fun `the damaged test card - the chip sets the grade and leads the reasons`() {
        // what the close-ups of the deliberately damaged card found (back), front clean
        val back = mapOf(
            CardCorner.TOP_LEFT to FlawMap(listOf(mark(0.3, 0.3, 1.26)), 0.22),
            CardCorner.TOP_RIGHT to FlawMap(listOf(mark(0.3, 0.3, 1.74), mark(1.6, 16.1, 2.59, w = 1.2, h = 6.1)), 0.0),
            CardCorner.BOTTOM_LEFT to FlawMap(emptyList(), 0.19),
            CardCorner.BOTTOM_RIGHT to FlawMap(listOf(mark(0.3, 0.3, 1.17), mark(2.0, 1.3, 1.01), mark(16.3, 0.3, 0.55)), 0.0),
        )
        val e = GradeEstimator.estimate(SideInput(centering(2.4, 2.5, 3.0, 2.3), clean()), SideInput(centering(3.1, 3.2, 3.5, 3.7), back))
        assertThat(e.categories[GradeCategory.CENTERING]).isEqualTo(9)
        assertThat(e.categories[GradeCategory.CORNERS]).isEqualTo(6)
        assertThat(e.categories[GradeCategory.EDGES]).isEqualTo(6) // the right-edge mark
        assertThat(e.likely).isEqualTo(6)
        assertThat(e.low to e.high).isEqualTo(6 to 7)
        assertThat(e.confidence).isEqualTo(Confidence.HIGH)
        val corner = e.corners.single { it.face == CardFace.BACK && it.corner == CardCorner.TOP_RIGHT }
        assertThat(corner.grade).isEqualTo(6)
        val right = e.edges.single { it.face == CardFace.BACK && it.edge == CardEdge.RIGHT }
        assertThat(right.worst!!.areaMm2).isEqualTo(2.59)
        assertThat(e.edges.single { it.face == CardFace.BACK && it.edge == CardEdge.BOTTOM }.grade).isEqualTo(8)
        assertThat(e.reasons.map { it.grade }).isInOrder()
        assertThat(e.reasons.first().text).startsWith("Back top right corner")
    }

    @Test
    fun `one weak spot on an otherwise clean card sets the most likely grade`() {
        val front = clean().toMutableMap()
        front[CardCorner.BOTTOM_LEFT] = FlawMap(listOf(mark(0.3, 0.3, 0.5)), 0.0) // corner 8
        val e = GradeEstimator.estimate(SideInput(perfect, front), SideInput(perfect, clean()))
        assertThat(e.likely).isEqualTo(8)
        assertThat(e.low to e.high).isEqualTo(8 to 9)
    }

    @Test
    fun `the overall grade is one above the weakest only when everything else is clearly better`() {
        val front = clean().toMutableMap()
        front[CardCorner.BOTTOM_LEFT] = FlawMap(listOf(mark(0.3, 0.3, 4.0)), 0.0) // corner 5
        val e = GradeEstimator.estimate(SideInput(perfect, front), SideInput(perfect, clean()))
        assertThat(e.categories.values.filterNotNull()).containsExactly(10, 5, 10)
        assertThat(e.likely).isEqualTo(6)
    }

    @Test
    fun `scratch-like marks seen only at some angles count for less, and no back means medium confidence`() {
        val front = clean().toMutableMap()
        front[CardCorner.TOP_LEFT] = FlawMap(listOf(mark(10.0, 0.5, 1.2, MarkKind.ANGLE, w = 4.0, h = 0.5)), 0.0)
        val e = GradeEstimator.estimate(SideInput(perfect, front))
        assertThat(e.edges.single { it.edge == CardEdge.TOP }.grade).isEqualTo(8) // 1.2 mm² × 0.6 = 0.72
        assertThat(e.confidence).isEqualTo(Confidence.MEDIUM)
    }

    @Test
    fun `close-up marks land on the right spot of the saved picture`() {
        val m = mark(0.5, 2.0, 1.0, w = 1.0, h = 1.0)
        val (tl, _) = GradeEstimator.markInPicture(CardCorner.TOP_LEFT, m, margin = 80)
        assertThat(tl).isEqualTo(UnitRect(85.0, 100.0, 10.0, 10.0))
        val (br, crop) = GradeEstimator.markInPicture(CardCorner.BOTTOM_RIGHT, m, margin = 80)
        // mirrored back: 0.5 mm in from the right edge, 2 mm up from the bottom
        assertThat(br.x).isWithin(1e-9).of(80 + 630 - 5 - 10.0)
        assertThat(br.y).isWithin(1e-9).of(80 + 880 - 20 - 10.0)
        assertThat(crop.width).isEqualTo(80.0)
        assertThat(crop.x + crop.width).isAtMost(630 + 160.0)
    }

    @Test
    fun `reasons say which spot they are about`() {
        val back = clean().toMutableMap()
        back[CardCorner.TOP_RIGHT] = FlawMap(listOf(mark(0.3, 0.3, 1.7)), 0.0)
        val r = GradeEstimator.estimate(SideInput(perfect, clean()), SideInput(perfect, back)).reasons.single()
        assertThat(Triple(r.face, r.corner, r.edge)).isEqualTo(Triple(CardFace.BACK, CardCorner.TOP_RIGHT, null))
    }
}

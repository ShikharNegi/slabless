package app.slabless.grading

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class GradeEstimatorTest {
    private fun centering(l: Double, r: Double, t: Double, b: Double) = Centering(l, r, t, b, 1.0)
    private val perfect = centering(2.5, 2.5, 2.5, 2.5)
    private fun mark(x: Double, y: Double, area: Double, kind: MarkKind = MarkKind.PERSISTENT, w: Double = 1.0, h: Double = 1.0, contrast: Double = 20.0) =
        FlawMark(kind, x, y, w, h, area, contrast)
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
    fun `a small stark white fleck costs a point, a small faint mark doesn't`() {
        assertThat(GradeEstimator.cornerGrade(GradeEstimator.severity(mark(1.5, 0.8, 0.21, contrast = 70.0)))).isEqualTo(9)
        assertThat(GradeEstimator.cornerGrade(GradeEstimator.severity(mark(1.5, 0.8, 0.21, contrast = 20.0)))).isEqualTo(10)
        assertThat(GradeEstimator.cornerGrade(GradeEstimator.severity(mark(1.5, 0.8, 0.05, contrast = 70.0)))).isEqualTo(10)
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
    fun `a side whose edges were unclear doesn't count towards centering`() {
        // front 65/35 read on a wooden table (outline check doubted it), back fine
        val e = GradeEstimator.estimate(
            SideInput(centering(3.25, 1.75, 2.5, 2.5), clean(), centeringDoubtful = true),
            SideInput(perfect, clean()),
        )
        assertThat(e.categories[GradeCategory.CENTERING]).isEqualTo(10) // the back alone
        assertThat(e.reasons.none { it.category == GradeCategory.CENTERING }).isTrue()
        assertThat(e.confidence).isEqualTo(Confidence.MEDIUM) // everything seen, but centering in doubt
    }

    @Test
    fun `with only doubtful centering there's no centering grade, and a quick check has no estimate`() {
        val doubtful = SideInput(perfect, clean(), centeringDoubtful = true)
        val detailed = GradeEstimator.estimate(doubtful)
        assertThat(detailed.categories[GradeCategory.CENTERING]).isNull()
        assertThat(detailed.categories[GradeCategory.CORNERS]).isEqualTo(10)
        assertThat(ReportContent.scopeNote(detailed)).startsWith("Based on corners and edges only.")
        assertThat(GradeEstimator.estimateOrNull(SideInput(perfect, centeringDoubtful = true))).isNull()
    }

    @Test
    fun `the back is allowed more off-centre than the front`() {
        assertThat(GradeEstimator.centeringGrade(centering(2.0, 3.0, 2.5, 2.5), CardFace.FRONT)).isEqualTo(9) // 60/40
        assertThat(GradeEstimator.centeringGrade(centering(1.5, 3.5, 2.5, 2.5), CardFace.FRONT)).isEqualTo(7) // 70/30
        assertThat(GradeEstimator.centeringGrade(centering(1.5, 3.5, 2.5, 2.5), CardFace.BACK)).isEqualTo(10)
        assertThat(GradeEstimator.centeringGrade(centering(0.4, 4.6, 2.5, 2.5), CardFace.BACK)).isEqualTo(8) // 92/8
    }

    @Test
    fun `the damaged test card - the worst corner sets the grade and leads the reasons`() {
        // what the close-ups of the deliberately damaged card found on its back (card-videos8), front clean
        val back = mapOf(
            CardCorner.TOP_LEFT to FlawMap(listOf(mark(0.3, 0.3, 1.22, contrast = 17.0)), 0.10), // fold whitening
            CardCorner.TOP_RIGHT to FlawMap(listOf(mark(0.3, 0.3, 2.37, contrast = 43.0)), 0.12), // chip
            CardCorner.BOTTOM_LEFT to FlawMap(listOf(mark(0.8, 0.3, 7.0, w = 2.4, h = 5.9, contrast = 19.0), mark(4.1, 1.4, 0.66, contrast = 15.0)), 0.14), // scratch
            CardCorner.BOTTOM_RIGHT to FlawMap(listOf(mark(0.3, 0.3, 1.01, contrast = 28.0), mark(20.4, 0.7, 2.01, w = 2.5, h = 2.1, contrast = 18.0)), 0.11),
        )
        val e = GradeEstimator.estimate(SideInput(centering(2.4, 2.4, 2.7, 2.4), clean()), SideInput(centering(3.2, 3.2, 3.5, 3.8), back))
        assertThat(e.categories[GradeCategory.CENTERING]).isEqualTo(10)
        assertThat(e.categories[GradeCategory.CORNERS]).isEqualTo(5) // the scratch at the bottom left
        assertThat(e.categories[GradeCategory.EDGES]).isEqualTo(8)
        assertThat(e.likely).isEqualTo(6)
        assertThat(e.low to e.high).isEqualTo(6 to 7)
        assertThat(e.confidence).isEqualTo(Confidence.HIGH)
        fun corner(c: CardCorner) = e.corners.single { it.face == CardFace.BACK && it.corner == c }.grade
        assertThat(corner(CardCorner.TOP_RIGHT)).isEqualTo(6) // the stark chip counts double
        assertThat(corner(CardCorner.TOP_LEFT)).isEqualTo(9)
        // the faint 0.66 mm² mark beside the scratch costs nothing
        assertThat(e.edges.single { it.face == CardFace.BACK && it.edge == CardEdge.BOTTOM }.worst!!.areaMm2).isEqualTo(2.01)
        assertThat(e.reasons.map { it.grade }).isInOrder()
        assertThat(e.reasons.first().text).startsWith("Back bottom left corner")
    }

    @Test
    fun `faint specks like those on clean cards cost nothing`() {
        // what clean cards showed: small marks barely standing out
        val back = clean().toMutableMap()
        back[CardCorner.TOP_LEFT] = FlawMap(listOf(mark(0.3, 12.3, 0.28, contrast = 8.0), mark(0.3, 35.1, 0.40, contrast = 8.0)), 0.16)
        back[CardCorner.BOTTOM_LEFT] = FlawMap(listOf(mark(0.3, 0.3, 0.85, contrast = 18.0)), 0.0)
        val e = GradeEstimator.estimate(SideInput(perfect, clean()), SideInput(perfect, back))
        assertThat(e.likely).isEqualTo(10)
        assertThat(e.reasons).isEmpty()
    }

    @Test
    fun `one weak spot on an otherwise clean card sets the most likely grade`() {
        val front = clean().toMutableMap()
        front[CardCorner.BOTTOM_LEFT] = FlawMap(listOf(mark(0.3, 0.3, 2.0)), 0.0) // corner 8
        val e = GradeEstimator.estimate(SideInput(perfect, front), SideInput(perfect, clean()))
        assertThat(e.likely).isEqualTo(8)
        assertThat(e.low to e.high).isEqualTo(8 to 9)
    }

    @Test
    fun `the overall grade is one above the weakest only when everything else is clearly better`() {
        val front = clean().toMutableMap()
        front[CardCorner.BOTTOM_LEFT] = FlawMap(listOf(mark(0.3, 0.3, 6.5)), 0.0) // corner 5
        val e = GradeEstimator.estimate(SideInput(perfect, front), SideInput(perfect, clean()))
        assertThat(e.categories.values.filterNotNull()).containsExactly(10, 5, 10)
        assertThat(e.likely).isEqualTo(6)
    }

    @Test
    fun `scratch-like marks seen only at some angles count for less, and no back means medium confidence`() {
        val front = clean().toMutableMap()
        front[CardCorner.TOP_LEFT] = FlawMap(listOf(mark(10.0, 0.5, 2.0, MarkKind.ANGLE, w = 4.0, h = 0.5)), 0.0)
        val e = GradeEstimator.estimate(SideInput(perfect, front))
        assertThat(e.edges.single { it.edge == CardEdge.TOP }.grade).isEqualTo(9) // 2.0 mm² × 0.6 = 1.2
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
    fun `a crease line across the border near the corner grades that corner as a light crease`() {
        val front = clean().toMutableMap()
        front[CardCorner.TOP_RIGHT] = FlawMap(listOf(mark(9.7, 0.3, 0.4, MarkKind.CREASE, w = 0.6, h = 2.2, contrast = 63.0)), 0.0)
        val e = GradeEstimator.estimate(SideInput(perfect, front), SideInput(perfect, clean()))
        assertThat(e.corners.single { it.face == CardFace.FRONT && it.corner == CardCorner.TOP_RIGHT }.grade).isEqualTo(6)
        assertThat(e.categories[GradeCategory.EDGES]).isEqualTo(10)
        assertThat(e.likely).isEqualTo(7) // everything else clearly better: one above the weakest
        assertThat(e.reasons.first().text).isEqualTo("Front top right corner: a crease line across the border (10 mm from the corner)")
        // further along the edge, a crease counts for the edge
        val far = clean().toMutableMap()
        far[CardCorner.TOP_RIGHT] = FlawMap(listOf(mark(0.3, 22.0, 0.4, MarkKind.CREASE, w = 2.2, h = 0.6)), 0.0)
        val e2 = GradeEstimator.estimate(SideInput(perfect, far), SideInput(perfect, clean()))
        assertThat(e2.categories[GradeCategory.EDGES]).isEqualTo(6)
        assertThat(e2.categories[GradeCategory.CORNERS]).isEqualTo(10)
    }

    @Test
    fun `reasons say which spot they are about`() {
        val back = clean().toMutableMap()
        back[CardCorner.TOP_RIGHT] = FlawMap(listOf(mark(0.3, 0.3, 1.7)), 0.0)
        val r = GradeEstimator.estimate(SideInput(perfect, clean()), SideInput(perfect, back)).reasons.single()
        assertThat(Triple(r.face, r.corner, r.edge)).isEqualTo(Triple(CardFace.BACK, CardCorner.TOP_RIGHT, null))
    }

    @Test
    fun `flaws added by hand count where they are and give Surface a grade`() {
        val scratch = UserFlaw(CardFace.BACK, FlawType.SCRATCH, FlawSeverity.CLEAR, 46.0, 34.0)
        val e = GradeEstimator.estimate(SideInput(perfect, clean()), SideInput(perfect, clean()), userFlaws = listOf(scratch))
        assertThat(e.categories[GradeCategory.SURFACE]).isEqualTo(6)
        assertThat(e.likely).isEqualTo(7) // one above the weakest: everything else is 10
        assertThat(e.reasons.single().text).isEqualTo("Back surface: clear scratch (added by you)")
        assertThat(e.reasons.single().category).isEqualTo(GradeCategory.SURFACE)

        // a crease at a corner holds that corner, not the surface
        val crease = UserFlaw(CardFace.FRONT, FlawType.CREASE, FlawSeverity.LIGHT, 61.0, 2.0)
        val c = GradeEstimator.estimate(SideInput(perfect, clean()), SideInput(perfect, clean()), userFlaws = listOf(crease))
        assertThat(c.corners.single { it.face == CardFace.FRONT && it.corner == CardCorner.TOP_RIGHT }.grade).isEqualTo(6)
        assertThat(c.categories[GradeCategory.SURFACE]).isNull()
    }

    @Test
    fun `several surface flaws cost a point more than the worst alone`() {
        val flaws = listOf(20.0 to 30.0, 30.0 to 39.0, 17.0 to 52.0).map { (x, y) -> UserFlaw(CardFace.BACK, FlawType.SCRATCH, FlawSeverity.LIGHT, x, y) }
        val e = GradeEstimator.estimate(SideInput(perfect, clean()), SideInput(perfect, clean()), userFlaws = flaws)
        assertThat(e.categories[GradeCategory.SURFACE]).isEqualTo(7)
    }

    @Test
    fun `a mark marked as not a flaw is left out`() {
        val chip = mark(0.3, 0.3, 2.4, contrast = 43.0)
        val back = clean().toMutableMap().apply { put(CardCorner.TOP_RIGHT, FlawMap(listOf(chip), 0.0)) }
        val with = GradeEstimator.estimate(SideInput(perfect, clean()), SideInput(perfect, back))
        assertThat(with.categories[GradeCategory.CORNERS]).isEqualTo(6)
        val without = GradeEstimator.estimate(
            SideInput(perfect, clean()), SideInput(perfect, back),
            dismissed = listOf(DismissedMark.of(CardFace.BACK, CardCorner.TOP_RIGHT, chip)),
        )
        assertThat(without.categories[GradeCategory.CORNERS]).isEqualTo(10)
    }

    @Test
    fun `where a hand-added flaw counts`() {
        fun at(x: Double, y: Double) = UserFlaws.place(UserFlaw(CardFace.FRONT, FlawType.DENT, FlawSeverity.LIGHT, x, y))
        assertThat(at(2.0, 2.0)).isEqualTo(FlawPlace.Corner(CardCorner.TOP_LEFT))
        assertThat(at(61.5, 86.0)).isEqualTo(FlawPlace.Corner(CardCorner.BOTTOM_RIGHT))
        assertThat(at(1.0, 40.0)).isEqualTo(FlawPlace.Edge(CardEdge.LEFT))
        assertThat(at(30.0, 87.0)).isEqualTo(FlawPlace.Edge(CardEdge.BOTTOM))
        assertThat(at(30.0, 40.0)).isEqualTo(FlawPlace.Surface)
        assertThat(UserFlawPicture.toCardMm(80.0 + 315.0, 80.0 + 440.0, 80)).isEqualTo(31.5 to 44.0)
        assertThat(UserFlawPicture.toCardMm(10.0, 10.0, 80)).isNull()
    }

    @Test
    fun `once the surface was checked, Surface is 9 and says why when that's what holds the grade`() {
        val e = GradeEstimator.estimate(SideInput(perfect, clean()), SideInput(perfect, clean()), surfaceChecked = true)
        assertThat(e.categories[GradeCategory.SURFACE]).isEqualTo(9)
        // clean cards still land at 9–10
        assertThat(e.low to e.high).isEqualTo(9 to 10)
        assertThat(e.likely).isEqualTo(9)
        assertThat(e.reasons.single().text).isEqualTo(GradeEstimator.SURFACE_NOTHING_FOUND)

        // when something else is weaker, the surface line isn't one of the reasons
        val off = GradeEstimator.estimate(SideInput(centering(1.5, 3.5, 2.5, 2.5), clean()), SideInput(perfect, clean()), surfaceChecked = true)
        assertThat(off.categories[GradeCategory.CENTERING]).isLessThan(9)
        assertThat(off.reasons.map { it.text }).doesNotContain(GradeEstimator.SURFACE_NOTHING_FOUND)
    }

    @Test
    fun `a possible mark the user confirmed counts like a flaw added by hand`() {
        val dent = UserFlaw(CardFace.FRONT, FlawType.DENT, FlawSeverity.LIGHT, 24.6, 53.3, confirmed = true)
        val e = GradeEstimator.estimate(SideInput(perfect, clean()), SideInput(perfect, clean()), userFlaws = listOf(dent), surfaceChecked = true)
        assertThat(e.categories[GradeCategory.SURFACE]).isEqualTo(7)
        assertThat(e.reasons.first().text).isEqualTo("Front surface: light dent (you confirmed it)")
        assertThat(e.reasons.map { it.text }).doesNotContain(GradeEstimator.SURFACE_NOTHING_FOUND)
    }
}

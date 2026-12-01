package app.slabless.grading

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class ReportContentTest {
    private val front = SideInput(Centering(3.0, 3.0, 3.0, 3.0, 1.0), CardCorner.entries.associateWith { corner ->
        FlawMap(
            when (corner) {
                CardCorner.TOP_LEFT -> listOf(FlawMark(MarkKind.PERSISTENT, 0.3, 0.3, 1.5, 1.5, 2.4, 43.0))
                CardCorner.BOTTOM_RIGHT -> listOf(FlawMark(MarkKind.ANGLE, 1.0, 20.0, 0.3, 4.0, 1.5, 30.0))
                else -> emptyList()
            },
            0.0,
        )
    })

    @Test
    fun `the surface check says how much of each side it covered`() {
        val grid = BooleanArray(100) { it >= 10 } // 10 of 100 cells checked
        assertThat(ReportContent.checkedPercent(grid)).isEqualTo(10)
        assertThat(ReportContent.surfaceCoverage(mapOf(CardFace.FRONT to 10))).isEqualTo(
            "Checked 10% of the front. The rest is busy print or close to the edge, where a scratch can't be told from the " +
                "picture: look over the hatched parts yourself.",
        )
        assertThat(ReportContent.surfaceCoverage(mapOf(CardFace.BACK to 7, CardFace.FRONT to 10), forOthers = true)).isEqualTo(
            "Checked 10% of the front and 7% of the back. The rest is busy print or close to the edge, where a scratch can't be " +
                "told from the picture.",
        )
        assertThat(ReportContent.surfaceCoverage(emptyMap())).isNull()
    }

    @Test
    fun `findings are the flagged corners and edges, worst first`() {
        val e = GradeEstimator.estimate(front)
        val f = ReportContent.findings(e)
        assertThat(f).isNotEmpty()
        assertThat(f.map { it.grade }).isInOrder()
        val corner = f.first { it.edge == null }
        assertThat(corner.title).isEqualTo("Front · top left corner")
        assertThat(corner.description).startsWith("Bright mark")
        assertThat(f.filter { it.edge != null }.all { it.description.startsWith("Scratch-like") }).isTrue()
    }

    @Test
    fun `range and scope note`() {
        val e = GradeEstimator.estimate(front)
        assertThat(ReportContent.range(e)).isEqualTo(if (e.low == e.high) "${e.low}" else "${e.low}–${e.high}")
        assertThat(ReportContent.scopeNote(e)).contains("centering, corners and edges only")
        val withSurface = GradeEstimator.estimate(front, userFlaws = listOf(UserFlaw(CardFace.FRONT, FlawType.DENT, FlawSeverity.LIGHT, 30.0, 40.0)))
        assertThat(ReportContent.scopeNote(withSurface)).isNull()
    }

    @Test
    fun `method says whether close-ups were used`() {
        assertThat(ReportContent.method(detailed = false).joinToString()).contains("quick check")
        assertThat(ReportContent.method(detailed = true).joinToString()).contains("close-up videos")
    }

    @Test
    fun `quick check shows only hand-added corner grades, detailed marks corners it couldn't line up`() {
        val whitening = UserFlaw(CardFace.FRONT, FlawType.WHITENING, FlawSeverity.CLEAR, 1.0, 1.0)
        val quick = GradeEstimator.estimate(SideInput(Centering(3.0, 3.0, 3.0, 3.0, 1.0)), userFlaws = listOf(whitening))
        val q = ReportContent.cornerGrades(CardFace.FRONT, quick.corners, measured = null)
        assertThat(q.grades).containsExactly(CardCorner.TOP_LEFT, 7)
        assertThat(q.missing).isEmpty()

        val oneMeasured = SideInput(Centering(3.0, 3.0, 3.0, 3.0, 1.0), mapOf(CardCorner.BOTTOM_RIGHT to FlawMap(emptyList(), 0.0)))
        val detailed = GradeEstimator.estimate(oneMeasured, userFlaws = listOf(whitening))
        val d = ReportContent.cornerGrades(CardFace.FRONT, detailed.corners, setOf(CardFace.FRONT to CardCorner.BOTTOM_RIGHT))
        assertThat(d.grades[CardCorner.BOTTOM_RIGHT]).isEqualTo(10)
        assertThat(d.grades[CardCorner.TOP_LEFT]).isEqualTo(7)
        assertThat(d.grades.containsKey(CardCorner.TOP_RIGHT)).isTrue()
        assertThat(d.grades[CardCorner.TOP_RIGHT]).isNull()
        assertThat(d.missing).containsExactly(CardCorner.TOP_LEFT, CardCorner.TOP_RIGHT, CardCorner.BOTTOM_LEFT)
    }
}

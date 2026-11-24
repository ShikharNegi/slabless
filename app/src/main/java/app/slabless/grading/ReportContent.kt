package app.slabless.grading

/**
 * One flagged corner or edge, as listed under Findings on the result page and in the shared report.
 * [corner] is the close-up the mark was found in (its coordinates are relative to that corner);
 * [edge] is set when the finding is about an edge rather than the corner itself.
 */
data class ReportFinding(
    val face: CardFace,
    val corner: CardCorner,
    val edge: CardEdge?,
    val grade: Int,
    val category: GradeCategory,
    val mark: FlawMark,
) {
    val title: String get() = "${face.label} · " + (edge?.let { "${it.label.lowercase()} edge" } ?: "${corner.label.lowercase()} corner")

    val description: String
        get() = if (mark.kind == MarkKind.ANGLE) "Scratch-like, seen at some angles" else "Bright mark: whitening, a chip or a scratch"

    val measurements: String
        get() = "%.1f × %.1f mm · %.1f mm² · %s %d".format(mark.widthMm, mark.heightMm, mark.areaMm2, category.label, grade)
}

class CornerLabels(val grades: Map<CardCorner, Int?>, val missing: List<CardCorner>)

/** Wording shared by the result page and the share image/PDF, so they never disagree. */
object ReportContent {
    const val WARNING_TITLE = "Estimate only, not an official grade"
    const val WARNING_TEXT = "Measured from a phone video, so lighting and camera quality affect it. Professional grading can differ."

    fun range(e: GradeEstimate): String = if (e.low == e.high) "${e.low}" else "${e.low}–${e.high}"

    /** Said whenever the card's face wasn't graded (Surface has no grade). */
    fun scopeNote(e: GradeEstimate): String? =
        if (e.categories[GradeCategory.SURFACE] == null) {
            "Based on centering, corners and edges only. The card's face isn't checked automatically yet: " +
                "scratches, dents or creases there would lower this."
        } else {
            null
        }

    /**
     * What to print under each corner picture of [face]. [measured]: corners checked up close (null
     * for a quick check). A quick check shows only grades from flaws added by hand; after a detailed
     * check every corner gets its grade, or null ("–") where the close-up couldn't be lined up,
     * and those are also returned as `missing`.
     */
    fun cornerGrades(face: CardFace, corners: List<CornerGrade>, measured: Set<Pair<CardFace, CardCorner>>?): CornerLabels {
        val graded = corners.filter { it.face == face }.associate { it.corner to it.grade }
        if (measured == null) return CornerLabels(graded, emptyList())
        return CornerLabels(CardCorner.entries.associateWith { graded[it] }, CardCorner.entries.filter { (face to it) !in measured })
    }

    /** Flagged corners and edges from the close-ups, worst first. */
    fun findings(e: GradeEstimate): List<ReportFinding> {
        val out = ArrayList<ReportFinding>()
        for (c in e.corners) {
            val m = c.worst ?: continue
            if (c.grade >= 10) continue
            out += ReportFinding(c.face, c.corner, null, c.grade, GradeCategory.CORNERS, m)
        }
        for (edge in e.edges) {
            val m = edge.worst ?: continue
            if (edge.grade >= 10) continue
            val corner = edge.seenIn ?: continue
            out += ReportFinding(edge.face, corner, edge.edge, edge.grade, GradeCategory.EDGES, m)
        }
        return out.sortedBy { it.grade }
    }

    /** How the estimate was made, in plain words (last page of the PDF). */
    fun method(detailed: Boolean): List<String> = listOfNotNull(
        "Each side was filmed for a few seconds while being tilted. The card was found and flattened in the sharpest frames.",
        "Centering: the border widths were measured in 12 frames and the readings that agree were averaged. " +
            "Front ~55/45 or better counts as 10, ~60/40 as 9; the back is allowed more.",
        if (detailed) {
            "Corners and edges: close-up videos of each quarter were lined up with the card. Marks that stand out in the border " +
                "(whitening, chips, scratches) were measured across frames; marks seen only at some angles count less."
        } else {
            "Corners and edges: this was a quick check without close-ups, so they weren't measured and the range is wider."
        },
        "Surface: the card's face isn't checked automatically yet. Flaws marked by hand are included and labelled \"added by hand\".",
        "The overall range is set mostly by the weakest category, and is wider when confidence is lower.",
    )

    const val DISCLAIMER =
        "This is an estimate made on a phone from a short video. It is not a grade from any grading company and isn't " +
            "endorsed by one. Lighting, camera quality and flaws the app can't see affect it. Made on the device; nothing was uploaded."
}

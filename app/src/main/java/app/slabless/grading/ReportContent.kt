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
            val basis = if (e.categories[GradeCategory.CENTERING] == null) "corners and edges" else "centering, corners and edges"
            "Based on $basis only. The card's face isn't checked automatically yet: " +
                "scratches, dents or creases there would lower this."
        } else {
            null
        }

    /**
     * Said in the estimate when a side's centering was left out because its edges were unclear
     * against the surface ([doubtful]: those sides); null when nothing was left out.
     */
    fun centeringLeftOut(doubtful: List<CardFace>, e: GradeEstimate): String? = when {
        doubtful.isEmpty() -> null
        e.categories[GradeCategory.CENTERING] == null ->
            "Centering isn't included: the card's edges were hard to find against the surface (see Centering)."
        else ->
            "${doubtful.joinToString(" and ") { it.label }} centering isn't included: the card's edges were hard to find " +
                "against the surface there (see Centering)."
    }

    /** Said instead of an estimate when doubtful centering was all there was to go on. */
    const val NO_ESTIMATE_EDGES_UNCLEAR =
        "No estimate yet: the card's edges were hard to find against the surface, so its centering can't be trusted. " +
            "Check the lines under Centering (Adjust lines), or record again on a plain, single-colour surface."

    /** The same, in shared reports (read by others, so no instructions). */
    fun edgesUnclearShort(check: OutlineCheck): String =
        "Not counted: only ${check.agreeing} of ${check.compared} views agreed on where the card's edges are (busy surface)."

    /** Said under a side's centering when the outline check doubted it ([OutlineCheck.unreliable]). */
    fun edgesUnclear(check: OutlineCheck): String =
        "Edges hard to find on this surface: only ${check.agreeing} of ${check.compared} views agreed on where the card's edges are " +
            "(wood grain, stripes or a table edge can look like one), so this centering isn't part of the estimate. " +
            "Check the lines with Adjust lines (that counts as confirming them), or record again on a plain, single-colour surface."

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
            "Frames whose outline disagreed with the others (lined up by the card's print) were left out; when most disagreed, " +
            "that side's centering isn't counted. Front ~55/45 or better counts as 10, ~60/40 as 9; the back is allowed more.",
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

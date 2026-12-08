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
        get() = when (mark.kind) {
            MarkKind.ANGLE -> "Scratch-like, seen at some angles"
            MarkKind.CREASE -> "Crease: a fold line across the border"
            MarkKind.PERSISTENT -> "Bright mark: whitening, a chip or a scratch"
        }

    val measurements: String
        get() = "%.1f × %.1f mm · %.1f mm² · %s %d".format(mark.widthMm, mark.heightMm, mark.areaMm2, category.label, grade)
}

class CornerLabels(val grades: Map<CardCorner, Int?>, val missing: List<CardCorner>)

/** Wording shared by the result page and the share image/PDF, so they never disagree. */
object ReportContent {
    /** Under corner/edge crops of a side whose edges were hard to find: the crops are cut from that outline. */
    const val CROPS_MAY_BE_OFF =
        "The card's edges were hard to find on this side, so these crops may show some of the surface instead of the card. " +
            "Check the lines with Adjust lines under Centering."

    const val WARNING_TITLE = "Estimate only, not an official grade"

    // e-Card layout fronts ([ECardLayout], approved mockup Dec 2026)
    const val ECARD_TITLE = "e-Card layout"
    const val ECARD_TEXT = "This card prints the e-Reader strip in its left and bottom borders, so they're wider by design. " +
        "The ratio allows for that."
    const val ECARD_MEASURE_USUAL = "Measure it as a usual card"
    const val USUAL_TITLE = "Measured as a usual card"
    const val USUAL_TEXT = "The left and bottom borders look like an e-Card layout's, which are wider by design. " +
        "You chose to measure it like any other card."
    const val USUAL_ALLOW = "Allow for the e-Reader strip"
    /** The summary picture's centering line ends with this when the e-Card layout was allowed for. */
    const val ECARD_SUMMARY = "(e-Card layout allowed for)"

    /** The PDF's line under the front's ratio (the borders as measured are listed below it). */
    const val ECARD_REPORT = "e-Card layout: the left and bottom borders hold the e-Reader strip and are wider by design; " +
        "the ratio allows for that."
    const val WARNING_TEXT = "Measured from a phone video, so lighting and camera quality affect it. Professional grading can differ."
    const val WARNING_TEXT_PHOTO = "Measured from a photo, so lighting, angle and camera quality affect it. Professional grading can differ."

    fun range(e: GradeEstimate): String = if (e.low == e.high) "${e.low}" else "${e.low}–${e.high}"

    /** Said whenever the card's face wasn't graded (Surface has no grade). */
    fun scopeNote(e: GradeEstimate): String? =
        if (e.categories[GradeCategory.SURFACE] == null) {
            val basis = if (e.categories[GradeCategory.CENTERING] == null) "corners and edges" else "centering, corners and edges"
            "Based on $basis only. The card's face wasn't checked automatically for this pre-grade: " +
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

    // --- Surface check (result page and shared files) ---

    const val SURFACE_NOT_CHECKED = "Not checked: shiny border, printed frame lines and holo art. They change with the light just like a mark."
    const val SURFACE_DENTS_TITLE = "Shallow dents may not show"
    const val SURFACE_DENTS_TEXT = "A phone video often misses them. Hold the card under a lamp with the light coming from the side and " +
        "look along the surface. Found one? Add it."
    const val SURFACE_SELF_CHECK_TITLE = "Check for dents yourself"
    const val SURFACE_SELF_CHECK_TEXT = "Hold the card under a lamp with the light coming from the side and look along the surface. " +
        "Found one? Add it and it counts towards Surface."
    const val SURFACE_POSSIBLE = "These lines caught the light in several frames. A scratch, dent or crease does that, and so can dust or a fibre, " +
        "so check them on the card."

    /** Where on a side a possible mark is, in words ("bottom left"). */
    fun surfaceWhere(m: SurfaceMark): String {
        val v = when {
            m.yMm < CardGeometry.HEIGHT_MM / 3 -> "top"
            m.yMm < CardGeometry.HEIGHT_MM * 2 / 3 -> "middle"
            else -> "bottom"
        }
        val h = when {
            m.xMm < CardGeometry.WIDTH_MM / 3 -> "left"
            m.xMm < CardGeometry.WIDTH_MM * 2 / 3 -> "centre"
            else -> "right"
        }
        return if (v == "middle" && h == "centre") "centre" else "$v $h"
    }

    /** "Line, about 2 mm" (lengths under 1 mm aren't worth a number). */
    fun surfaceLine(m: SurfaceMark): String = if (m.lengthMm >= 1.0) "Line, about ${Math.round(m.lengthMm)} mm" else "Short line"

    fun surfaceFrames(m: SurfaceMark, framesChecked: Int) = "caught the light in ${m.frames} of $framesChecked frames"

    /** The share of a side the surface check covered, in whole percent, from its 1 mm cells ([SurfaceResult.unchecked]). */
    fun checkedPercent(unchecked: BooleanArray): Int =
        if (unchecked.isEmpty()) 0 else kotlin.math.round(100.0 * unchecked.count { !it } / unchecked.size).toInt()

    /**
     * How much of each side the surface check covered (owner-approved wording, Dec 2026: on a card with busy print it can
     * be ~10%, and a mostly hatched picture read as "not scanned at all"). [forOthers]: a shared file, which has no
     * hatched picture to look over. Null with no side.
     */
    fun surfaceCoverage(percent: Map<CardFace, Int>, forOthers: Boolean = false): String? {
        if (percent.isEmpty()) return null
        val parts = CardFace.entries.mapNotNull { f -> percent[f]?.let { "$it% of the ${f.label.lowercase()}" } }
        val rest = "The rest is busy print or close to the edge, where a scratch can't be told from the picture"
        return "Checked ${parts.joinToString(" and ")}. $rest" + if (forOthers) "." else ": look over the hatched parts yourself."
    }

    /**
     * What the Surface section says under its title: [checked] = the surface check ran; [toCheck]
     * possible marks still unanswered; [grade] the Surface grade (null: none). [forOthers]: worded for
     * a shared file.
     */
    fun surfaceSummary(checked: Boolean, toCheck: Int, confirmed: Int, grade: Int?, forOthers: Boolean = false): String = when {
        !checked && grade == null ->
            "The card's face wasn't checked automatically for this pre-grade, so scratches, dents and creases there aren't part of " +
                "this estimate. If you can see any, add them and the estimate will include them."
        !checked -> "From the flaws ${if (forOthers) "added by hand" else "you added"}. The card's face wasn't checked automatically for this pre-grade."
        toCheck > 0 && !forOthers ->
            "$toCheck possible ${if (toCheck == 1) "mark" else "marks"} to check. Surface counts as ${GradeEstimator.SURFACE_CHECKED} until you check them."
        toCheck > 0 ->
            "$toCheck possible ${if (toCheck == 1) "mark" else "marks"} found in the video weren't checked on the card, so they aren't counted."
        confirmed > 0 || (grade != null && grade < GradeEstimator.SURFACE_CHECKED) ->
            "From the marks ${if (forOthers) "confirmed by hand" else "you confirmed"} and any flaws ${if (forOthers) "added by hand" else "you added"}."
        else -> "Nothing caught the light in the plain parts of the card. That gives ${GradeEstimator.SURFACE_CHECKED}, not 10: a phone video can't rule out shallow dents."
    }

    /** How the estimate was made, in plain words (last page of the PDF). */
    fun method(detailed: Boolean, surfaceChecked: Boolean = false): List<String> = listOfNotNull(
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
        if (surfaceChecked) {
            "Surface: the video's frames were lined up and the print cancelled out; lines that caught the light at the same place in " +
                "several frames were shown as possible marks, counted only once confirmed by hand. Borders, printed lines and holo areas " +
                "aren't checked, and shallow dents can be missed, so with nothing confirmed Surface counts as 9."
        } else {
            "Surface: the card's face wasn't checked automatically. Flaws marked by hand are included and labelled \"added by hand\"."
        },
        "The overall range is set mostly by the weakest category, and is wider when confidence is lower.",
    )

    const val DISCLAIMER =
        "This is an estimate made on a phone from a short video. It is not a grade from any grading company and isn't " +
            "endorsed by one. Lighting, camera quality and flaws the app can't see affect it. Made on the device; nothing was uploaded."
}

package app.slabless.grading

import kotlin.math.max
import kotlin.math.min

/** Which side of the card. (The UI's own CardSide stays in the UI layer.) */
enum class CardFace(val label: String) { FRONT("Front"), BACK("Back") }

enum class GradeCategory(val label: String) { CENTERING("Centering"), CORNERS("Corners"), EDGES("Edges"), SURFACE("Surface") }

enum class Confidence(val label: String) { HIGH("High"), MEDIUM("Medium"), LOW("Low") }

/**
 * What was measured for one side: its centering and, after a detailed check, its corner close-ups.
 * [centeringDoubtful]: the card's edges were unclear against the surface ([OutlineCheck.unreliable]),
 * so this side's centering is left out until the user checks the lines.
 */
data class SideInput(val centering: Centering, val closeUps: Map<CardCorner, FlawMap> = emptyMap(), val centeringDoubtful: Boolean = false)

/** [byUser]: a flaw added by hand that holds this corner lower than what was measured. */
data class CornerGrade(val face: CardFace, val corner: CardCorner, val grade: Int, val worst: FlawMark?, val byUser: UserFlaw? = null)

/** [seenIn]: the corner close-up the worst mark was found in (its coordinates are relative to that corner). */
data class EdgeGrade(val face: CardFace, val edge: CardEdge, val grade: Int, val worst: FlawMark?, val marks: Int, val seenIn: CardCorner? = null, val byUser: UserFlaw? = null)

/** One line of "what's holding it back", worst first, with the spot it's about (if any). */
data class GradeReason(
    val category: GradeCategory,
    val grade: Int,
    val text: String,
    val face: CardFace? = null,
    val corner: CardCorner? = null,
    val edge: CardEdge? = null,
)

data class GradeEstimate(
    /** Whole-number range, e.g. 7..8. */
    val low: Int,
    val high: Int,
    val likely: Int,
    val confidence: Confidence,
    /** Null when the category wasn't checked (e.g. corners in a quick check). */
    val categories: Map<GradeCategory, Int?>,
    val corners: List<CornerGrade>,
    val edges: List<EdgeGrade>,
    val reasons: List<GradeReason>,
)

/**
 * Turns measurements into an estimate on the 1–10 scale used everywhere in the app. Rough,
 * public grading conventions, kept deliberately simple and conservative:
 * - Centering: front ≤55/45 → 10, ≤60/40 → 9, ≤65/35 → 8, ≤70/30 → 7, then a point per 5;
 *   the back is allowed more (≤75/25 → 10, ≤90/10 → 9). The category is the worse side.
 * - Each corner and edge: by its worst mark's severity (area × how strongly it stands out;
 *   marks seen only at some angles count at [ANGLE_WEIGHT]: a light scratch is less than
 *   whitening; a crease line counts as a light crease, 6); specks below [MIN_SEVERITY] cost nothing; an edge with several real marks loses
 *   a point. Thresholds checked on four clean cards and one deliberately damaged card. Corners and Edges are each their worst spot.
 * - Surface: once the surface check ran, 9 (a phone video can't rule out shallow dents, so never a
 *   10), lowered by any flaw the user added there or confirmed among its possible marks; without
 *   the check (older pre-grades) only by such flaws, else left out rather than guessed.
 * - Overall: set by the weakest category; one point higher only when the others are clearly
 *   better. The range is that and one above with close-ups of everything, wider without.
 * The app never says whether a card is worth grading: it shows this and its reasons only.
 */
object GradeEstimator {
    private const val ANGLE_WEIGHT = 0.6
    private const val MIN_SEVERITY = 0.8
    private const val REFERENCE_CONTRAST = 20.0
    private const val MAX_CONTRAST = 40.0
    /**
     * A mark at least this stark and this big costs a point however small (no mark kept on the clean close-ups
     * reached contrast 25; the chips on the worn test card read 70–100).
     */
    private const val CLEAR_CONTRAST = 40.0
    private const val CLEAR_MIN_AREA_MM2 = 0.1
    /** Marks starting within this distance of both edges belong to the corner. */
    private const val CORNER_MM = 4.0
    /**
     * A crease crossing the border this close to the corner is the corner folded over (the fold cuts the
     * corner off), so it counts for the corner rather than the edge.
     */
    private const val CREASE_CORNER_MM = 15.0
    /**
     * A crease line found in the close-ups: severity that grades its spot 6, as a light crease added by
     * hand does ([UserFlaws]). How deep the fold is can't be told from the video, so never lower.
     */
    private const val CREASE_SEVERITY = 5.0
    private const val MAX_UNCHECKED = 0.3
    const val SURFACE_NOTHING_FOUND = "Surface: nothing found, but a phone video can't rule out shallow dents, so it counts as 9"

    /** What Surface is when the surface check ran and nothing was confirmed. */
    const val SURFACE_CHECKED = 9

    /**
     * [userFlaws]: flaws the user added by hand or confirmed among the surface check's possible marks
     * (they count like measured ones, and give Surface a grade); [dismissed]: detected marks the user
     * said aren't flaws (left out); [surfaceChecked]: the surface check ran (Surface gets a grade).
     */
    fun estimate(
        front: SideInput,
        back: SideInput? = null,
        userFlaws: List<UserFlaw> = emptyList(),
        dismissed: List<DismissedMark> = emptyList(),
        surfaceChecked: Boolean = false,
    ): GradeEstimate = requireNotNull(estimateOrNull(front, back, userFlaws, dismissed, surfaceChecked)) { "Nothing measured to estimate from" }

    /**
     * As [estimate], but null when nothing is left to estimate from: a quick check whose only
     * measurement, centering, is doubtful.
     */
    fun estimateOrNull(
        front: SideInput,
        back: SideInput? = null,
        userFlaws: List<UserFlaw> = emptyList(),
        dismissed: List<DismissedMark> = emptyList(),
        surfaceChecked: Boolean = false,
    ): GradeEstimate? {
        val sides = listOfNotNull(CardFace.FRONT to front, back?.let { CardFace.BACK to it })

        // A side whose edges were unclear against the surface may have its borders read from the wrong
        // line, so its centering doesn't count (the result page says why and how to fix it).
        val centeringGrades = sides.filterNot { it.second.centeringDoubtful }.map { (face, s) -> face to centeringGrade(s.centering, face) }
        val centering = centeringGrades.minOfOrNull { it.second }

        val corners = ArrayList<CornerGrade>()
        val edgeMarks = HashMap<Pair<CardFace, CardEdge>, MutableList<Pair<FlawMark, CardCorner>>>()
        for ((face, side) in sides) for ((quarter, map) in side.closeUps) {
            val cornerMarks = ArrayList<FlawMark>()
            for (mark in map.marks) {
                if (dismissed.any { it.matches(face, quarter, mark) }) continue
                val atCorner = if (mark.kind == MarkKind.CREASE) {
                    maxOf(mark.xMm, mark.yMm) < CREASE_CORNER_MM
                } else {
                    mark.xMm < CORNER_MM && mark.yMm < CORNER_MM
                }
                if (atCorner) {
                    cornerMarks += mark
                } else {
                    val edge = if (mark.xMm < mark.yMm) sideEdge(quarter) else topEdge(quarter)
                    edgeMarks.getOrPut(face to edge) { ArrayList() } += mark to quarter
                }
            }
            val worst = cornerMarks.maxByOrNull(::weight)
            corners += CornerGrade(face, quarter, cornerGrade(worst?.let(::weight) ?: 0.0), worst)
        }
        // an edge counts as checked when a close-up of either of its corners was analysed
        val edges = ArrayList<EdgeGrade>()
        for ((face, side) in sides) for (edge in CardEdge.entries) {
            if (side.closeUps.keys.none { sideEdge(it) == edge || topEdge(it) == edge }) continue
            val marks = edgeMarks[face to edge].orEmpty()
            val worst = marks.maxByOrNull { weight(it.first) }
            var grade = edgeGrade(worst?.let { weight(it.first) } ?: 0.0)
            if (marks.count { severity(it.first) >= MIN_SEVERITY } >= 3) grade -= 1
            edges += EdgeGrade(face, edge, grade.coerceIn(1, 10), worst?.first, marks.size, worst?.second)
        }

        // Hand-added flaws hold their spot to their grade (lower of that and what was measured).
        var surface: Int? = if (surfaceChecked) SURFACE_CHECKED else null
        var surfaceCount = 0
        for (f in userFlaws) {
            val g = UserFlaws.grade(f.type, f.severity)
            when (val p = UserFlaws.place(f)) {
                is FlawPlace.Corner -> {
                    val i = corners.indexOfFirst { it.face == f.face && it.corner == p.corner }
                    if (i < 0) corners += CornerGrade(f.face, p.corner, g, null, f)
                    else if (g < corners[i].grade) corners[i] = corners[i].copy(grade = g, byUser = f)
                }
                is FlawPlace.Edge -> {
                    val i = edges.indexOfFirst { it.face == f.face && it.edge == p.edge }
                    if (i < 0) edges += EdgeGrade(f.face, p.edge, g, null, 0, byUser = f)
                    else if (g < edges[i].grade) edges[i] = edges[i].copy(grade = g, byUser = f)
                }
                FlawPlace.Surface -> {
                    surface = min(surface ?: 10, g)
                    surfaceCount++
                }
            }
        }
        if (surface != null && surfaceCount >= 3) surface = max(1, surface - 1)

        val categories = linkedMapOf<GradeCategory, Int?>(
            GradeCategory.CENTERING to centering,
            GradeCategory.CORNERS to corners.minOfOrNull { it.grade },
            GradeCategory.EDGES to edges.minOfOrNull { it.grade },
            GradeCategory.SURFACE to surface,
        )
        val known = categories.values.filterNotNull()
        if (known.isEmpty()) return null
        val weakest = known.min()
        val others = known.average()

        val expected = sides.size * 4 // quarters
        val analysed = sides.sumOf { (_, s) -> s.closeUps.size }
        val wellSeen = sides.sumOf { (_, s) -> s.closeUps.values.count { it.uncheckedFraction <= MAX_UNCHECKED } }
        val confidence = when {
            analysed == 0 -> Confidence.LOW
            back != null && wellSeen == expected && sides.none { it.second.centeringDoubtful } -> Confidence.HIGH
            else -> Confidence.MEDIUM
        }

        val likely: Int
        val low: Int
        val high: Int
        when (confidence) {
            Confidence.LOW -> {
                // Corners and edges unseen up close: centering alone can't promise a top grade.
                likely = min(weakest, 9)
                low = max(1, likely - 2)
                high = likely
            }
            else -> {
                likely = if (others - weakest >= 1.5) min(10, weakest + 1) else weakest
                low = if (likely == 10) 9 else likely
                high = if (likely == 10) 10 else likely + 1
            }
        }
        val reasons = reasons(centeringGrades, sides, corners, edges, analysed == 0, userFlaws).toMutableList()
        // nothing confirmed on the surface, and that's what keeps the grade below 10: say why
        if (surfaceChecked && surfaceCount == 0 && surface == weakest) {
            reasons.add(reasons.indexOfFirst { it.grade > SURFACE_CHECKED }.let { if (it < 0) reasons.size else it }, GradeReason(GradeCategory.SURFACE, SURFACE_CHECKED, SURFACE_NOTHING_FOUND))
        }
        return GradeEstimate(low, high, likely, confidence, categories, corners, edges, reasons)
    }

    fun centeringGrade(c: Centering, face: CardFace): Int {
        val worst = c.worstPercent
        return if (face == CardFace.FRONT) {
            when {
                worst <= 55.5 -> 10
                worst <= 60.5 -> 9
                worst <= 65.5 -> 8
                worst <= 70.5 -> 7
                worst <= 75.5 -> 6
                worst <= 80.5 -> 5
                worst <= 85.5 -> 4
                else -> 3
            }
        } else {
            when {
                worst <= 75.5 -> 10
                worst <= 90.5 -> 9
                else -> 8
            }
        }
    }

    /**
     * By the worst mark's severity ([severity]). Below [MIN_SEVERITY] a mark costs nothing: on
     * clean cards the stock's grain and the cut edge's sheen leave specks up to about that.
     */
    fun cornerGrade(severity: Double) = when {
        severity < MIN_SEVERITY -> 10
        severity < 1.5 -> 9
        severity < 2.5 -> 8
        severity < 4.0 -> 7
        severity < 6.0 -> 6
        severity < 9.0 -> 5
        else -> 4
    }

    fun edgeGrade(severity: Double) = when {
        severity < MIN_SEVERITY -> 10
        severity < 1.5 -> 9
        severity < 2.5 -> 8
        severity < 4.0 -> 7
        severity < 6.0 -> 6
        else -> 5
    }

    /**
     * A mark's area in mm², scaled by how strongly it stands out (contrast 20 = as is, up to 2×
     * for stark marks, less for faint ones; marks saved before contrast was measured count as is),
     * and less for marks seen only at some angles. A small stark spot costs at least a point.
     */
    fun severity(m: FlawMark): Double {
        if (m.kind == MarkKind.CREASE) return CREASE_SEVERITY
        val stands = if (m.contrast <= 0.0) 1.0 else min(m.contrast, MAX_CONTRAST) / REFERENCE_CONTRAST
        val severity = m.areaMm2 * stands * if (m.kind == MarkKind.ANGLE) ANGLE_WEIGHT else 1.0
        // a small but stark spot (a white fleck on a dark border) is plain to see: it costs a point
        return if (m.contrast >= CLEAR_CONTRAST && m.areaMm2 >= CLEAR_MIN_AREA_MM2) max(severity, MIN_SEVERITY) else severity
    }

    private fun weight(m: FlawMark) = severity(m)

    /**
     * Where a close-up mark is on the saved side picture (picture units, [CardGeometry.PX_PER_MM]
     * per mm, [margin] units of table around the card), padded to a square crop of at least
     * [minMm] mm. Close-up marks are in mm from their corner, mirrored into the top-left view.
     */
    fun markInPicture(corner: CardCorner, mark: FlawMark, margin: Int, minMm: Double = 8.0): Pair<UnitRect, UnitRect> {
        val u = CardGeometry.PX_PER_MM
        val left = corner == CardCorner.TOP_LEFT || corner == CardCorner.BOTTOM_LEFT
        val top = corner == CardCorner.TOP_LEFT || corner == CardCorner.TOP_RIGHT
        val x = if (left) mark.xMm else CardGeometry.WIDTH_MM - mark.xMm - mark.widthMm
        val y = if (top) mark.yMm else CardGeometry.HEIGHT_MM - mark.yMm - mark.heightMm
        val spot = UnitRect(margin + x * u, margin + y * u, mark.widthMm * u, mark.heightMm * u)
        val side = max(minMm * u, max(spot.width, spot.height) + 4 * u)
        val maxX = CardGeometry.WIDTH_PX + 2.0 * margin - side
        val maxY = CardGeometry.HEIGHT_PX + 2.0 * margin - side
        val cx = (spot.x + spot.width / 2 - side / 2).coerceIn(0.0, max(0.0, maxX))
        val cy = (spot.y + spot.height / 2 - side / 2).coerceIn(0.0, max(0.0, maxY))
        return spot to UnitRect(cx, cy, side, side)
    }

    /** The edge running down from a quarter's corner (left or right). */
    fun sideEdge(q: CardCorner) = if (q == CardCorner.TOP_LEFT || q == CardCorner.BOTTOM_LEFT) CardEdge.LEFT else CardEdge.RIGHT

    /** The edge running across from a quarter's corner (top or bottom). */
    fun topEdge(q: CardCorner) = if (q == CardCorner.TOP_LEFT || q == CardCorner.TOP_RIGHT) CardEdge.TOP else CardEdge.BOTTOM

    private fun reasons(
        centering: List<Pair<CardFace, Int>>,
        sides: List<Pair<CardFace, SideInput>>,
        corners: List<CornerGrade>,
        edges: List<EdgeGrade>,
        quick: Boolean,
        userFlaws: List<UserFlaw>,
    ): List<GradeReason> {
        val out = ArrayList<GradeReason>()
        for ((face, grade) in centering) {
            if (grade >= 10) continue
            val c = sides.first { it.first == face }.second.centering
            out += GradeReason(
                GradeCategory.CENTERING, grade,
                "${face.label} centering: left/right %s, top/bottom %s".format(ratio(c.leftRightPercent), ratio(c.topBottomPercent)),
                face = face,
            )
        }
        for (f in userFlaws) {
            val g = UserFlaws.grade(f.type, f.severity)
            out += when (val p = UserFlaws.place(f)) {
                is FlawPlace.Corner -> GradeReason(GradeCategory.CORNERS, g, UserFlaws.describe(f), f.face, corner = p.corner)
                is FlawPlace.Edge -> GradeReason(GradeCategory.EDGES, g, UserFlaws.describe(f), f.face, edge = p.edge)
                FlawPlace.Surface -> GradeReason(GradeCategory.SURFACE, g, UserFlaws.describe(f), f.face)
            }
        }
        for (c in corners) {
            if (c.byUser != null) continue // its reason is the hand-added flaw's
            val m = c.worst ?: continue
            if (c.grade >= 10) continue
            out += GradeReason(
                GradeCategory.CORNERS, c.grade,
                "${c.face.label} ${c.corner.label.lowercase()} corner: %s (%s)".format(describe(m), size(m)),
                face = c.face, corner = c.corner,
            )
        }
        for (e in edges) {
            if (e.byUser != null) continue
            val m = e.worst ?: continue
            if (e.grade >= 10) continue
            val more = if (e.marks > 1) ", ${e.marks} marks in all" else ""
            out += GradeReason(
                GradeCategory.EDGES, e.grade,
                "${e.face.label} ${e.edge.label.lowercase()} edge: %s (%s%s)".format(describe(m), size(m), more),
                face = e.face, edge = e.edge,
            )
        }
        out.sortWith(compareBy<GradeReason> { it.grade }.thenBy { it.category.ordinal })
        if (quick) out += GradeReason(GradeCategory.CORNERS, 10, "Corners and edges weren't checked up close: the detailed check narrows the range")
        return out
    }

    /** How big a mark is, for reasons: area, or for a crease where it crosses the border. */
    private fun size(m: FlawMark) =
        if (m.kind == MarkKind.CREASE) "%.0f mm from the corner".format(maxOf(m.xMm, m.yMm)) else "%.1f mm²".format(m.areaMm2)

    private fun describe(m: FlawMark) = when (m.kind) {
        MarkKind.ANGLE -> "a scratch-like mark seen at some angles"
        MarkKind.CREASE -> "a crease line across the border"
        MarkKind.PERSISTENT -> "a bright mark (whitening, a chip or a scratch)"
    }

    private fun ratio(leftPercent: Double): String {
        val a = Math.round(leftPercent).toInt()
        return "$a/${100 - a}"
    }
}

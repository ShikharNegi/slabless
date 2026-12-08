package app.slabless.data.grading

import app.slabless.grading.CardFace
import app.slabless.grading.FlawSeverity
import app.slabless.grading.FlawType
import app.slabless.grading.SurfaceAnswer
import app.slabless.grading.SurfaceMark
import app.slabless.grading.SurfaceResult
import app.slabless.grading.SurfaceVerdict
import app.slabless.grading.UserFlaw
import java.util.Base64
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * What the surface check found on each side, as stored in `pre_grades.surface` (JSON): the possible
 * marks (not grades: a mark counts only once the user confirms it) and which parts weren't checked.
 * Null for pre-grades from before the check, and for sides it couldn't run on.
 */
@Serializable
data class StoredSurface(
    val version: Int = 1,
    val front: StoredSurfaceSide? = null,
    val back: StoredSurfaceSide? = null,
) {
    fun side(face: CardFace): StoredSurfaceSide? = if (face == CardFace.FRONT) front else back

    /** Whether the check ran on at least one side (then Surface gets a grade). */
    val checked: Boolean get() = front != null || back != null

    fun encode(): String = json.encodeToString(serializer(), this)

    companion object {
        private val json = Json { ignoreUnknownKeys = true }

        fun decode(text: String?): StoredSurface? = text?.let { runCatching { json.decodeFromString(serializer(), it) }.getOrNull() }

        fun of(front: SurfaceResult?, back: SurfaceResult?): StoredSurface? =
            if (front == null && back == null) null else StoredSurface(front = front?.let(StoredSurfaceSide::of), back = back?.let(StoredSurfaceSide::of))

        /** File name of the [index]-th crop of a side's [mark]-th possible mark, in the pre-grade's image folder. */
        fun cropName(face: CardFace, mark: Int, index: Int) = "surface-${face.name.lowercase()}-$mark-$index.jpg"
    }
}

@Serializable
data class StoredSurfaceSide(
    /** Frames the check looked at. */
    val frames: Int,
    /** 63 × 88 one-mm cells, row by row, as bits (base64): set = not checked. */
    val unchecked: String,
    val marks: List<StoredSurfaceMark> = emptyList(),
) {
    fun marks(): List<SurfaceMark> = marks.map { it.toMark() }

    fun uncheckedCells(): BooleanArray {
        val bytes = runCatching { Base64.getDecoder().decode(unchecked) }.getOrDefault(ByteArray(0))
        return BooleanArray(SurfaceResult.GRID_W * SurfaceResult.GRID_H) { i -> i / 8 < bytes.size && (bytes[i / 8].toInt() shr (i % 8)) and 1 == 1 }
    }

    /** Share of the card that was checked (0–1). */
    val checkedShare: Double get() = uncheckedCells().let { c -> c.count { !it }.toDouble() / c.size }

    companion object {
        fun of(r: SurfaceResult) = StoredSurfaceSide(r.framesChecked, packBits(r.unchecked), r.marks.mapIndexed { i, m -> StoredSurfaceMark.of(m, r.crops.getOrNull(i)?.size ?: 0) })

        fun packBits(cells: BooleanArray): String {
            val bytes = ByteArray((cells.size + 7) / 8)
            for (i in cells.indices) if (cells[i]) bytes[i / 8] = (bytes[i / 8].toInt() or (1 shl (i % 8))).toByte()
            return Base64.getEncoder().encodeToString(bytes)
        }
    }
}

@Serializable
data class StoredSurfaceMark(
    val x: Double,
    val y: Double,
    val length: Double,
    val angle: Double,
    val score: Double,
    val frames: Int,
    /** Crop pictures saved for it (see [StoredSurface.cropName]). */
    val crops: Int = 0,
) {
    fun toMark() = SurfaceMark(x, y, length, angle, score, frames)

    companion object {
        fun of(m: SurfaceMark, crops: Int) = StoredSurfaceMark(m.xMm, m.yMm, m.lengthMm, m.angleDeg, m.score, m.frames, crops)
    }
}

/** The user's answer about one possible mark, as stored with their other edits. */
@Serializable
data class StoredSurfaceAnswer(
    val face: String,
    val mark: Int,
    val verdict: String,
    val type: String? = null,
    val severity: String? = null,
    /** Answered by the app from a remembered spot ("Seen before"), not by the user. */
    val remembered: Boolean = false,
) {
    fun toAnswer(): SurfaceAnswer? {
        val f = enumValueOrNull<CardFace>(face) ?: return null
        val v = enumValueOrNull<SurfaceVerdict>(verdict) ?: return null
        return SurfaceAnswer(f, mark, v, type?.let { enumValueOrNull<FlawType>(it) }, severity?.let { enumValueOrNull<FlawSeverity>(it) }, remembered)
    }

    companion object {
        fun of(a: SurfaceAnswer) = StoredSurfaceAnswer(a.face.name, a.mark, a.verdict.name, a.type?.name, a.severity?.name, a.remembered)
    }
}

/**
 * Marks the user confirmed as flaws, as flaws placed where the check found them: they're graded like
 * flaws added by hand.
 */
fun confirmedFlaws(surface: StoredSurface?, answers: List<SurfaceAnswer>): List<UserFlaw> {
    if (surface == null) return emptyList()
    return answers.mapNotNull { a ->
        if (a.verdict != SurfaceVerdict.FLAW) return@mapNotNull null
        val mark = surface.side(a.face)?.marks?.getOrNull(a.mark) ?: return@mapNotNull null
        UserFlaw(a.face, a.type ?: FlawType.SCRATCH, a.severity ?: FlawSeverity.LIGHT, mark.x, mark.y, confirmed = true)
    }
}

/**
 * The back's possible marks that fall on a spot the user called Not a flaw on earlier cards: answered for them as
 * "Seen before, not a flaw" ([SurfaceAnswer.remembered]). They can still check one.
 */
fun rememberedAnswers(surface: StoredSurface?, spots: List<app.slabless.grading.RememberedSpot>): List<StoredSurfaceAnswer> {
    val back = surface?.back ?: return emptyList()
    if (spots.isEmpty()) return emptyList()
    return back.marks().mapIndexedNotNull { i, m ->
        app.slabless.grading.RememberedSpots.matching(spots, m)?.let {
            StoredSurfaceAnswer(CardFace.BACK.name, i, SurfaceVerdict.NOT_A_FLAW.name, remembered = true)
        }
    }
}

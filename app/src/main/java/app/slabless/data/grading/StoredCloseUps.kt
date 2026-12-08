package app.slabless.data.grading

import app.slabless.grading.CardCorner
import app.slabless.grading.CardFace
import app.slabless.grading.DismissedMark
import app.slabless.grading.FlawSeverity
import app.slabless.grading.FlawType
import app.slabless.grading.SurfaceAnswer
import app.slabless.grading.UserFlaw
import app.slabless.grading.FlawMap
import app.slabless.grading.FlawMark
import app.slabless.grading.MarkKind
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * The close-up findings of a detailed check as stored in `pre_grades.close_ups` (JSON). Its own
 * small format, separate from the grading classes, so they can change without breaking saved
 * pre-grades: bump [version] and map old versions when that happens. Lengths in mm.
 */
@Serializable
data class StoredCloseUps(val version: Int = 1, val quarters: List<StoredQuarter>) {
    fun toMaps(): Map<Pair<CardFace, CardCorner>, FlawMap> = quarters.mapNotNull { q ->
        val face = enumValueOrNull<CardFace>(q.face) ?: return@mapNotNull null
        val corner = enumValueOrNull<CardCorner>(q.corner) ?: return@mapNotNull null
        (face to corner) to FlawMap(q.marks.mapNotNull { it.toMark() }, q.unchecked)
    }.toMap()

    fun encode(): String = json.encodeToString(serializer(), this)

    companion object {
        private val json = Json { ignoreUnknownKeys = true }

        fun of(maps: Map<Pair<CardFace, CardCorner>, FlawMap>) = StoredCloseUps(
            quarters = maps.entries
                .sortedWith(compareBy({ it.key.first.ordinal }, { it.key.second.ordinal }))
                .map { (key, map) ->
                    StoredQuarter(key.first.name, key.second.name, map.uncheckedFraction, map.marks.map { StoredMark.of(it) })
                },
        )

        /** Null for a missing or unreadable value (a quick check, or a format from a newer app). */
        fun decode(text: String?): StoredCloseUps? = text?.let { runCatching { json.decodeFromString(serializer(), it) }.getOrNull() }
    }
}

@Serializable
data class StoredQuarter(val face: String, val corner: String, val unchecked: Double, val marks: List<StoredMark>)

@Serializable
data class StoredMark(
    val kind: String,
    val x: Double,
    val y: Double,
    val w: Double,
    val h: Double,
    val area: Double,
    /** How strongly it stands out (missing in marks saved before it was measured). */
    val contrast: Double = 0.0,
) {
    fun toMark(): FlawMark? = enumValueOrNull<MarkKind>(kind)?.let { FlawMark(it, x, y, w, h, area, contrast) }

    companion object {
        fun of(m: FlawMark) = StoredMark(m.kind.name, m.xMm.r(), m.yMm.r(), m.widthMm.r(), m.heightMm.r(), m.areaMm2.r(), m.contrast.r())

        /** Hundredths of a mm are plenty and keep the JSON short. */
        private fun Double.r() = Math.round(this * 100) / 100.0
    }
}

internal inline fun <reified T : Enum<T>> enumValueOrNull(name: String): T? = enumValues<T>().firstOrNull { it.name == name }

/**
 * What the user changed by hand on a pre-grade, as stored in `pre_grades.user_edits` (JSON):
 * flaws they added and detected marks they said aren't flaws. Positions in mm.
 */
@Serializable
data class StoredUserEdits(
    val version: Int = 1,
    val added: List<StoredUserFlaw> = emptyList(),
    val dismissed: List<StoredDismissed> = emptyList(),
    /** Answers about the surface check's possible marks (one per mark at most). */
    val surface: List<StoredSurfaceAnswer> = emptyList(),
    /** The user's choice of front layout ([app.slabless.data.db.entity.FrontLayout] name), overriding what was recognised. */
    val layout: String? = null,
) {
    fun flaws(): List<UserFlaw> = added.mapNotNull { it.toFlaw() }
    fun dismissedMarks(): List<DismissedMark> = dismissed.mapNotNull { it.toMark() }
    fun surfaceAnswers(): List<SurfaceAnswer> = surface.mapNotNull { it.toAnswer() }

    fun encode(): String = json.encodeToString(serializer(), this)

    companion object {
        private val json = Json { ignoreUnknownKeys = true }
        val EMPTY = StoredUserEdits()

        fun decode(text: String?): StoredUserEdits = text?.let { runCatching { json.decodeFromString(serializer(), it) }.getOrNull() } ?: EMPTY
    }
}

@Serializable
data class StoredUserFlaw(val face: String, val type: String, val severity: String, val x: Double, val y: Double) {
    fun toFlaw(): UserFlaw? {
        val f = enumValueOrNull<CardFace>(face) ?: return null
        val t = enumValueOrNull<FlawType>(type) ?: return null
        val s = enumValueOrNull<FlawSeverity>(severity) ?: return null
        return UserFlaw(f, t, s, x, y)
    }

    companion object {
        fun of(f: UserFlaw) = StoredUserFlaw(f.face.name, f.type.name, f.severity.name, f.xMm, f.yMm)
    }
}

@Serializable
data class StoredDismissed(val face: String, val corner: String, val x: Double, val y: Double) {
    fun toMark(): DismissedMark? {
        val f = enumValueOrNull<CardFace>(face) ?: return null
        val c = enumValueOrNull<CardCorner>(corner) ?: return null
        return DismissedMark(f, c, x, y)
    }

    companion object {
        fun of(d: DismissedMark) = StoredDismissed(d.face.name, d.corner.name, d.xMm, d.yMm)
    }
}

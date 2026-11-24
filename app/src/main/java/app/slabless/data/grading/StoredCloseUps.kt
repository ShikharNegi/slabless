package app.slabless.data.grading

import app.slabless.grading.CardCorner
import app.slabless.grading.CardFace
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

private inline fun <reified T : Enum<T>> enumValueOrNull(name: String): T? = enumValues<T>().firstOrNull { it.name == name }

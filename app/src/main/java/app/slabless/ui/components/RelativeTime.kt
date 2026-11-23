package app.slabless.ui.components

import java.time.Instant
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/** "today", "yesterday", "3 days ago" — for "price updated …" labels. */
fun formatUpdated(millis: Long, now: Long = System.currentTimeMillis(), zone: ZoneId = ZoneId.systemDefault()): String {
    val then = Instant.ofEpochMilli(millis).atZone(zone).toLocalDate()
    val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
    return when (val days = ChronoUnit.DAYS.between(then, today)) {
        in Long.MIN_VALUE..0L -> "today"
        1L -> "yesterday"
        else -> "$days days ago"
    }
}

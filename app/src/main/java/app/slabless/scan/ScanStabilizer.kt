package app.slabless.scan

/**
 * Camera frames arrive many times a second and OCR on any single one can be wrong.
 * This only reports a collector number once it was read identically in
 * [requiredMatches] consecutive frames that contained one ("5/084" and "05/084" count as the same: a leading zero
 * comes and goes on busy print).
 */
class ScanStabilizer(private val requiredMatches: Int = 3) {
    private var last: CollectorNumber? = null
    private var streak = 0
    private var bestName: String? = null

    /** Feeds one frame's reading; returns a stable reading once confirmed, else null. */
    fun offer(reading: ScanReading): ScanReading? {
        val number = reading.collectorNumber ?: return null
        if (last?.let { same(it, number) } == true) streak++ else { last = number; streak = 1; bestName = null }
        if (!reading.name.isNullOrBlank()) bestName = reading.name
        return if (streak >= requiredMatches) ScanReading(number, bestName) else null
    }

    fun reset() { last = null; streak = 0; bestName = null }

    private fun same(a: CollectorNumber, b: CollectorNumber) =
        a.normalizedNumber == b.normalizedNumber && a.printedTotal == b.printedTotal
}

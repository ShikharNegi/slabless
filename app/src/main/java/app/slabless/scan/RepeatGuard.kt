package app.slabless.scan

/**
 * Stops the card that was just scanned from being scanned again while it's still in view.
 * After [block], frames showing that number are ignored until it has been out of sight for
 * [framesAway] frames in a row (the card was taken away). The same card shown again after
 * that is a second copy. Other numbers are let through straight away.
 */
class RepeatGuard(private val framesAway: Int = 8) {
    private var blocked: CollectorNumber? = null
    private var away = 0

    /** Still waiting for the last card to leave the frame. */
    val blocking: Boolean get() = blocked != null

    fun block(number: CollectorNumber?) {
        blocked = number
        away = 0
    }

    /** Feeds one frame; false while it shows the blocked card. */
    fun allows(reading: ScanReading): Boolean {
        val number = blocked ?: return true
        if (reading.collectorNumber == number) {
            away = 0
            return false
        }
        if (++away >= framesAway) blocked = null
        return true
    }
}

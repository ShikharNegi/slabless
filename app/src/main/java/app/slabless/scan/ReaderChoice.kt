package app.slabless.scan

/**
 * Which text reader a camera frame goes to. ML Kit's Latin reader can't read kana, its Japanese reader reads kana and
 * Latin but is a second model to run. So frames go to the Latin reader as always, with one in [PROBE_EVERY] also tried
 * in Japanese (a "probe": its result is used only if it finds Japanese text); once Japanese text is seen, every frame
 * goes to the Japanese reader until none has been seen for [JAPANESE_HOLD_MS]. English cards lose only the probes.
 */
class ReaderChoice(private val now: () -> Long = System::currentTimeMillis) {
    enum class Reader { LATIN, JAPANESE_PROBE, JAPANESE }

    private var frames = 0L
    private var japaneseUntil = Long.MIN_VALUE

    fun next(): Reader {
        frames++
        return when {
            now() < japaneseUntil -> Reader.JAPANESE
            frames % PROBE_EVERY == 0L -> Reader.JAPANESE_PROBE
            else -> Reader.LATIN
        }
    }

    /** What a frame read; true when it should be used (a probe that found nothing Japanese is dropped). */
    fun read(reader: Reader, japanese: Boolean): Boolean {
        if (japanese) japaneseUntil = now() + JAPANESE_HOLD_MS
        return reader != Reader.JAPANESE_PROBE || japanese
    }

    companion object {
        const val PROBE_EVERY = 8L
        const val JAPANESE_HOLD_MS = 5_000L
    }
}

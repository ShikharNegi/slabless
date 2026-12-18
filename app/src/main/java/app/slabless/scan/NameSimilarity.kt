package app.slabless.scan

import java.text.Normalizer

/** 0..1 similarity between an OCR'd name and a real card name, tolerant of case and accents. */
object NameSimilarity {

    /**
     * Lower case, no accents, letters and digits only. Kana and kanji are kept (Japanese names); the sound marks on
     * kana are dropped like accents, as the reader often misses them. Full-width forms ("Ａ", "０") fold to plain ones.
     */
    fun normalize(s: String): String =
        Normalizer.normalize(Normalizer.normalize(s, Normalizer.Form.NFKC), Normalizer.Form.NFD)
            .replace(Regex("\\p{M}"), "")
            .lowercase()
            .replace(KEPT, "")

    private val KEPT = Regex("[^a-z0-9\\u3041-\\u30FA\\u30FC\\u4E00-\\u9FFF]")

    fun score(a: String, b: String): Double = maxOf(whole(a, b), TwoHalfCards.partialScore(a, b) ?: 0.0)

    private fun whole(a: String, b: String): Double {
        val x = normalize(a)
        val y = normalize(b)
        if (x.isEmpty() || y.isEmpty()) return 0.0
        if (x == y) return 1.0
        // A clean OCR read is often a prefix of the full name ("Professor" vs "Professor's Research").
        if (y.startsWith(x) || x.startsWith(y)) return 0.9 * minOf(x.length, y.length) / maxOf(x.length, y.length) + 0.1
        val distance = levenshtein(x, y)
        return 1.0 - distance.toDouble() / maxOf(x.length, y.length)
    }

    private fun levenshtein(a: String, b: String): Int {
        var prev = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            val cur = IntArray(b.length + 1)
            cur[0] = i
            for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                cur[j] = minOf(prev[j] + 1, cur[j - 1] + 1, prev[j - 1] + cost)
            }
            prev = cur
        }
        return prev[b.length]
    }
}

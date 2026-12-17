package com.madwad.keys

import android.graphics.PointF
import kotlin.math.hypot

/**
 * Turns a finger path across the letter keys into likely words.
 * Each candidate word is drawn as an "ideal" path through its key centers;
 * the closest shapes (weighted by how common the word is) win.
 */
object SwipeDecoder {
    private const val N = 48

    private fun dist(a: PointF, b: PointF) = hypot(a.x - b.x, a.y - b.y)

    private fun pathLen(p: List<PointF>): Float {
        var t = 0f
        for (i in 1 until p.size) t += dist(p[i - 1], p[i])
        return t
    }

    fun resample(pts: List<PointF>, n: Int): List<PointF> {
        if (pts.isEmpty()) return List(n) { PointF() }
        val total = pathLen(pts)
        if (pts.size < 2 || total == 0f) return List(n) { PointF(pts[0].x, pts[0].y) }
        val step = total / (n - 1)
        val out = ArrayList<PointF>(n)
        out.add(PointF(pts[0].x, pts[0].y))
        var acc = 0f
        var prev = PointF(pts[0].x, pts[0].y)
        var i = 1
        while (i < pts.size && out.size < n) {
            val cur = pts[i]
            val d = dist(prev, cur)
            if (d > 0f && acc + d >= step) {
                val t = (step - acc) / d
                val np = PointF(prev.x + t * (cur.x - prev.x), prev.y + t * (cur.y - prev.y))
                out.add(np)
                prev = np
                acc = 0f
            } else {
                acc += d
                prev = cur
                i++
            }
        }
        val last = pts[pts.size - 1]
        while (out.size < n) out.add(PointF(last.x, last.y))
        return out
    }

    private fun nearKeys(p: PointF, keys: Map<Char, PointF>, radius: Float): Set<Char> {
        val near = keys.filter { dist(it.value, p) < radius }.keys
        if (near.isNotEmpty()) return near
        val best = keys.minByOrNull { dist(it.value, p) } ?: return emptySet()
        return setOf(best.key)
    }

    private fun dedupe(letters: String): String {
        val sb = StringBuilder()
        for (c in letters) if (sb.isEmpty() || sb[sb.length - 1] != c) sb.append(c)
        return sb.toString()
    }

    /** Best words first (up to [limit]), all lowercase. */
    fun decode(raw: List<PointF>, keys: Map<Char, PointF>, keyW: Float, dict: Dictionary, limit: Int = 5): List<String> {
        if (raw.size < 2 || keys.isEmpty() || keyW <= 0f) return emptyList()
        val path = resample(raw, N)
        val startKeys = nearKeys(raw.first(), keys, keyW * 1.05f)
        val endKeys = nearKeys(raw.last(), keys, keyW * 1.05f)
        val scored = HashMap<String, Float>()

        fun consider(letters: String, word: String, zipf: Float) {
            if (letters.last() !in endKeys) return
            val d = dedupe(letters)
            if (d.length < 2) return
            // Every letter of the word must lie near the finger's path.
            for (ch in d) {
                val kp = keys[ch] ?: return
                var m = Float.MAX_VALUE
                for (p in path) {
                    val dd = dist(kp, p)
                    if (dd < m) m = dd
                }
                if (m > keyW * 0.85f) return
            }
            val ideal = resample(d.map { keys[it]!! }, N)
            var s = 0f
            for (i in 0 until N) s += dist(path[i], ideal[i])
            s /= (N * keyW)
            val total = s + (7.5f - zipf).coerceAtLeast(0f) * 0.12f
            val prev = scored[word]
            if (prev == null || total < prev) scored[word] = total
        }

        for (c in startKeys) {
            for (w in dict.swipeWords(c)) {
                val boost = if (PhraseMemory.isUserWord(w.word)) 1f else 0f
                consider(w.letters, w.word, w.score / 100f + boost)
            }
            for (u in PhraseMemory.userWordsStarting(c)) {
                if (!dict.contains(u)) consider(u, u, 4.5f)
            }
        }
        return scored.entries.sortedBy { it.value }.take(limit).map { it.key }
    }
}

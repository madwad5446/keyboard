package com.madwad.keys

import android.graphics.PointF
import kotlin.math.abs
import kotlin.math.hypot

/**
 * Turns a finger path across the letter keys into likely words.
 *
 * Each candidate word is drawn as an "ideal" path through its key centers and
 * compared two ways: where the path went (location) and what shape it made
 * (position and size removed), so a swipe that drifts off or misses a key can
 * still match. Common words, your own words and words that usually follow the
 * previous word get a boost.
 */
object SwipeDecoder {
    private const val N = 32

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

    /** Centers the path and scales it to a unit box, so only its shape remains. */
    private fun normalize(p: List<PointF>, minHalf: Float): List<PointF> {
        var cx = 0f
        var cy = 0f
        for (q in p) {
            cx += q.x
            cy += q.y
        }
        cx /= p.size
        cy /= p.size
        var s = minHalf
        for (q in p) {
            s = maxOf(s, abs(q.x - cx), abs(q.y - cy))
        }
        return p.map { PointF((it.x - cx) / s, (it.y - cy) / s) }
    }

    private fun dedupe(letters: String): String {
        val sb = StringBuilder()
        for (c in letters) if (sb.isEmpty() || sb[sb.length - 1] != c) sb.append(c)
        return sb.toString()
    }

    /**
     * Best words first (up to [limit]), all lowercase.
     * [context] maps likely next words (from what you typed before) to a bonus.
     */
    fun decode(
        raw: List<PointF>,
        keys: Map<Char, PointF>,
        keyW: Float,
        dict: Dictionary,
        context: Map<String, Float> = emptyMap(),
        limit: Int = 5
    ): List<String> {
        if (raw.size < 2 || keys.isEmpty() || keyW <= 0f) return emptyList()
        val path = resample(raw, N)
        val nPath = normalize(path, keyW * 0.5f)
        val pathLength = pathLen(raw)
        val start = raw.first()
        val end = raw.last()
        val reach = keyW * 1.6f
        val startKeys = keys.filter { dist(it.value, start) < reach }.keys
        val endKeys = keys.filter { dist(it.value, end) < reach }.keys
        val scored = HashMap<String, Float>()

        fun consider(letters: String, word: String, zipf: Float) {
            if (letters.last() !in endKeys) return
            val d = dedupe(letters)
            if (d.length < 2) return
            val pts = ArrayList<PointF>(d.length)
            for (ch in d) pts.add(keys[ch] ?: return)
            // Rough length check: the word's path should be about as long as the swipe.
            val ratio = (pathLen(pts) + keyW) / (pathLength + keyW)
            if (ratio < 0.4f || ratio > 2.5f) return
            // Middle letters must be near the swipe; allow one clear miss in longer words.
            var misses = 0
            for (i in 1 until pts.size - 1) {
                var m = Float.MAX_VALUE
                for (p in path) {
                    val dd = dist(pts[i], p)
                    if (dd < m) m = dd
                }
                if (m > keyW * 2.2f) return
                if (m > keyW * 1.2f) misses++
            }
            if (misses > (if (d.length >= 4) 1 else 0)) return

            val ideal = resample(pts, N)
            val nIdeal = normalize(ideal, keyW * 0.5f)
            var loc = 0f
            var shape = 0f
            for (i in 0 until N) {
                loc += dist(path[i], ideal[i])
                shape += dist(nPath[i], nIdeal[i])
            }
            loc /= (N * keyW)
            shape /= N
            val ends = (dist(start, pts.first()) + dist(end, pts.last())) / keyW
            val total = loc * 0.7f + shape * 0.8f +
                    (7.5f - zipf).coerceAtLeast(0f) * 0.16f +
                    misses * 0.3f + ends * 0.15f -
                    (context[word] ?: 0f)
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

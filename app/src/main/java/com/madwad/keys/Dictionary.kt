package com.madwad.keys

import android.content.Context

/** English word list with frequency scores (Zipf x 100), used for suggestions and autocorrect. */
class Dictionary(context: Context) {
    private val freq = HashMap<String, Int>(60000)
    private val sorted: Array<String>
    private val noApostrophe = HashMap<String, String>()
    private val nextIndex = HashMap<String, List<String>>()
    private val nextCounts = HashMap<String, HashMap<String, Int>>()
    private val nextTotals = HashMap<String, Int>()
    private val groups = HashMap<String, List<String>>()
    private val leftCounts = HashMap<String, HashMap<String, Int>>()

    init {
        val list = ArrayList<String>(45000)
        context.assets.open("words.txt").bufferedReader().useLines { lines ->
            lines.forEach { line ->
                val sp = line.indexOf(' ')
                if (sp > 0) {
                    val w = line.substring(0, sp)
                    val s = line.substring(sp + 1).trim().toIntOrNull() ?: 0
                    if (!freq.containsKey(w)) {
                        freq[w] = s
                        list.add(w)
                    }
                    if (w.contains('\'')) {
                        val k = w.replace("'", "")
                        if (!noApostrophe.containsKey(k)) noApostrophe[k] = w
                    }
                }
            }
        }
        list.sort()
        sorted = list.toTypedArray()
        try {
            context.assets.open("bigrams.txt").bufferedReader().useLines { lines ->
                lines.forEach { line ->
                    val parts = line.split(' ')
                    if (parts.size > 1) {
                        val m = HashMap<String, Int>()
                        var total = 0
                        val order = ArrayList<String>()
                        for (p in parts.drop(1)) {
                            val w = p.substringBeforeLast(':')
                            val n = p.substringAfterLast(':').toIntOrNull() ?: 0
                            m[w] = n
                            total += n
                            order.add(w)
                        }
                        nextIndex[parts[0]] = order.take(8)
                        nextCounts[parts[0]] = m
                        nextTotals[parts[0]] = total
                    }
                }
            }
        } catch (e: Exception) {
        }
    }

    init {
        try {
            context.assets.open("confusables.txt").bufferedReader().useLines { lines ->
                lines.forEach { line ->
                    if (line.startsWith("#")) {
                        for (g in line.substring(1).split('|')) {
                            val ws = g.split(' ').filter { it.isNotEmpty() }
                            for (w in ws) groups[w] = ws
                        }
                    } else {
                        val parts = line.split(' ')
                        if (parts.size > 1) {
                            val m = HashMap<String, Int>()
                            for (p in parts.drop(1)) m[p.substringBeforeLast(':')] = p.substringAfterLast(':').toIntOrNull() ?: 0
                            leftCounts[parts[0]] = m
                        }
                    }
                }
            }
        } catch (e: Exception) {
        }
    }

    /** How often [b] follows [a] in the built-in English text. */
    fun pairCount(a: String, b: String): Int = leftCounts[b]?.get(a) ?: nextCounts[a]?.get(b) ?: 0

    private fun contextScore(prev: String?, c: String, next: String?): Double {
        val total = (nextTotals[c] ?: 0) + 1.0
        var s = if (prev != null) Math.log(pairCount(prev, c) + 0.1) else Math.log(total)
        if (next != null) s += Math.log(((nextCounts[c]?.get(next) ?: 0) + 0.1) / total)
        return s
    }

    /**
     * If [w] is a real word that is often confused with another (their/there,
     * to/too, then/than...), returns the one that fits between [prev] and [next]
     * much better, or null to leave it alone.
     */
    fun confusableFix(prev: String?, w: String, next: String): String? {
        if (prev != null && w == "of" && prev in setOf("would", "could", "should", "must", "might", "may")) return "have"
        val g = groups[w] ?: return null
        val cur = contextScore(prev, w, next)
        var best = w
        var bestScore = cur
        for (c in g) {
            if (c == w) continue
            val sc = contextScore(prev, c, next)
            if (sc > bestScore) {
                best = c
                bestScore = sc
            }
        }
        if (best == w) return null
        val evidence = (if (prev != null) pairCount(prev, best) else 0) + (nextCounts[best]?.get(next) ?: 0)
        val margin = if (prev != null) 2.0 else 4.0
        return if (bestScore - cur >= margin && evidence >= 3) best else null
    }

    /** Words that commonly follow [prev] in everyday English, most common first. */
    fun commonNext(prev: String): List<String> = nextIndex[prev] ?: emptyList()

    /** A swipe candidate: the letters you swipe through, the word to insert, and its score. */
    class SwipeWord(val letters: String, val word: String, val score: Int)

    private var swipeIndex: Map<Char, List<SwipeWord>>? = null

    /** Words (2+ letters) whose swiped letters start with [c]. "don't" is swiped as "dont". */
    @Synchronized
    fun swipeWords(c: Char): List<SwipeWord> {
        val idx = swipeIndex ?: run {
            val m = HashMap<Char, ArrayList<SwipeWord>>()
            for (w in sorted) {
                val letters = w.replace("'", "")
                if (letters.length < 2 || !letters.all { it in 'a'..'z' }) continue
                m.getOrPut(letters[0]) { ArrayList() }.add(SwipeWord(letters, w, freq[w] ?: 0))
            }
            swipeIndex = m
            m
        }
        return idx[c] ?: emptyList()
    }

    fun contains(word: String): Boolean = freq.containsKey(word.lowercase())

    fun score(word: String): Int = freq[word.lowercase()] ?: 0

    /** Most frequent words that start with [prefix]. */
    fun completions(prefix: String, limit: Int): List<String> {
        val p = prefix.lowercase()
        if (p.isEmpty()) return emptyList()
        val found = java.util.Arrays.binarySearch(sorted, p)
        var i = if (found < 0) -found - 1 else found
        val out = ArrayList<Pair<String, Int>>()
        while (i < sorted.size && sorted[i].startsWith(p)) {
            out.add(sorted[i] to (freq[sorted[i]] ?: 0))
            i++
        }
        return out.sortedByDescending { it.second }.take(limit).map { it.first }
    }

    /** Known words one edit away from [word] with their frequency scores. */
    fun correctionCandidates(word: String, limit: Int): List<Pair<String, Int>> {
        val w = word.lowercase()
        val res = HashMap<String, Int>()
        noApostrophe[w]?.let { res[it] = (freq[it] ?: 0) + 1000 }
        for (e in edits1(w)) {
            if (e == w) continue
            val f = freq[e] ?: continue
            res[e] = maxOf(res[e] ?: 0, f)
        }
        return res.entries.sortedByDescending { it.value }.take(limit).map { it.key to it.value }
    }

    /** Known words one edit away from [word], best first. */
    fun corrections(word: String, limit: Int): List<String> {
        val w = word.lowercase()
        val res = HashMap<String, Int>()
        noApostrophe[w]?.let { res[it] = (freq[it] ?: 0) + 1000 }
        for (e in edits1(w)) {
            if (e == w) continue
            val f = freq[e] ?: continue
            res[e] = maxOf(res[e] ?: 0, f)
        }
        return res.entries.sortedByDescending { it.value }.take(limit).map { it.key }
    }

    private fun edits1(w: String): Set<String> {
        val letters = "abcdefghijklmnopqrstuvwxyz"
        val out = HashSet<String>()
        for (i in 0..w.length) {
            val a = w.substring(0, i)
            val b = w.substring(i)
            if (b.isNotEmpty()) out.add(a + b.substring(1))
            if (b.length > 1) out.add(a + b[1] + b[0] + b.substring(2))
            for (ch in letters) {
                if (b.isNotEmpty()) out.add(a + ch + b.substring(1))
                out.add(a + ch + b)
            }
        }
        return out
    }
}

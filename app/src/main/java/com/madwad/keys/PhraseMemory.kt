package com.madwad.keys

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Learns the sentences, words and word pairs you type, on this phone only.
 * Nothing here ever leaves the device.
 */
object PhraseMemory {
    private class Entry(var text: String, var count: Int)

    private val phrases = HashMap<String, Entry>()
    private val pinned = ArrayList<String>()
    /** Words and phrases you removed from suggestions (lowercase); never suggested again. */
    private val blocked = HashSet<String>()

    /** How many times you must have used a word or phrase before it is suggested. */
    const val MIN_USES = 3
    private val bigrams = HashMap<String, HashMap<String, Int>>()
    private val words = HashMap<String, Int>()
    private var file: File? = null
    private var dirty = false
    private val tokenRe = Regex("[a-z']+")
    private val spaces = Regex("\\s+")
    private val longNumber = Regex("\\d{4,}")

    @Synchronized
    fun init(ctx: Context) {
        if (file != null) return
        val f = File(ctx.applicationContext.filesDir, "memory.json")
        file = f
        if (!f.exists()) return
        try {
            val o = JSONObject(f.readText())
            o.optJSONArray("pinned")?.let { a -> for (i in 0 until a.length()) pinned.add(a.getString(i)) }
            o.optJSONArray("blocked")?.let { a -> for (i in 0 until a.length()) blocked.add(a.getString(i)) }
            o.optJSONObject("phrases")?.let { p ->
                p.keys().forEach { k ->
                    val e = p.getJSONArray(k)
                    phrases[k] = Entry(e.getString(0), e.getInt(1))
                }
            }
            o.optJSONObject("words")?.let { w -> w.keys().forEach { k -> words[k] = w.getInt(k) } }
            o.optJSONObject("bigrams")?.let { b ->
                b.keys().forEach { k ->
                    val inner = b.getJSONObject(k)
                    val m = HashMap<String, Int>()
                    inner.keys().forEach { k2 -> m[k2] = inner.getInt(k2) }
                    bigrams[k] = m
                }
            }
        } catch (e: Exception) {
            // Corrupt file: start fresh rather than crash the keyboard.
        }
    }

    @Synchronized
    fun save() {
        if (!dirty) return
        val f = file ?: return
        try {
            val o = JSONObject()
            o.put("pinned", JSONArray(pinned))
            o.put("blocked", JSONArray(blocked.toList()))
            val p = JSONObject()
            phrases.forEach { (k, e) -> p.put(k, JSONArray().put(e.text).put(e.count)) }
            o.put("phrases", p)
            val w = JSONObject()
            words.forEach { (k, v) -> w.put(k, v) }
            o.put("words", w)
            val b = JSONObject()
            bigrams.forEach { (k, m) ->
                val inner = JSONObject()
                m.forEach { (k2, v) -> inner.put(k2, v) }
                b.put(k, inner)
            }
            o.put("bigrams", b)
            val tmp = File(f.path + ".tmp")
            tmp.writeText(o.toString())
            tmp.renameTo(f)
            dirty = false
        } catch (e: Exception) {
        }
    }

    private fun norm(s: String) = s.trim().replace(spaces, " ")
    private fun key(s: String) = norm(s).lowercase()

    @Synchronized
    fun learnSentence(raw: String) {
        val s = norm(raw)
        if (s.isEmpty()) return
        val wc = s.split(' ').size
        if (wc in 2..20 && s.length <= 160 && !longNumber.containsMatchIn(s) && !s.contains("http")) {
            val k = key(s)
            if (k in blocked) return
            val e = phrases[k]
            if (e == null) phrases[k] = Entry(s, 1) else {
                e.count++
                e.text = s
            }
        }
        trim()
        dirty = true
    }

    private fun trim() {
        if (phrases.size > 600) {
            phrases.entries.sortedBy { it.value.count }.take(phrases.size - 500).forEach { phrases.remove(it.key) }
        }
        if (words.size > 6000) {
            words.entries.sortedBy { it.value }.take(words.size - 5000).forEach { words.remove(it.key) }
        }
        if (bigrams.size > 12000) {
            bigrams.entries.sortedBy { it.value.values.sum() }.take(bigrams.size - 10000).forEach { bigrams.remove(it.key) }
        }
    }

    /**
     * Records a finished word [w] and what came before it: [p1] is the previous
     * word ("^" at the start of a sentence), [p2] the one before that.
     */
    @Synchronized
    fun learnWord(p2: String?, p1: String?, w: String) {
        if (w.isEmpty()) return
        words[w] = (words[w] ?: 0) + 1
        if (p1 != null) {
            val m = bigrams.getOrPut(p1) { HashMap() }
            m[w] = (m[w] ?: 0) + 1
            if (p2 != null) {
                val m3 = bigrams.getOrPut("$p2 $p1") { HashMap() }
                m3[w] = (m3[w] ?: 0) + 1
            }
        }
        trim()
        dirty = true
    }

    @Synchronized
    fun addUserWord(w: String) {
        words[w] = maxOf(words[w] ?: 0, 2)
        dirty = true
    }

    @Synchronized
    fun isUserWord(w: String) = (words[w] ?: 0) >= 2

    @Synchronized
    fun userCompletions(prefix: String, n: Int): List<String> =
        words.entries.filter {
            it.value >= MIN_USES && it.key.length > prefix.length && it.key.startsWith(prefix) && it.key !in blocked
        }
            .sortedByDescending { it.value }.take(n).map { it.key }

    /** Your own words (typed at least twice) starting with [c], for swipe matching. */
    @Synchronized
    fun userWordsStarting(c: Char): List<String> =
        words.entries.filter { it.value >= 2 && it.key.length >= 2 && it.key[0] == c && it.key.all { ch -> ch in 'a'..'z' } }
            .map { it.key }

    /** What you usually type after [p2] [p1]: two-word context first, then one-word. */
    @Synchronized
    fun nextWords(p2: String?, p1: String, n: Int): List<String> {
        val out = LinkedHashSet<String>()
        if (p2 != null) {
            bigrams["$p2 $p1"]?.entries?.filter { it.value >= MIN_USES }?.sortedByDescending { it.value }
                ?.forEach { out.add(it.key) }
        }
        bigrams[p1]?.entries?.filter { it.value >= MIN_USES }?.sortedByDescending { it.value }
            ?.forEach { out.add(it.key) }
        return out.filter { it !in blocked }.take(n)
    }

    @Synchronized
    fun isBlocked(t: String) = key(t) in blocked

    /** Removes a word or phrase from suggestions for good (it stays out even if typed again). */
    @Synchronized
    fun block(t: String) {
        val k = key(t)
        if (k.isEmpty()) return
        blocked.add(k)
        phrases.remove(k)
        pinned.removeAll { key(it) == k }
        if (!k.contains(' ')) {
            words.remove(k)
            for (m in bigrams.values) m.remove(k)
        }
        dirty = true
    }

    /** Pinned phrases first, then phrases used at least [MIN_USES] times, most used first. */
    @Synchronized
    fun snippets(n: Int): List<String> {
        val out = ArrayList<String>(pinned)
        val pinnedKeys = pinned.map { key(it) }.toSet()
        phrases.values.filter { it.count >= MIN_USES && key(it.text) !in pinnedKeys && key(it.text) !in blocked }
            .sortedByDescending { it.count }
            .take(maxOf(0, n - out.size))
            .forEach { out.add(it.text) }
        return out
    }

    @Synchronized
    fun learned(): List<Pair<String, Int>> = phrases.values.sortedByDescending { it.count }.map { it.text to it.count }

    @Synchronized
    fun pinnedList(): List<String> = ArrayList(pinned)

    @Synchronized
    fun isPinned(t: String) = pinned.any { key(it) == key(t) }

    @Synchronized
    fun pin(t: String) {
        val s = norm(t)
        if (s.isNotEmpty() && !isPinned(s)) {
            pinned.add(s)
            dirty = true
        }
    }

    @Synchronized
    fun unpin(t: String) {
        pinned.removeAll { key(it) == key(t) }
        dirty = true
    }

    @Synchronized
    fun forget(t: String) {
        phrases.remove(key(t))
        unpin(t)
        dirty = true
    }

    @Synchronized
    fun clearLearned() {
        phrases.clear()
        words.clear()
        bigrams.clear()
        dirty = true
    }

    @Synchronized
    fun bump(t: String) {
        phrases[key(t)]?.let {
            it.count++
            dirty = true
        }
    }

    /** If what you've typed so far matches the start of a known phrase, returns the rest of it. */
    @Synchronized
    fun completion(soFar: String): Pair<String, String>? {
        val lk = soFar.trimStart().lowercase().replace(spaces, " ")
        if (lk.length < 3) return null
        var best: String? = null
        var bestScore = -1
        for (p in pinned) {
            if (p.length > lk.length && p.lowercase().startsWith(lk)) {
                best = p
                bestScore = Int.MAX_VALUE
                break
            }
        }
        if (best == null) {
            for (e in phrases.values) {
                if (e.count >= MIN_USES && key(e.text) !in blocked && e.count > bestScore && e.text.length > lk.length && e.text.lowercase().startsWith(lk)) {
                    best = e.text
                    bestScore = e.count
                }
            }
        }
        return best?.let { it to it.substring(lk.length) }
    }
}

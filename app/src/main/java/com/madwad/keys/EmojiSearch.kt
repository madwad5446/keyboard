package com.madwad.keys

import android.content.Context

/** Finds emoji by name and keywords ("happy", "thumbs", "baseball"...), all on the phone. */
object EmojiSearch {
    private class Entry(val emoji: String, val nameWords: List<String>, val tags: List<String>)

    private var entries: List<Entry>? = null

    @Synchronized
    private fun load(ctx: Context): List<Entry> {
        entries?.let { return it }
        val list = ArrayList<Entry>(2000)
        try {
            ctx.assets.open("emoji.txt").bufferedReader().useLines { lines ->
                lines.forEach { line ->
                    val p = line.split('\t')
                    if (p.size >= 3) {
                        list.add(Entry(p[0], p[1].split(' ').filter { it.isNotEmpty() }, p[2].split(' ').filter { it.isNotEmpty() }))
                    }
                }
            }
        } catch (e: Exception) {
        }
        entries = list
        return list
    }

    /** Emoji matching every word of [query], best matches first. */
    fun search(ctx: Context, query: String, limit: Int = 60): List<String> {
        val words = query.lowercase().split(' ').map { it.trim() }.filter { it.isNotEmpty() }
        if (words.isEmpty()) return emptyList()
        val scored = ArrayList<Pair<String, Int>>()
        for ((i, e) in load(ctx).withIndex()) {
            var total = 0
            var ok = true
            for (w in words) {
                val s = when {
                    e.nameWords.any { it == w } -> 6
                    e.nameWords.any { it.startsWith(w) } -> 4
                    e.tags.any { it == w } -> 3
                    e.tags.any { it.startsWith(w) } -> 2
                    else -> 0
                }
                if (s == 0) {
                    ok = false
                    break
                }
                total += s
            }
            // Earlier entries are the more familiar emoji, so they win ties.
            if (ok) scored.add(e.emoji to (total * 10000 - i))
        }
        return scored.sortedByDescending { it.second }.take(limit).map { it.first }
    }
}

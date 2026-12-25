package com.madwad.keys

import android.content.Context
import org.json.JSONArray

data class Theme(
    val name: String,
    val bg: Int,
    val key: Int,
    val mod: Int,
    val text: Int,
    val sub: Int,
    val accent: Int
)

private fun c(v: Long): Int = v.toInt()

val THEMES = listOf(
    Theme("Midnight", c(0xFF15171C), c(0xFF2A2E37), c(0xFF1F232A), c(0xFFF2F4F8), c(0xFF9AA3B2), c(0xFF4F8CFF)),
    Theme("Light", c(0xFFE4E7EC), c(0xFFFFFFFF), c(0xFFCFD4DC), c(0xFF1A1C20), c(0xFF6B7280), c(0xFF2563EB)),
    Theme("AMOLED Black", c(0xFF000000), c(0xFF171717), c(0xFF0D0D0D), c(0xFFFFFFFF), c(0xFF8A8A8A), c(0xFF22C55E)),
    Theme("Brewers", c(0xFF0A2351), c(0xFF163A78), c(0xFF0F2C60), c(0xFFFFFFFF), c(0xFFB6C2DC), c(0xFFFFC52F)),
    Theme("Forest", c(0xFF14201A), c(0xFF223428), c(0xFF1A2920), c(0xFFE8F1EA), c(0xFF9DB5A5), c(0xFF6BCB77)),
    Theme("Sand", c(0xFFEDE5D8), c(0xFFFBF7F0), c(0xFFDDD1BE), c(0xFF2B2620), c(0xFF7A6F60), c(0xFFC2410C))
)

/** 0 means "use the theme's own accent". */
val ACCENTS = listOf(
    0, c(0xFF4F8CFF), c(0xFFFFC52F), c(0xFF22C55E), c(0xFFEF4444),
    c(0xFFA855F7), c(0xFFF97316), c(0xFF14B8A6), c(0xFFEC4899)
)

class Prefs(ctx: Context) {
    private val sp = ctx.applicationContext.getSharedPreferences("keys", Context.MODE_PRIVATE)

    private fun b(k: String, d: Boolean) = sp.getBoolean(k, d)
    private fun setB(k: String, v: Boolean) = sp.edit().putBoolean(k, v).apply()

    var themeIndex: Int
        get() = sp.getInt("theme", 0)
        set(v) { sp.edit().putInt("theme", v).apply() }
    var accent: Int
        get() = sp.getInt("accent", 0)
        set(v) { sp.edit().putInt("accent", v).apply() }
    var keyHeight: Int
        get() = sp.getInt("keyHeight", 50)
        set(v) { sp.edit().putInt("keyHeight", v).apply() }
    var oneHand: String
        get() = sp.getString("oneHand", "off") ?: "off"
        set(v) { sp.edit().putString("oneHand", v).apply() }

    var suggestions: Boolean
        get() = b("suggestions", true)
        set(v) = setB("suggestions", v)
    var autocorrect: Boolean
        get() = b("autocorrect", true)
        set(v) = setB("autocorrect", v)
    var vibrate: Boolean
        get() = b("vibrate", true)
        set(v) = setB("vibrate", v)
    var sound: Boolean
        get() = b("sound", false)
        set(v) = setB("sound", v)
    var snippetRow: Boolean
        get() = b("snippetRow", true)
        set(v) = setB("snippetRow", v)
    var swipe: Boolean
        get() = b("swipe", true)
        set(v) = setB("swipe", v)
    var learn: Boolean
        get() = b("learn", true)
        set(v) = setB("learn", v)

    /** GIF library: "klipy" (default) or "giphy", and your free key for it. */
    var gifProvider: String
        get() = sp.getString("gifProvider", "klipy") ?: "klipy"
        set(v) { sp.edit().putString("gifProvider", v).apply() }
    var gifKey: String
        get() = sp.getString("gifKey", "") ?: ""
        set(v) { sp.edit().putString("gifKey", v.trim()).apply() }

    /** A random ID for this phone that the GIF service asks for (not linked to you). */
    fun customerId(): String {
        sp.getString("customerId", null)?.let { return it }
        val id = java.util.UUID.randomUUID().toString()
        sp.edit().putString("customerId", id).apply()
        return id
    }

    fun theme(): Theme = THEMES[themeIndex.coerceIn(0, THEMES.size - 1)]
    fun accentColor(): Int = if (accent != 0) accent else theme().accent

    fun list(key: String): MutableList<String> {
        val a = try { JSONArray(sp.getString(key, "[]") ?: "[]") } catch (e: Exception) { JSONArray() }
        return MutableList(a.length()) { a.optString(it) }
    }

    fun saveList(key: String, l: List<String>) {
        sp.edit().putString(key, JSONArray(l).toString()).apply()
    }

    /** Saved signatures (pre-written text to insert). Starts with Paul's defaults. */
    fun signatures(): MutableList<String> {
        if (!sp.contains("signatures")) {
            saveList(
                "signatures", listOf(
                    "Paul Mader",
                    "812 S Park Ave\nNeenah, WI 54956",
                    "paul.mader@gmail.com",
                    "Ambar Mader"
                )
            )
        }
        // One-time additions to an existing list (runs once per added signature).
        if (!sp.getBoolean("sigAdded_paypal", false)) {
            sp.edit().putBoolean("sigAdded_paypal", true).apply()
            val l = list("signatures")
            val paypal = "Paypal is madwad5446@hotmail.com"
            if (paypal !in l) {
                l.add(paypal)
                saveList("signatures", l)
            }
        }
        return list("signatures")
    }

    fun addSignature(t: String) {
        val text = t.trim()
        if (text.isEmpty()) return
        val l = signatures()
        l.remove(text)
        l.add(text)
        saveList("signatures", l)
    }

    fun removeSignature(t: String) {
        val l = signatures()
        l.remove(t)
        saveList("signatures", l)
    }

    fun addClip(t: String) {
        val l = list("clips")
        l.remove(t)
        l.add(0, t)
        saveList("clips", l.take(25))
    }

    fun addRecentEmoji(e: String) {
        val l = list("recentEmoji")
        l.remove(e)
        l.add(0, e)
        saveList("recentEmoji", l.take(32))
    }
}

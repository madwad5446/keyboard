package com.madwad.keys

import android.content.Context
import android.graphics.Color
import android.widget.ImageView
import android.os.Build
import android.graphics.drawable.AnimatedImageDrawable
import android.graphics.PointF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.SystemClock
import android.os.Looper
import android.text.TextUtils
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.PopupWindow
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import kotlin.math.hypot

enum class Kind { CHAR, SHIFT, DEL, ENTER, SPACE, SYM, SYM2, ABC, EMOJI, ACT, NUM }
enum class Mode { LETTERS, SYM, SYM2, EMOJI, NUMPAD, CLIP, CURSOR, SIGS, GIF }

class K(
    val label: String,
    val code: String = label,
    val weight: Float = 1f,
    val kind: Kind = Kind.CHAR,
    val alts: List<String> = emptyList(),
    val mod: Boolean = false,
    val repeat: Boolean = false
)

private val ALTS: Map<String, List<String>> = mapOf(
    "a" to listOf("à", "á", "â", "ä", "ã", "å", "æ"),
    "c" to listOf("ç", "©"),
    "d" to listOf("ð"),
    "e" to listOf("è", "é", "ê", "ë", "€"),
    "i" to listOf("ì", "í", "î", "ï"),
    "l" to listOf("£"),
    "n" to listOf("ñ"),
    "o" to listOf("ò", "ó", "ô", "ö", "õ", "ø", "œ"),
    "r" to listOf("®"),
    "s" to listOf("ß", "$", "§"),
    "t" to listOf("™"),
    "u" to listOf("ù", "ú", "û", "ü"),
    "y" to listOf("ý", "ÿ", "¥"),
    "1" to listOf("!", "¹", "½", "¼"),
    "2" to listOf("@", "²"),
    "3" to listOf("#", "³", "¾"),
    "4" to listOf("$", "¢"),
    "5" to listOf("%", "‰"),
    "6" to listOf("^"),
    "7" to listOf("&"),
    "8" to listOf("*", "•"),
    "9" to listOf("(", "["),
    "0" to listOf(")", "]", "°"),
    "." to listOf("?", "!", ",", "'", "\"", ":", ";", "-", "…"),
    "," to listOf("'", "\"", ";", ":", "-", "!", "?"),
    "-" to listOf("–", "—", "_", "·"),
    "+" to listOf("=", "±"),
    "*" to listOf("/", "#", "="),
    "$" to listOf("€", "£", "¥", "¢", "₹"),
    "?" to listOf("¿"),
    "!" to listOf("¡"),
    "'" to listOf("‘", "’", "`"),
    "\"" to listOf("“", "”", "«", "»"),
    "@" to listOf("#", "&", "_"),
    "%" to listOf("‰"),
    "=" to listOf("≠", "≈", "÷", "×"),
    "°" to listOf("©", "®", "™", "✓", "§", "¶", "•"),
    "€" to listOf("¢"),
    "<" to listOf("«", "≤"),
    ">" to listOf("»", "≥"),
    "&" to listOf("§"),
    "_" to listOf("…"),
    ".com" to listOf(".net", ".org", ".edu", ".gov", ".io", ".co")
)

// Symbol pages: a full row of 10, then 7 between the page key and ⌫ (Gboard-style).
private val SYM1 = listOf(
    listOf("@", "#", "$", "_", "&", "-", "+", "(", ")", "/"),
    listOf("*", "\"", "'", ":", ";", "!", "?")
)
private val SYM2 = listOf(
    listOf("~", "`", "|", "%", "=", "^", "\\", "<", ">", "°"),
    listOf("£", "€", "¥", "{", "}", "[", "]")
)

private val EMOJI_CATS: List<Pair<String, String>> = listOf(
    "😀" to "😀 😃 😄 😁 😆 😅 😂 🤣 🙂 🙃 😉 😊 😇 🥰 😍 🤩 😘 😗 😚 😋 😛 😜 🤪 😝 🤑 🤗 🤭 🤫 🤔 🤐 🤨 😐 😑 😶 😏 😒 🙄 😬 😌 😔 😪 🤤 😴 😷 🤒 🤕 🤢 🤮 🥵 🥶 🥴 😵 🤯 🤠 🥳 😎 🤓 🧐 😕 😟 🙁 😮 😯 😲 😳 🥺 😦 😧 😨 😰 😥 😢 😭 😱 😖 😣 😞 😓 😩 😫 🥱 😤 😡 😠 🤬 😈 💀 💩 🤡 👻 👽 🤖",
    "👍" to "👍 👎 👌 🤌 🤏 ✌️ 🤞 🤟 🤘 🤙 👈 👉 👆 👇 ☝️ ✋ 🤚 🖐️ 🖖 👋 👏 🙌 👐 🤲 🤝 🙏 ✍️ 💪 🦾 👀 🧠 👂 👃 👅 👄 🫶 🙋 🙆 🙅 🤷 🤦 🙇 💁 🏃 🚶 💃 🕺",
    "❤️" to "❤️ 🧡 💛 💚 💙 💜 🖤 🤍 🤎 💔 ❣️ 💕 💞 💓 💗 💖 💘 💝 💟 ✨ ⭐ 🌟 💫 🔥 💯 ✅ ❌ ⚠️ ❗ ❓ 💤 💢 💥 💦 🎉 🎊",
    "🐶" to "🐶 🐱 🐭 🐹 🐰 🦊 🐻 🐼 🐨 🐯 🦁 🐮 🐷 🐸 🐵 🙈 🙉 🙊 🐔 🐧 🐦 🦆 🦅 🦉 🐺 🐴 🦄 🐝 🦋 🐌 🐞 🐢 🐍 🐙 🐠 🐟 🐬 🐳 🦈 🐊 🦒 🐘 🐕 🐈 🌲 🌳 🌵 🌷 🌹 🌻 🌼 🍁 🍂 🌈 ☀️ ⛅ 🌧️ ⛈️ ❄️ ☃️ 🌙",
    "🍔" to "☕ 🍺 🍻 🍷 🥃 🍸 🍹 🥤 🧃 🍔 🍟 🌭 🍕 🌮 🌯 🥪 🥓 🥩 🍗 🍖 🧀 🥚 🍳 🥞 🧇 🥯 🍞 🥨 🥗 🍝 🍜 🍣 🍱 🍤 🍙 🍦 🍩 🍪 🎂 🍰 🧁 🍫 🍬 🍿 🍎 🍌 🍉 🍇 🍓 🍒 🍑 🥑 🌽 🥕 🌶️",
    "⚾" to "⚾ 🥎 🏀 🏈 ⚽ 🏐 🎾 🏒 🏑 ⛳ 🏌️ 🎣 🏹 🎳 🏆 🥇 🥈 🥉 🏅 🎟️ 🎫 🎸 🎹 🥁 🎤 🎧 🎵 🎶 🎮 🕹️ 🎲 🧩 🎯 🎬 🎨 🏕️ 🏖️ 🚗 🚙 🛻 🚚 ✈️ 🚀 🏠 🏢 🏟️",
    "💼" to "💼 📈 📉 📊 📅 📆 🗓️ 📌 📍 📎 🖇️ ✏️ 🖊️ 📝 📁 📂 🗂️ 📋 📧 📨 📩 📞 ☎️ 📱 💻 🖥️ ⌨️ 🖱️ 🖨️ 💾 💿 🔒 🔓 🔑 🛡️ ⚙️ 🔧 🔨 🛠️ 💡 🔋 🔌 📡 💰 💵 💳 🧾 ⏰ ⏳ ⌛ 🎁 📦 🧠",
    "🔣" to "➡️ ⬅️ ⬆️ ⬇️ ↗️ ↘️ ↙️ ↖️ ↔️ ↕️ 🔄 🔁 ▶️ ⏸️ ⏹️ ⏺️ ⏭️ ⏮️ ➕ ➖ ✖️ ➗ 🟰 ♾️ ‼️ ⁉️ 〰️ 💲 ©️ ®️ ™️ 🔴 🟠 🟡 🟢 🔵 🟣 ⚫ ⚪ 🟥 🟧 🟨 🟩 🟦 🟪 ⬛ ⬜ 🔺 🔻 🔸 🔹 🆗 🆕 🆒 🆓 🆙"
)

class KeyboardUi(private val s: KeysService) {
    private val ctx: Context = s
    private val density = ctx.resources.displayMetrics.density
    private fun dp(v: Float): Int = (v * density + 0.5f).toInt()
    private fun dp(v: Int): Int = dp(v.toFloat())

    private var theme: Theme = s.prefs.theme()
    private var accent: Int = s.prefs.accentColor()

    val root = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
    private val strip = LinearLayout(ctx)
    private val stripContent = LinearLayout(ctx)
    private var micBtn: TextView? = null
    private val snippetScroll = HorizontalScrollView(ctx)
    private val snippetRow = LinearLayout(ctx)
    private val body = LinearLayout(ctx)
    private val keyArea = SwipeLayout(ctx, this)

    var mode = Mode.LETTERS
    var showTools = false
    private var suggestions: List<Sugg> = emptyList()
    private var voiceText = ""
    private val letterKeys = ArrayList<Pair<TextView, K>>()
    private var shiftView: TextView? = null
    private var shiftBg: GradientDrawable? = null
    private var emojiCat = 1
    private val handler = Handler(Looper.getMainLooper())

    private var popup: PopupWindow? = null
    private var popupCells: List<TextView> = emptyList()
    private var popupAlts: List<String> = emptyList()
    private var popupSel = 0
    private var popupScreenX = 0
    private var popupCellW = 1

    private val match = ViewGroup.LayoutParams.MATCH_PARENT
    private val wrap = ViewGroup.LayoutParams.WRAP_CONTENT

    private val kh: Int get() = dp(s.prefs.keyHeight)
    private val gap: Int get() = dp(3)
    private val numRowH: Int get() = (kh * 0.8f).toInt()
    private val totalH: Int get() = numRowH + 4 * kh + 10 * gap

    private fun lp(w: Int, h: Int, weight: Float = 0f) = LinearLayout.LayoutParams(w, h, weight)

    private fun rounded(color: Int, radius: Int) = GradientDrawable().apply {
        cornerRadius = radius.toFloat()
        setColor(color)
    }

    private fun blend(a: Int, b: Int, t: Float): Int = Color.rgb(
        (Color.red(a) * (1 - t) + Color.red(b) * t).toInt(),
        (Color.green(a) * (1 - t) + Color.green(b) * t).toInt(),
        (Color.blue(a) * (1 - t) + Color.blue(b) * t).toInt()
    )

    private fun onColor(c: Int): Int = if (Color.luminance(c) > 0.55f) Color.BLACK else Color.WHITE

    // ---------- build ----------

    fun build() {
        theme = s.prefs.theme()
        accent = s.prefs.accentColor()
        dismissPopup()
        root.removeAllViews()
        root.setBackgroundColor(theme.bg)
        root.setPadding(0, dp(2), 0, dp(6))

        if (s.searchTarget != null) {
            buildSearchHeader()
        } else if (s.prefs.snippetRow) {
            snippetScroll.removeAllViews()
            snippetScroll.isHorizontalScrollBarEnabled = false
            snippetRow.orientation = LinearLayout.HORIZONTAL
            snippetRow.gravity = Gravity.CENTER_VERTICAL
            snippetRow.setPadding(dp(4), 0, dp(4), 0)
            snippetScroll.addView(snippetRow, FrameLayout.LayoutParams(wrap, match))
            root.addView(snippetScroll, lp(match, dp(38)))
            refreshSnippets()
        }

        // Suggestions and next-word predictions sit directly above the number row.
        if (s.searchTarget == null) {
            buildStrip()
            root.addView(strip, lp(match, dp(42)))
        }

        body.removeAllViews()
        body.orientation = LinearLayout.HORIZONTAL
        val oh = s.prefs.oneHand
        if (oh == "right") body.addView(sidePanel(), lp(0, match, 0.16f))
        body.addView(keyArea, lp(0, wrap, if (oh == "off") 1f else 0.84f))
        if (oh == "left") body.addView(sidePanel(), lp(0, match, 0.16f))
        root.addView(body, lp(match, wrap))

        renderKeys()
    }

    private fun iconBtn(label: String, size: Float, onClick: () -> Unit): TextView = TextView(ctx).apply {
        text = label
        textSize = size
        gravity = Gravity.CENTER
        setTextColor(theme.sub)
        setOnClickListener { onClick() }
    }

    private fun sidePanel(): View {
        val p = LinearLayout(ctx)
        p.orientation = LinearLayout.VERTICAL
        p.gravity = Gravity.CENTER
        p.addView(iconBtn("✍", 24f) {
            s.feedback(null)
            switchMode(Mode.SIGS)
        }, lp(match, dp(64)))
        p.addView(iconBtn("GIF", 15f) {
            s.feedback(null)
            switchMode(Mode.GIF)
        }.apply { setTypeface(null, Typeface.BOLD) }, lp(match, dp(64)))
        p.addView(iconBtn("⇆", 24f) {
            s.feedback(null)
            s.prefs.oneHand = if (s.prefs.oneHand == "left") "right" else "left"
            build()
        }, lp(match, dp(64)))
        p.addView(iconBtn("⤢", 24f) {
            s.feedback(null)
            s.prefs.oneHand = "off"
            build()
        }, lp(match, dp(64)))
        return p
    }

    // ---------- top strip ----------

    private fun buildStrip() {
        strip.removeAllViews()
        strip.orientation = LinearLayout.HORIZONTAL
        strip.gravity = Gravity.CENTER_VERTICAL
        strip.addView(iconBtn("▦", 18f) {
            s.feedback(null)
            showTools = !showTools
            renderStripContent()
        }, lp(dp(44), match))
        stripContent.orientation = LinearLayout.HORIZONTAL
        stripContent.gravity = Gravity.CENTER_VERTICAL
        strip.addView(stripContent, lp(0, match, 1f))
        // Always-there paste button: tap to paste, long-press for clipboard history.
        strip.addView(iconBtn("📋", 18f) {
            s.feedback(null)
            s.pasteClipboard()
        }.apply {
            contentDescription = "Paste"
            setOnLongClickListener {
                s.feedback(null)
                s.captureClip()
                switchMode(Mode.CLIP)
                true
            }
        }, lp(dp(44), match))
        val mic = iconBtn("🎤", 18f) {
            s.feedback(null)
            s.toggleVoice()
        }
        micBtn = mic
        strip.addView(mic, lp(dp(44), match))
        renderStripContent()
    }

    fun renderStripContent() {
        stripContent.removeAllViews()
        micBtn?.text = if (s.listening) "⏹" else "🎤"
        if (s.listening) {
            stripContent.addView(TextView(ctx).apply {
                text = if (voiceText.isEmpty()) "Listening…" else voiceText
                setTextColor(accent)
                textSize = 15f
                gravity = Gravity.CENTER
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.START
            }, lp(0, match, 1f))
            return
        }
        val bar = actionBar
        if (bar != null) {
            renderActionBar(bar.first, bar.second)
            return
        }
        if (showTools || suggestions.isEmpty()) tools() else suggestionViews()
    }

    /** A question with buttons shown in the suggestion bar (e.g. "Remove "word"?"). */
    private var actionBar: Pair<String, List<Pair<String, () -> Unit>>>? = null

    private fun showActionBar(question: String, actions: List<Pair<String, () -> Unit>>) {
        actionBar = question to (actions + ("Cancel" to {}))
        renderStripContent()
    }

    private fun renderActionBar(question: String, actions: List<Pair<String, () -> Unit>>) {
        stripContent.addView(TextView(ctx).apply {
            text = question
            setTextColor(theme.text)
            textSize = 14f
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), 0, dp(4), 0)
        }, lp(0, match, 1f))
        for ((label, act) in actions) {
            stripContent.addView(TextView(ctx).apply {
                text = label
                setTextColor(if (label == "Cancel") theme.sub else accent)
                textSize = 14f
                setTypeface(null, Typeface.BOLD)
                gravity = Gravity.CENTER
                setPadding(dp(10), 0, dp(10), 0)
                setOnClickListener {
                    s.feedback(null)
                    actionBar = null
                    act()
                    renderStripContent()
                }
            }, lp(wrap, match))
        }
    }

    private fun short(t: String) = t.replace('\n', ' ').let { if (it.length > 22) it.take(21) + "…" else it }

    private fun tools() {
        val items: List<Pair<String, () -> Unit>> = listOf(
            "😊" to { switchMode(Mode.EMOJI) },
            "✍" to { switchMode(Mode.SIGS) },
            "📋" to { s.captureClip(); switchMode(Mode.CLIP) },
            "✎" to { switchMode(Mode.CURSOR) },
            "123" to { switchMode(Mode.NUMPAD) },
            "✋" to {
                s.prefs.oneHand = if (s.prefs.oneHand == "off") "right" else "off"
                build()
            },
            "🌐" to { s.showImePicker() },
            "⚙" to { s.openSettings(false) }
        )
        val shown = if (s.prefs.oneHand == "off") {
            items.toMutableList().apply { add(2, "GIF" to { switchMode(Mode.GIF) }) }
        } else items
        for ((label, act) in shown) {
            stripContent.addView(iconBtn(label, if (label == "123" || label == "GIF") 14f else 19f) {
                s.feedback(null)
                act()
            }, lp(0, match, 1f))
        }
    }

    private fun suggestionViews() {
        suggestions.forEachIndexed { i, sg ->
            if (i > 0) {
                stripContent.addView(View(ctx).apply { setBackgroundColor(blend(theme.bg, theme.sub, 0.35f)) }, lp(dp(1), dp(20)))
            }
            val tv = TextView(ctx).apply {
                text = sg.label
                gravity = Gravity.CENTER
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                textSize = if (sg.type == ST.PHRASE) 14f else 16f
                setTextColor(if (sg.type == ST.PHRASE) accent else theme.text)
                if (sg.bold) setTypeface(null, Typeface.BOLD)
                setPadding(dp(6), 0, dp(6), 0)
                setOnClickListener {
                    s.feedback(null)
                    s.pickSuggestion(sg)
                }
                if (sg.type == ST.WORD || sg.type == ST.NEXT || sg.type == ST.PHRASE || sg.type == ST.SWIPE) {
                    setOnLongClickListener {
                        s.feedback(null)
                        val item = if (sg.type == ST.PHRASE) sg.full else sg.text
                        showActionBar("Remove \"${short(item)}\"?", listOf("Remove" to { s.removeSuggestion(item) }))
                        true
                    }
                }
            }
            stripContent.addView(tv, lp(0, match, if (sg.type == ST.PHRASE) 2f else 1f))
        }
    }

    fun setSuggestions(list: List<Sugg>) {
        suggestions = list
        if (list.isNotEmpty()) showTools = false
        renderStripContent()
    }

    fun setVoiceText(t: String) {
        voiceText = t
        renderStripContent()
    }

    // ---------- phrase row ----------

    fun refreshSnippets() {
        if (!s.prefs.snippetRow) return
        snippetRow.removeAllViews()
        val list = PhraseMemory.snippets(24)
        if (list.isEmpty()) {
            snippetRow.addView(TextView(ctx).apply {
                text = "Phrases you use often will show up here"
                setTextColor(theme.sub)
                textSize = 13f
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(8), 0, dp(8), 0)
            }, lp(wrap, match))
            return
        }
        for (p in list) {
            val pinned = PhraseMemory.isPinned(p)
            val chip = TextView(ctx).apply {
                text = (if (pinned) "📌 " else "") + p
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                maxWidth = dp(240)
                textSize = 14f
                setTextColor(theme.text)
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(12), 0, dp(12), 0)
                background = rounded(theme.key, dp(15))
                setOnClickListener {
                    s.feedback(null)
                    s.insertSnippet(p)
                }
                setOnLongClickListener {
                    s.feedback(null)
                    showActionBar(
                        "\"${short(p)}\"", listOf(
                            (if (pinned) "Unpin" else "Pin") to {
                                if (pinned) PhraseMemory.unpin(p) else PhraseMemory.pin(p)
                                PhraseMemory.save()
                                refreshSnippets()
                            },
                            "Remove" to { s.removeSuggestion(p) }
                        )
                    )
                    true
                }
            }
            val params = lp(wrap, dp(30))
            params.setMargins(dp(3), dp(4), dp(3), dp(4))
            snippetRow.addView(chip, params)
        }
    }

    // ---------- swipe typing ----------

    fun swipeActive(): Boolean = mode == Mode.LETTERS && s.prefs.swipe && s.swipeAllowed && s.searchTarget == null

    fun popupShowing(): Boolean = popup != null

    private fun avgKeyWidth(): Float =
        if (letterKeys.isEmpty()) 1f else letterKeys.map { it.first.width }.average().toFloat()

    fun swipeThreshold(): Float = avgKeyWidth() * 0.45f

    fun trailColor(): Int = Color.argb(170, Color.red(accent), Color.green(accent), Color.blue(accent))

    private fun keyCenter(tv: View): PointF {
        val row = tv.parent as View
        return PointF(row.left + tv.left + tv.width / 2f, row.top + tv.top + tv.height / 2f)
    }

    fun isOnLetter(x: Float, y: Float): Boolean {
        // Directly on a non-letter key (shift, delete, number row...): not a swipe start.
        for (i in 0 until keyArea.childCount) {
            val row = keyArea.getChildAt(i) as? ViewGroup ?: continue
            for (j in 0 until row.childCount) {
                val v = row.getChildAt(j)
                if (v !is TextView || letterKeys.any { it.first === v }) continue
                val l = row.left + v.left
                val t = row.top + v.top
                if (x >= l && x <= l + v.width && y >= t && y <= t + v.height) return false
            }
        }
        // Otherwise, close enough to a letter (including the gaps between keys) counts.
        return letterKeys.any { (tv, _) ->
            val row = tv.parent as View
            val l = row.left + tv.left - gap * 2
            val t = row.top + tv.top - gap * 2
            x >= l && x <= l + tv.width + gap * 4 && y >= t && y <= t + tv.height + gap * 4
        }
    }

    fun tapNearestLetter(x: Float, y: Float) {
        val p = PointF(x, y)
        val nearest = letterKeys.minByOrNull { (tv, _) ->
            val c = keyCenter(tv)
            hypot(c.x - p.x, c.y - p.y)
        } ?: return
        s.feedback(nearest.second)
        s.onKey(nearest.second)
    }

    fun onSwipe(path: List<PointF>) {
        if (path.size < 3) return
        val keys = HashMap<Char, PointF>()
        for ((tv, k) in letterKeys) keys[k.code[0].lowercaseChar()] = keyCenter(tv)
        s.onSwipe(path, keys, avgKeyWidth())
    }

    // ---------- key area ----------

    fun switchMode(m: Mode) {
        mode = m
        showTools = false
        renderKeys()
        renderStripContent()
        if (m == Mode.LETTERS) s.scheduleRefresh()
    }

    fun renderKeys() {
        dismissPopup()
        keyArea.removeAllViews()
        letterKeys.clear()
        shiftView = null
        shiftBg = null
        when (mode) {
            Mode.LETTERS -> letters()
            Mode.SYM -> symbols(SYM1, Kind.SYM2, "=\\<")
            Mode.SYM2 -> symbols(SYM2, Kind.SYM, "?123")
            Mode.EMOJI -> emoji()
            Mode.NUMPAD -> numpad()
            Mode.CLIP -> clip()
            Mode.SIGS -> signatures()
            Mode.GIF -> gifPanel()
            Mode.CURSOR -> cursor()
        }
    }

    private fun ch(c: String, w: Float = 1f) = K(c, c, w, Kind.CHAR, ALTS[c] ?: emptyList())

    private fun addRow(keys: List<K>, h: Int, indent: Float = 0f) {
        val r = LinearLayout(ctx)
        r.orientation = LinearLayout.HORIZONTAL
        r.setPadding(dp(2), 0, dp(2), 0)
        if (indent > 0) r.addView(View(ctx), lp(0, h, indent))
        for (k in keys) {
            val params = lp(0, h, k.weight)
            params.setMargins(gap, gap, gap, gap)
            r.addView(keyView(k, h), params)
        }
        if (indent > 0) r.addView(View(ctx), lp(0, h, indent))
        keyArea.addView(r, lp(match, wrap))
    }

    private fun letters() {
        addRow("1234567890".map { ch(it.toString()) }, numRowH)
        addRow("qwertyuiop".map { ch(it.toString()) }, kh)
        addRow("asdfghjkl".map { ch(it.toString()) }, kh, 0.5f)
        addRow(
            listOf(K("⇧", "", 1.5f, Kind.SHIFT, mod = true)) +
                    "zxcvbnm".map { ch(it.toString()) } +
                    K("⌫", "", 1.5f, Kind.DEL, mod = true), kh
        )
        bottomRow(Kind.SYM, "?123")
    }

    private fun bottomRow(modeKind: Kind, modeLabel: String) {
        val quick = when (s.field) {
            Field.EMAIL -> ch("@")
            Field.URL -> ch(".com")
            else -> ch(",")
        }
        addRow(
            listOf(
                K(modeLabel, "", 1.4f, modeKind, mod = true),
                quick,
                K("😊", "", 1f, Kind.EMOJI, mod = true),
                K("space", " ", 4f, Kind.SPACE),
                ch("."),
                K(s.enterLabel(), "", 1.5f, Kind.ENTER)
            ), kh
        )
    }

    private fun symbols(rows: List<List<String>>, other: Kind, otherLabel: String) {
        // Three rows under the number row instead of four: make them taller so the
        // keyboard keeps the same height as the letter layout.
        val h = (4 * (kh + 2 * gap)) / 3 - 2 * gap
        addRow("1234567890".map { ch(it.toString()) }, numRowH)
        addRow(rows[0].map { ch(it) }, h)
        addRow(
            listOf(K(otherLabel, "", 1.5f, other, mod = true)) + rows[1].map { ch(it) } +
                    K("⌫", "", 1.5f, Kind.DEL, mod = true), h
        )
        addRow(
            listOf(
                K("ABC", "", 1.4f, Kind.ABC, mod = true),
                ch(","),
                K("12\n34", "", 1f, Kind.NUM),
                K("space", " ", 4f, Kind.SPACE),
                K(".", ".", 1f, Kind.CHAR, ALTS["."] ?: emptyList(), mod = true),
                K(s.enterLabel(), "", 1.5f, Kind.ENTER)
            ), h
        )
    }

    private fun numpad() {
        val h = totalH / 4 - 2 * gap
        fun m(c: String) = K(c, c, 1f, Kind.CHAR, ALTS[c] ?: emptyList(), mod = true)
        addRow(listOf(ch("1"), ch("2"), ch("3"), m("-"), m("(")), h)
        addRow(listOf(ch("4"), ch("5"), ch("6"), m("+"), m(")")), h)
        addRow(listOf(ch("7"), ch("8"), ch("9"), m("*"), K("⌫", "", 1f, Kind.DEL, mod = true)), h)
        addRow(
            listOf(
                K("ABC", "", 1f, Kind.ABC, mod = true), m(","), ch("0"),
                K(".", ".", 1f, Kind.CHAR, listOf(" ", "#", "/"), mod = true),
                K(s.enterLabel(), "", 1f, Kind.ENTER)
            ), h
        )
    }

    private fun panelBottom() {
        addRow(
            listOf(
                K("ABC", "", 1.5f, Kind.ABC, mod = true),
                K("space", " ", 5f, Kind.SPACE),
                K("⌫", "", 1.5f, Kind.DEL, mod = true)
            ), kh
        )
    }

    private fun hint(t: String) = TextView(ctx).apply {
        text = t
        setTextColor(theme.sub)
        textSize = 14f
        gravity = Gravity.CENTER
        setPadding(dp(16), dp(24), dp(16), dp(24))
    }

    private fun emoji() {
        val tabs = LinearLayout(ctx)
        tabs.orientation = LinearLayout.HORIZONTAL
        fun tabBtn(label: String, size: Float, act: () -> Unit) = tabs.addView(TextView(ctx).apply {
            text = label
            textSize = size
            gravity = Gravity.CENTER
            setTextColor(accent)
            setTypeface(null, Typeface.BOLD)
            setOnClickListener {
                s.feedback(null)
                act()
            }
        }, lp(0, match, 1f))
        tabBtn("🔍", 17f) { s.startSearch(SearchTarget.EMOJI) }
        tabBtn("GIF", 13f) { switchMode(Mode.GIF) }
        val icons = listOf("🕘") + EMOJI_CATS.map { it.first }
        icons.forEachIndexed { i, icon ->
            tabs.addView(TextView(ctx).apply {
                text = icon
                textSize = 18f
                gravity = Gravity.CENTER
                if (i == emojiCat) background = rounded(theme.key, dp(8))
                setOnClickListener {
                    s.feedback(null)
                    emojiCat = i
                    renderKeys()
                }
            }, lp(0, match, 1f))
        }
        keyArea.addView(tabs, lp(match, numRowH + 2 * gap))

        val list = if (emojiCat == 0) s.prefs.list("recentEmoji")
        else EMOJI_CATS[emojiCat - 1].second.split(" ").filter { it.isNotBlank() }
        val scroll = ScrollView(ctx)
        val grid = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        if (list.isEmpty()) grid.addView(hint("Emoji you use will show up here."))
        list.chunked(8).forEach { chunk ->
            val r = LinearLayout(ctx)
            r.orientation = LinearLayout.HORIZONTAL
            chunk.forEach { e ->
                r.addView(TextView(ctx).apply {
                    text = e
                    textSize = 26f
                    gravity = Gravity.CENTER
                    setOnClickListener {
                        s.feedback(null)
                        s.commitEmoji(e)
                    }
                }, lp(0, dp(48), 1f))
            }
            repeat(8 - chunk.size) { r.addView(View(ctx), lp(0, dp(48), 1f)) }
            grid.addView(r, lp(match, wrap))
        }
        scroll.addView(grid)
        keyArea.addView(scroll, lp(match, 3 * (kh + 2 * gap)))
        panelBottom()
    }

    // ---------- search bar (emoji and GIF) ----------

    private var queryView: TextView? = null
    private val emojiResults = LinearLayout(ctx)

    private fun buildSearchHeader() {
        val target = s.searchTarget ?: return
        // Results row: live emoji matches, or a hint for GIFs.
        if (target == SearchTarget.EMOJI) {
            val sc = HorizontalScrollView(ctx)
            sc.isHorizontalScrollBarEnabled = false
            (emojiResults.parent as? ViewGroup)?.removeView(emojiResults)
            emojiResults.orientation = LinearLayout.HORIZONTAL
            emojiResults.gravity = Gravity.CENTER_VERTICAL
            sc.addView(emojiResults, FrameLayout.LayoutParams(wrap, match))
            root.addView(sc, lp(match, dp(46)))
        } else {
            root.addView(TextView(ctx).apply {
                text = "Type what you're looking for, then tap 🔍"
                setTextColor(theme.sub)
                textSize = 13f
                gravity = Gravity.CENTER
            }, lp(match, dp(46)))
        }
        val bar = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = rounded(theme.key, dp(20))
            setPadding(dp(14), 0, dp(4), 0)
        }
        bar.addView(TextView(ctx).apply {
            text = "🔍"
            textSize = 15f
        })
        val q = TextView(ctx).apply {
            textSize = 16f
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.START
            setPadding(dp(8), 0, dp(8), 0)
        }
        queryView = q
        bar.addView(q, lp(0, wrap, 1f))
        bar.addView(iconBtn("✕", 18f) {
            s.feedback(null)
            s.endSearch(false)
        }, lp(dp(44), match))
        val params = lp(match, dp(40))
        params.setMargins(dp(8), dp(1), dp(8), dp(1))
        root.addView(bar, params)
        onSearchChanged()
    }

    /** Refreshes the search bar text and live emoji results as you type. */
    fun onSearchChanged() {
        val target = s.searchTarget ?: return
        val query = s.searchQuery.toString()
        queryView?.let {
            if (query.isEmpty()) {
                it.text = if (target == SearchTarget.EMOJI) "Search emoji" else "Search ${gifBrand()}"
                it.setTextColor(theme.sub)
            } else {
                it.text = query + "▏"
                it.setTextColor(theme.text)
            }
        }
        if (target == SearchTarget.EMOJI) {
            emojiResults.removeAllViews()
            val found = EmojiSearch.search(ctx, query)
            if (query.isNotBlank() && found.isEmpty()) {
                emojiResults.addView(TextView(ctx).apply {
                    text = "No emoji found"
                    setTextColor(theme.sub)
                    textSize = 13f
                    setPadding(dp(12), 0, dp(12), 0)
                }, lp(wrap, match))
            }
            for (e in found) {
                emojiResults.addView(TextView(ctx).apply {
                    text = e
                    textSize = 26f
                    gravity = Gravity.CENTER
                    setOnClickListener {
                        s.feedback(null)
                        s.commitEmoji(e)
                    }
                }, lp(dp(48), match))
            }
        }
    }

    // ---------- GIF panel ----------

    private var gifQuery = ""
    private var gifResults: List<Gif> = emptyList()
    private var gifPage = 1
    private var gifHasMore = false
    private var gifLoading = false
    private var gifLoaded = false
    private var gifError: String? = null

    private fun gifBrand() = if (s.prefs.gifProvider == "giphy") "GIPHY" else "KLIPY"

    fun setGifQuery(q: String) {
        gifQuery = q
        gifResults = emptyList()
        gifLoaded = false
        loadGifs(reset = true)
    }

    private fun loadGifs(reset: Boolean) {
        if (gifLoading) return
        gifLoading = true
        gifError = null
        val page = if (reset) 1 else gifPage + 1
        GifClient.search(s.prefs, gifQuery, page) { res ->
            gifLoading = false
            gifLoaded = true
            if (res.error != null) {
                gifError = res.error
            } else {
                gifResults = if (reset) res.gifs else gifResults + res.gifs
                gifPage = page
                gifHasMore = res.hasMore
            }
            if (mode == Mode.GIF && s.searchTarget == null) renderKeys()
        }
    }

    private fun gifPanel() {
        val header = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), dp(4), dp(4), dp(4))
        }
        header.addView(TextView(ctx).apply {
            text = "🔍  " + (if (gifQuery.isEmpty()) "Search ${gifBrand()}" else gifQuery)
            setTextColor(if (gifQuery.isEmpty()) theme.sub else theme.text)
            textSize = 15f
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14), 0, dp(14), 0)
            background = rounded(theme.key, dp(18))
            setOnClickListener {
                s.feedback(null)
                s.startSearch(SearchTarget.GIF)
            }
        }, lp(0, match, 1f))
        if (gifQuery.isNotEmpty()) {
            header.addView(iconBtn("✕", 16f) {
                s.feedback(null)
                setGifQuery("")
            }, lp(dp(40), match))
        }
        header.addView(iconBtn("😊", 18f) {
            s.feedback(null)
            switchMode(Mode.EMOJI)
        }, lp(dp(44), match))
        keyArea.addView(header, lp(match, numRowH + 2 * gap))

        val scroll = ScrollView(ctx)
        val col = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(4), 0, dp(4), 0)
        }
        when {
            s.prefs.gifKey.isBlank() -> {
                col.addView(hint("GIFs need a free ${gifBrand()} key. Open Mader Keys settings, go to GIFs, and paste your key."))
                col.addView(TextView(ctx).apply {
                    text = "Open settings"
                    setTextColor(accent)
                    textSize = 15f
                    setTypeface(null, Typeface.BOLD)
                    gravity = Gravity.CENTER
                    setPadding(0, dp(8), 0, dp(8))
                    setOnClickListener { s.openSettings(false) }
                })
            }
            gifError != null && gifResults.isEmpty() -> {
                col.addView(hint("Couldn't load GIFs (${gifError}). Check your connection and your ${gifBrand()} key."))
            }
            !gifLoaded || (gifLoading && gifResults.isEmpty()) -> {
                col.addView(hint("Loading GIFs…"))
                if (!gifLoading) loadGifs(reset = true)
            }
            gifResults.isEmpty() -> col.addView(hint("No GIFs found. Try another search."))
            else -> {
                gifResults.chunked(2).forEach { pair ->
                    val row = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
                    for (g in pair) {
                        val iv = ImageView(ctx).apply {
                            scaleType = ImageView.ScaleType.CENTER_CROP
                            background = rounded(theme.key, dp(6))
                            clipToOutline = true
                            contentDescription = g.title
                            tag = g.previewUrl
                            setOnClickListener {
                                s.feedback(null)
                                s.insertGif(g)
                            }
                        }
                        GifClient.loadPreview(g.previewUrl) { d ->
                            if (d != null && iv.tag == g.previewUrl) {
                                iv.setImageDrawable(d)
                                if (Build.VERSION.SDK_INT >= 28 && d is AnimatedImageDrawable) d.start()
                            }
                        }
                        val p = lp(0, dp(104), 1f)
                        p.setMargins(dp(3), dp(3), dp(3), dp(3))
                        row.addView(iv, p)
                    }
                    if (pair.size == 1) row.addView(View(ctx), lp(0, dp(104), 1f))
                    col.addView(row, lp(match, wrap))
                }
                if (gifHasMore) {
                    col.addView(TextView(ctx).apply {
                        text = if (gifLoading) "Loading…" else "Load more"
                        setTextColor(accent)
                        textSize = 14f
                        setTypeface(null, Typeface.BOLD)
                        gravity = Gravity.CENTER
                        setPadding(0, dp(10), 0, dp(10))
                        setOnClickListener { loadGifs(reset = false) }
                    })
                }
            }
        }
        col.addView(TextView(ctx).apply {
            text = "Powered by ${gifBrand()}"
            setTextColor(theme.sub)
            textSize = 11f
            gravity = Gravity.CENTER
            setPadding(0, dp(4), 0, dp(6))
        })
        scroll.addView(col)
        keyArea.addView(scroll, lp(match, 3 * (kh + 2 * gap)))
        panelBottom()
    }

    private var sigToDelete: String? = null

    private fun signatures() {
        val header = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), 0, dp(4), 0)
        }
        header.addView(TextView(ctx).apply {
            text = "Signatures"
            setTextColor(theme.text)
            textSize = 15f
            setTypeface(null, Typeface.BOLD)
        }, lp(0, wrap, 1f))
        fun headerBtn(label: String, onClick: () -> Unit) = header.addView(TextView(ctx).apply {
            text = label
            setTextColor(accent)
            textSize = 14f
            setPadding(dp(10), dp(6), dp(10), dp(6))
            setOnClickListener {
                s.feedback(null)
                onClick()
            }
        })
        headerBtn("+ Paste") {
            val clip = s.clipboardText()
            if (clip.isNullOrBlank()) {
                Toast.makeText(ctx, "Copy the signature first, then tap + Paste", Toast.LENGTH_SHORT).show()
            } else {
                s.prefs.addSignature(clip)
                Toast.makeText(ctx, "Signature saved", Toast.LENGTH_SHORT).show()
                renderKeys()
            }
        }
        headerBtn("+ Type") { s.openSignatureEditor() }
        keyArea.addView(header, lp(match, numRowH + 2 * gap))

        val sigs = s.prefs.signatures()
        val scroll = ScrollView(ctx)
        val col = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(6), 0, dp(6), 0)
        }
        if (sigs.isEmpty()) col.addView(hint("No signatures yet. Tap + Type or copy text and tap + Paste."))
        for (sig in sigs) {
            val confirming = sigToDelete == sig
            val row = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = rounded(if (confirming) blend(theme.key, Color.RED, 0.25f) else theme.key, dp(8))
            }
            row.addView(TextView(ctx).apply {
                text = if (confirming) "Delete \"${sig.replace("\n", " ")}\"?" else sig
                maxLines = 3
                ellipsize = TextUtils.TruncateAt.END
                setTextColor(theme.text)
                textSize = 15f
                setPadding(dp(12), dp(10), dp(12), dp(10))
            }, lp(0, wrap, 1f))
            if (confirming) {
                fun choice(label: String, act: () -> Unit) = row.addView(TextView(ctx).apply {
                    text = label
                    setTextColor(accent)
                    textSize = 14f
                    setTypeface(null, Typeface.BOLD)
                    setPadding(dp(12), dp(10), dp(12), dp(10))
                    setOnClickListener { act(); sigToDelete = null; renderKeys() }
                })
                choice("Delete") { s.prefs.removeSignature(sig) }
                choice("Keep") {}
            } else {
                row.setOnClickListener {
                    s.feedback(null)
                    s.insertSignature(sig)
                }
                row.setOnLongClickListener {
                    sigToDelete = sig
                    renderKeys()
                    true
                }
            }
            val params = lp(match, wrap)
            params.setMargins(0, dp(3), 0, dp(3))
            col.addView(row, params)
        }
        col.addView(TextView(ctx).apply {
            text = "Tap to insert · long-press to delete"
            setTextColor(theme.sub)
            textSize = 12f
            gravity = Gravity.CENTER
            setPadding(0, dp(6), 0, dp(6))
        })
        scroll.addView(col)
        keyArea.addView(scroll, lp(match, 3 * (kh + 2 * gap)))
        panelBottom()
    }

    private fun clip() {
        val header = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), 0, dp(8), 0)
        }
        header.addView(TextView(ctx).apply {
            text = "Clipboard"
            setTextColor(theme.text)
            textSize = 15f
            setTypeface(null, Typeface.BOLD)
        }, lp(0, wrap, 1f))
        header.addView(TextView(ctx).apply {
            text = "Clear"
            setTextColor(accent)
            textSize = 14f
            setPadding(dp(12), dp(6), dp(12), dp(6))
            setOnClickListener {
                s.prefs.saveList("clips", emptyList())
                renderKeys()
            }
        })
        keyArea.addView(header, lp(match, numRowH + 2 * gap))

        val items = s.prefs.list("clips")
        val scroll = ScrollView(ctx)
        val col = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(6), 0, dp(6), 0)
        }
        if (items.isEmpty()) col.addView(hint("Copy something and it will show up here. Long-press an item to remove it."))
        for (item in items) {
            val tv = TextView(ctx).apply {
                text = item
                maxLines = 2
                ellipsize = TextUtils.TruncateAt.END
                setTextColor(theme.text)
                textSize = 15f
                setPadding(dp(12), dp(10), dp(12), dp(10))
                background = rounded(theme.key, dp(8))
                setOnClickListener {
                    s.feedback(null)
                    s.pasteText(item)
                }
                setOnLongClickListener {
                    val l = s.prefs.list("clips")
                    l.remove(item)
                    s.prefs.saveList("clips", l)
                    renderKeys()
                    true
                }
            }
            val params = lp(match, wrap)
            params.setMargins(0, dp(3), 0, dp(3))
            col.addView(tv, params)
        }
        scroll.addView(col)
        keyArea.addView(scroll, lp(match, 3 * (kh + 2 * gap)))
        panelBottom()
    }

    private fun cursor() {
        val h = totalH / 4 - 2 * gap
        fun a(label: String, code: String, rep: Boolean = false) = K(label, code, 1f, Kind.ACT, mod = true, repeat = rep)
        addRow(listOf(a("Home", "home"), a("▲", "up", true), a("End", "end"), a("Copy", "copy")), h)
        addRow(listOf(a("◀", "left", true), a(if (s.selecting) "Selecting" else "Select", "select"), a("▶", "right", true), a("Cut", "cut")), h)
        addRow(listOf(a("◀ word", "wleft", true), a("▼", "down", true), a("word ▶", "wright", true), a("Paste", "paste")), h)
        addRow(
            listOf(
                K("ABC", "", 1f, Kind.ABC, mod = true), a("Select all", "all"),
                K("⌫", "", 1f, Kind.DEL, mod = true), K(s.enterLabel(), "", 1f, Kind.ENTER)
            ), h
        )
    }

    // ---------- single key ----------

    private class TouchState {
        var long = false
        var repeated = false
        var longRun: Runnable? = null
        var repRun: Runnable? = null
        var downX = 0f
        var downY = 0f
        var downTime = 0L
        var cursorMode = false
        var lastX = 0f
        var lastY = 0f
        var anchorX = 0f
        var anchorY = 0f
    }

    private fun baseColor(k: K): Int = when {
        k.kind == Kind.ENTER -> accent
        k.kind == Kind.SHIFT && s.shift == Shift.CAPS -> blend(theme.mod, accent, 0.35f)
        k.code == "select" && s.selecting -> blend(theme.mod, accent, 0.35f)
        k.mod -> theme.mod
        else -> theme.key
    }

    private fun pressedColor(k: K): Int = blend(baseColor(k), theme.text, 0.2f)

    private fun labelFor(k: K): String =
        if (k.kind == Kind.CHAR && mode == Mode.LETTERS && s.shift != Shift.OFF && k.code.length == 1 && k.code[0].isLetter())
            k.label.uppercase() else k.label

    private fun keyView(k: K, h: Int): TextView {
        val tv = TextView(ctx)
        tv.gravity = Gravity.CENTER
        tv.includeFontPadding = false
        tv.maxLines = if (k.label.contains('\n')) 2 else 1
        if (k.label.contains('\n')) tv.setLineSpacing(0f, 0.85f)
        tv.textSize = when {
            k.kind == Kind.SPACE -> 13f
            k.kind == Kind.NUM -> 13f
            k.label.length > 2 -> 14f
            mode == Mode.NUMPAD -> 24f
            h < kh -> 17f
            else -> 22f
        }
        tv.setTextColor(
            when (k.kind) {
                Kind.ENTER -> onColor(accent)
                Kind.SPACE -> theme.sub
                else -> theme.text
            }
        )
        tv.text = labelFor(k)
        val bg = rounded(baseColor(k), dp(7))
        tv.background = bg
        val st = TouchState()
        tv.setOnTouchListener { v, e ->
            onTouch(v as TextView, k, e, bg, st)
            true
        }
        if (k.kind == Kind.CHAR && mode == Mode.LETTERS && k.code.length == 1 && k.code[0].isLetter()) {
            letterKeys.add(tv to k)
        }
        if (k.kind == Kind.SHIFT) {
            shiftView = tv
            shiftBg = bg
            styleShift()
        }
        return tv
    }

    private fun styleShift() {
        val v = shiftView ?: return
        v.text = if (s.shift == Shift.CAPS) "⇪" else "⇧"
        v.setTextColor(if (s.shift == Shift.OFF) theme.text else accent)
        shiftBg?.setColor(if (s.shift == Shift.CAPS) blend(theme.mod, accent, 0.35f) else theme.mod)
    }

    fun updateShift() {
        for ((tv, k) in letterKeys) tv.text = labelFor(k)
        styleShift()
    }

    private fun cancel(st: TouchState) {
        st.longRun?.let { handler.removeCallbacks(it) }
        st.repRun?.let { handler.removeCallbacks(it) }
        st.longRun = null
        st.repRun = null
    }

    private fun onTouch(v: TextView, k: K, e: MotionEvent, bg: GradientDrawable, st: TouchState) {
        st.lastX = e.x
        st.lastY = e.y
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                bg.setColor(pressedColor(k))
                if (actionBar != null) {
                    // Typing again dismisses an open "Remove?" question.
                    actionBar = null
                    renderStripContent()
                }
                st.downX = e.x
                st.downY = e.y
                st.long = false
                st.repeated = false
                s.feedback(k)
                if (k.kind == Kind.DEL || k.repeat) {
                    s.onKey(k)
                    st.repeated = true
                    st.downTime = SystemClock.uptimeMillis()
                    val r = object : Runnable {
                        override fun run() {
                            // Backspace: letter by letter for 5 seconds, then whole words.
                            if (k.kind == Kind.DEL && SystemClock.uptimeMillis() - st.downTime >= 5000) {
                                s.deleteWord()
                                handler.postDelayed(this, 200)
                            } else {
                                s.onKey(k)
                                handler.postDelayed(this, 55)
                            }
                        }
                    }
                    st.repRun = r
                    handler.postDelayed(r, 420)
                } else if (k.alts.isNotEmpty() || k.kind == Kind.SPACE || k.kind == Kind.SYM || k.kind == Kind.EMOJI) {
                    val r = Runnable {
                        st.long = true
                        onLong(v, k, st)
                    }
                    st.longRun = r
                    handler.postDelayed(r, 340)
                }
            }
            MotionEvent.ACTION_MOVE -> {
                if (st.cursorMode) {
                    // Space bar trackpad: each step of finger travel moves the cursor one place.
                    val stepX = avgKeyWidth().coerceAtLeast(dp(20).toFloat()) * 0.45f
                    val stepY = kh * 0.9f
                    val sx = ((e.x - st.anchorX) / stepX).toInt()
                    val sy = ((e.y - st.anchorY) / stepY).toInt()
                    if (sx != 0) {
                        s.moveCursor(if (sx > 0) "right" else "left", kotlin.math.abs(sx))
                        st.anchorX += sx * stepX
                        v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    }
                    if (sy != 0) {
                        s.moveCursor(if (sy > 0) "down" else "up", kotlin.math.abs(sy))
                        st.anchorY += sy * stepY
                        v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    }
                } else if (st.long && popup != null) {
                    movePopup(e.rawX)
                } else if (!st.long && st.longRun != null &&
                    hypot(e.x - st.downX, e.y - st.downY) > v.width * 0.3f
                ) {
                    // Finger is moving (likely a swipe): don't open the accent popup.
                    st.longRun?.let { handler.removeCallbacks(it) }
                    st.longRun = null
                }
            }
            MotionEvent.ACTION_UP -> {
                cancel(st)
                bg.setColor(baseColor(k))
                if (st.cursorMode) {
                    st.cursorMode = false
                    v.text = labelFor(k)
                    v.setTextColor(theme.sub)
                } else if (st.long) {
                    if (popup != null) {
                        val alt = popupAlts.getOrNull(popupSel)
                        dismissPopup()
                        if (alt != null) s.typeText(alt)
                    }
                } else if (!st.repeated) {
                    s.onKey(k)
                }
            }
            MotionEvent.ACTION_CANCEL -> {
                if (st.cursorMode) {
                    st.cursorMode = false
                    v.text = labelFor(k)
                    v.setTextColor(theme.sub)
                }
                cancel(st)
                bg.setColor(baseColor(k))
                if (st.long) dismissPopup()
            }
        }
    }

    private fun onLong(v: TextView, k: K, st: TouchState) {
        when (k.kind) {
            Kind.SPACE -> {
                // Long-press space: slide to move the cursor.
                st.cursorMode = true
                st.anchorX = st.lastX
                st.anchorY = st.lastY
                v.text = "◀  move cursor  ▶"
                v.setTextColor(accent)
                v.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                return
            }
            Kind.SYM -> {
                s.openSettings(false)
                return
            }
            Kind.EMOJI -> {
                // Long-press 😊 opens signatures.
                s.feedback(null)
                switchMode(Mode.SIGS)
                return
            }
            else -> {}
        }
        val up = s.shift != Shift.OFF && mode == Mode.LETTERS
        val alts = k.alts.map { if (up && it.length == 1 && it[0].isLetter()) it.uppercase() else it }
        if (alts.isEmpty()) return
        s.feedback(null)
        showPopup(v, alts)
    }

    private fun showPopup(anchor: View, alts: List<String>) {
        dismissPopup()
        val cw = dp(if (alts.any { it.length > 1 }) 54 else 40)
        val chh = dp(50)
        val pad = dp(3)
        val box = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            background = GradientDrawable().apply {
                cornerRadius = dp(10).toFloat()
                setColor(theme.mod)
                setStroke(dp(1), blend(theme.mod, theme.text, 0.25f))
            }
            setPadding(pad, pad, pad, pad)
        }
        val cells = alts.map { a ->
            TextView(ctx).apply {
                text = if (a == " ") "␣" else a
                gravity = Gravity.CENTER
                textSize = if (a.length > 1) 14f else 20f
                setTextColor(theme.text)
            }.also { box.addView(it, lp(cw, match)) }
        }
        val w = cw * alts.size + 2 * pad
        val h = chh + 2 * pad
        val pw = PopupWindow(box, w, h, false)
        pw.isClippingEnabled = false
        pw.isTouchable = false
        val inWin = IntArray(2)
        anchor.getLocationInWindow(inWin)
        val onScr = IntArray(2)
        anchor.getLocationOnScreen(onScr)
        var x = inWin[0] + anchor.width / 2 - cw / 2 - pad
        val maxX = root.width - w
        if (x > maxX) x = maxX
        if (x < 0) x = 0
        val y = inWin[1] - h - dp(2)
        try {
            pw.showAtLocation(anchor, Gravity.NO_GRAVITY, x, y)
        } catch (e: Exception) {
            return
        }
        popup = pw
        popupCells = cells
        popupAlts = alts
        popupCellW = cw
        popupScreenX = x + (onScr[0] - inWin[0]) + pad
        popupSel = 0
        highlightPopup()
    }

    private fun movePopup(rawX: Float) {
        val idx = ((rawX - popupScreenX) / popupCellW).toInt().coerceIn(0, popupCells.size - 1)
        if (idx != popupSel) {
            popupSel = idx
            highlightPopup()
        }
    }

    private fun highlightPopup() {
        popupCells.forEachIndexed { i, tv ->
            if (i == popupSel) {
                tv.background = rounded(accent, dp(7))
                tv.setTextColor(onColor(accent))
            } else {
                tv.background = null
                tv.setTextColor(theme.text)
            }
        }
    }

    private fun dismissPopup() {
        try {
            popup?.dismiss()
        } catch (e: Exception) {
        }
        popup = null
    }
}

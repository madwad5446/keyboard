package com.madwad.keys

import android.Manifest
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.PointF
import android.inputmethodservice.InputMethodService
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.text.InputType
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputMethodManager
import android.widget.Toast

enum class Shift { OFF, ON, CAPS }
enum class Field { TEXT, EMAIL, URL }
enum class SearchTarget { EMOJI, GIF }

object ST {
    const val WORD = 0
    const val TYPED = 1
    const val NEXT = 2
    const val PHRASE = 3
    const val SWIPE = 4
    const val UNDOFIX = 5
}

data class Sugg(val text: String, val label: String, val type: Int, val bold: Boolean = false, val full: String = text)

class KeysService : InputMethodService() {
    lateinit var prefs: Prefs
    @Volatile var dict: Dictionary? = null
    private var ui: KeyboardUi? = null
    private val handler = Handler(Looper.getMainLooper())

    var shift = Shift.OFF
    var field = Field.TEXT
    var selecting = false
    var listening = false
    /** While searching emoji or GIFs, letters typed go into [searchQuery], not the app. */
    var searchTarget: SearchTarget? = null
    val searchQuery = StringBuilder()

    private var lastShiftTap = 0L
    private var lastSpaceTime = 0L
    private var autoSpace = false
    private var lastWasDelete = false
    private var undo: Triple<String, String, String>? = null
    private val rejected = HashSet<String>()
    private var lastSeen = ""
    private var lastLearned = ""
    private var learnAllowed = false
    private var suggestAllowed = false
    private var correctAllowed = false
    var swipeAllowed = false
    /** Add a space automatically after punctuation (off in email, web address and password fields). */
    private var autoSpaceAllowed = false
    /** How many automatic ". " spaces were added inside the word being typed (only letters typed since). */
    private var autoDotChain = 0
    private var lastSwipe: String? = null
    private var swipeAlts: List<String> = emptyList()
    /** Last sentence-context fix: original text, the fixed text now in the field. */
    private var lastFix: Pair<String, String>? = null
    private val rejectedFixes = HashSet<String>()

    private var recognizer: SpeechRecognizer? = null
    private var vibrator: Vibrator? = null
    private val refreshRunnable = Runnable { refresh() }
    private val clipListener = ClipboardManager.OnPrimaryClipChangedListener { captureClip() }

    private val wordAtEnd = Regex("[A-Za-z']+$")
    private val AUTO_SPACE_AFTER = setOf(".", ",", "!", "?", ";")
    private val tokenRe = Regex("[A-Za-z]+(?:'[A-Za-z]+)?")

    override fun onCreate() {
        super.onCreate()
        prefs = Prefs(this)
        PhraseMemory.init(this)
        Thread {
            val d = Dictionary(applicationContext)
            dict = d
            handler.post { scheduleRefresh() }
        }.start()
        try {
            getSystemService(ClipboardManager::class.java)?.addPrimaryClipChangedListener(clipListener)
        } catch (e: Exception) {
        }
    }

    override fun onDestroy() {
        try {
            getSystemService(ClipboardManager::class.java)?.removePrimaryClipChangedListener(clipListener)
        } catch (e: Exception) {
        }
        recognizer?.destroy()
        recognizer = null
        PhraseMemory.save()
        super.onDestroy()
    }

    override fun onCreateInputView(): View {
        val u = KeyboardUi(this)
        ui = u
        u.build()
        return u.root
    }

    override fun onEvaluateFullscreenMode(): Boolean = false

    override fun onStartInputView(info: EditorInfo, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        val t = info.inputType
        val cls = t and InputType.TYPE_MASK_CLASS
        val v = t and InputType.TYPE_MASK_VARIATION
        val isText = cls == InputType.TYPE_CLASS_TEXT
        val password = (isText && (v == InputType.TYPE_TEXT_VARIATION_PASSWORD ||
                v == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD ||
                v == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD)) ||
                (cls == InputType.TYPE_CLASS_NUMBER && v == InputType.TYPE_NUMBER_VARIATION_PASSWORD)
        val noLearn = (info.imeOptions and EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING) != 0

        field = if (!isText) Field.TEXT else when (v) {
            InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS, InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS -> Field.EMAIL
            InputType.TYPE_TEXT_VARIATION_URI -> Field.URL
            else -> Field.TEXT
        }
        suggestAllowed = isText && !password && prefs.suggestions
        correctAllowed = suggestAllowed && prefs.autocorrect && field == Field.TEXT &&
                (t and InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS) == 0 &&
                v != InputType.TYPE_TEXT_VARIATION_PERSON_NAME &&
                v != InputType.TYPE_TEXT_VARIATION_FILTER
        learnAllowed = isText && !password && !noLearn && prefs.learn && field == Field.TEXT
        swipeAllowed = isText && !password
        autoSpaceAllowed = isText && !password && field == Field.TEXT

        searchTarget = null
        if (!restarting) {
            shift = Shift.OFF
            undo = null
            autoSpace = false
            lastSeen = ""
            lastLearned = ""
            selecting = false
            lastSwipe = null
            rejected.clear()
        }
        val u = ui ?: return
        u.mode = if (cls == InputType.TYPE_CLASS_NUMBER || cls == InputType.TYPE_CLASS_PHONE ||
            cls == InputType.TYPE_CLASS_DATETIME) Mode.NUMPAD else Mode.LETTERS
        u.showTools = false
        u.build()
        refresh()
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        stopVoice()
        PhraseMemory.save()
        super.onFinishInputView(finishingInput)
    }

    override fun onUpdateSelection(
        oldSelStart: Int, oldSelEnd: Int, newSelStart: Int, newSelEnd: Int,
        candidatesStart: Int, candidatesEnd: Int
    ) {
        super.onUpdateSelection(oldSelStart, oldSelEnd, newSelStart, newSelEnd, candidatesStart, candidatesEnd)
        // The app cleared the box (usually means the message was sent): learn the last sentence.
        if (newSelStart == 0 && newSelEnd == 0 && lastSeen.isNotBlank() && learnAllowed && !lastWasDelete) {
            if (textBefore(1).isEmpty() && textAfter(1).isEmpty()) {
                learn(lastSentence(lastSeen))
            }
            lastSeen = ""
        }
        scheduleRefresh()
    }

    // ---------- text helpers ----------

    fun textBefore(n: Int): String = currentInputConnection?.getTextBeforeCursor(n, 0)?.toString() ?: ""
    private fun textAfter(n: Int): String = currentInputConnection?.getTextAfterCursor(n, 0)?.toString() ?: ""

    private fun currentWordFrom(b: String): String {
        val m = wordAtEnd.find(b) ?: return ""
        val start = m.range.first
        if (start > 0) {
            val prev = b[start - 1]
            if (prev.isDigit() || prev == '@' || prev == '/' || prev == '_' || prev == '#') return ""
        }
        return m.value.trimStart('\'')
    }

    private fun currentWord() = currentWordFrom(textBefore(48))

    private fun sentenceSoFar(before: String): String {
        val idx = before.indexOfLast { it == '.' || it == '!' || it == '?' || it == '\n' }
        return before.substring(idx + 1).trimStart()
    }

    private fun lastSentence(text: String): String {
        val t = text.trimEnd()
        if (t.isEmpty()) return ""
        var end = t.length
        while (end > 0 && t[end - 1] in ".!?") end--
        var start = end - 1
        while (start >= 0 && t[start] !in ".!?\n") start--
        return t.substring(start + 1).trim()
    }

    private fun learn(s: String) {
        if (!learnAllowed || s.isBlank() || s == lastLearned) return
        PhraseMemory.learnSentence(s)
        lastLearned = s
        ui?.refreshSnippets()
    }

    /** Lowercase words of the current sentence, starting with "^" for "sentence start". */
    private fun contextTokens(before: String): List<String> =
        listOf("^") + tokenRe.findAll(sentenceSoFar(before)).map { it.value.lowercase() }.toList()

    /**
     * Looks at the word before the one just finished: if a sound-alike fits the
     * sentence much better (their/there, to/too, then/than...), swaps it in.
     * Returns the fix as (original tail, fixed tail) or null.
     */
    private fun contextFix(ic: InputConnection): Pair<String, String>? {
        if (!correctAllowed) return null
        val d = dict ?: return null
        val b = textBefore(200)
        if (b.isEmpty() || !b.last().isLetter()) return null
        val sentenceStart = b.indexOfLast { it == '.' || it == '!' || it == '?' || it == '\n' } + 1
        val ms = tokenRe.findAll(b, sentenceStart).toList()
        if (ms.size < 2) return null
        val next = ms[ms.size - 1]
        val target = ms[ms.size - 2]
        if (next.range.last != b.length - 1) return null
        if (b.substring(target.range.last + 1, next.range.first).any { !it.isWhitespace() }) return null
        val prev = ms.getOrNull(ms.size - 3)?.value?.lowercase()
        val word = target.value
        val key = word.lowercase() + "|" + next.value.lowercase()
        if (key in rejectedFixes || (word.lowercase() + "|*") in rejectedFixes) return null
        val fix = d.confusableFix(prev, word.lowercase(), next.value.lowercase()) ?: return null
        val tail = b.substring(target.range.first)
        val newTail = matchCase(word, fix) + b.substring(target.range.last + 1)
        ic.deleteSurroundingText(tail.length, 0)
        ic.commitText(newTail, 1)
        return tail to newTail
    }

    /** Learns the word that ends [b] along with the one or two words before it. */
    private fun learnFinished(b: String) {
        if (!learnAllowed || b.isEmpty() || !b.last().isLetter()) return
        val t = contextTokens(b)
        if (t.size < 2) return
        PhraseMemory.learnWord(t.getOrNull(t.size - 3), t[t.size - 2], t.last())
    }

    /** Likely next words after [before]: your own habits first, then common English. */
    private fun predictions(before: String, n: Int): List<String> {
        val t = contextTokens(before)
        val p1 = t.last()
        val p2 = t.getOrNull(t.size - 2)
        val out = LinkedHashSet<String>()
        // Only your own habits: words you've typed after these words at least 3 times.
        out.addAll(PhraseMemory.nextWords(p2, p1, n))
        return out.take(n)
    }

    private fun fixI(w: String) = if (w == "i" || w.startsWith("i'")) "I" + w.substring(1) else w

    private fun matchCase(typed: String, sug: String): String {
        val base = fixI(sug)
        return when {
            typed.length > 1 && typed.all { !it.isLetter() || it.isUpperCase() } -> base.uppercase()
            typed.firstOrNull()?.isUpperCase() == true -> base.replaceFirstChar { it.uppercase() }
            else -> base
        }
    }

    private val qwertyPos: Map<Char, Pair<Float, Float>> = HashMap<Char, Pair<Float, Float>>().apply {
        listOf("qwertyuiop", "asdfghjkl", "zxcvbnm").forEachIndexed { r, row ->
            row.forEachIndexed { i, c -> put(c, (i + r * 0.5f) to r.toFloat()) }
        }
    }

    /** True when [a] and [b] are neighbors on the keyboard (an easy slip of the thumb). */
    private fun adjacent(a: Char, b: Char): Boolean {
        val pa = qwertyPos[a] ?: return false
        val pb = qwertyPos[b] ?: return false
        return kotlin.math.hypot(pa.first - pb.first, pa.second - pb.second) < 1.3f
    }

    /** Small extra cost for typo fixes that aren't a neighboring-key slip or swapped letters. */
    private fun editCost(typed: String, cand: String): Float {
        if (typed.length == cand.length) {
            val diffs = typed.indices.filter { typed[it] != cand[it] }
            if (diffs.size == 1) return if (adjacent(typed[diffs[0]], cand[diffs[0]])) 0f else 0.45f
            if (diffs.size == 2 && diffs[1] == diffs[0] + 1) return 0.1f // swapped letters
        }
        return 0.3f
    }

    /**
     * The fix for a misspelled [w], chosen using how common each candidate is,
     * how well it follows the previous words [prev2] [prev1], and how easy the slip was.
     */
    private fun autocorrectFor(w: String, prev1: String? = null, prev2: String? = null): String? {
        val d = dict ?: return null
        val lw = w.lowercase()
        if (lw == "i" || lw.startsWith("i'")) {
            val f = matchCase(w, lw)
            return if (f != w && d.contains(lw)) f else null
        }
        if (lw in rejected || d.contains(lw) || PhraseMemory.isUserWord(lw)) return null
        if (w.length > 1 && w.drop(1).any { it.isUpperCase() }) return null
        val mine = if (prev1 != null) PhraseMemory.nextWords(prev2, prev1, 30).toSet() else emptySet()
        var best: String? = null
        var bestScore = -1e9f
        var bestFreq = 0
        for ((c, f) in d.correctionCandidates(lw, 12)) {
            var sc = f / 100f - editCost(lw, c)
            if (prev1 != null && prev1 != "^") sc += kotlin.math.ln(1f + d.pairCount(prev1, c)) * 0.35f
            if (c in mine) sc += 0.8f
            if (sc > bestScore) {
                best = c
                bestScore = sc
                bestFreq = f
            }
        }
        val b = best ?: return null
        val apostropheFix = b.replace("'", "") == lw
        if (!apostropheFix && (lw.length < 3 || bestFreq < 300)) return null
        return matchCase(w, b)
    }

    /** The previous one or two words (lowercase) before the word that ends [before]. */
    private fun prevWords(before: String, word: String): Pair<String?, String?> {
        val t = contextTokens(before.dropLast(word.length))
        return t.lastOrNull() to t.getOrNull(t.size - 2)
    }

    private fun applyAutocorrect(ic: InputConnection): Pair<String, String>? {
        if (!correctAllowed) return null
        val w = currentWord()
        if (w.isEmpty()) return null
        val b = textBefore(200)
        val (p1, p2) = prevWords(b, w)
        val fix = autocorrectFor(w, p1, p2) ?: return null
        if (fix == w) return null
        ic.deleteSurroundingText(w.length, 0)
        ic.commitText(fix, 1)
        return w to fix
    }

    // ---------- refresh / suggestions ----------

    fun scheduleRefresh() {
        handler.removeCallbacks(refreshRunnable)
        handler.postDelayed(refreshRunnable, 20)
    }

    private fun refresh() {
        val u = ui ?: return
        val ic = currentInputConnection ?: return
        val before = ic.getTextBeforeCursor(600, 0)?.toString() ?: ""
        if (learnAllowed) lastSeen = before
        if (u.mode == Mode.LETTERS && shift != Shift.CAPS) {
            val ei = currentInputEditorInfo
            val caps = ei != null && ei.inputType != 0 && ic.getCursorCapsMode(ei.inputType) != 0
            val ns = if (caps) Shift.ON else Shift.OFF
            if (ns != shift) {
                shift = ns
                u.updateShift()
            }
        }
        u.setSuggestions(if (suggestAllowed) computeSuggestions(before) else emptyList())
    }

    private fun computeSuggestions(before: String): List<Sugg> {
        val out = ArrayList<Sugg>()
        val lf = lastFix
        if (lf != null) {
            if (before.endsWith(lf.second)) {
                val origWord = tokenRe.find(lf.first)?.value ?: ""
                out.add(Sugg(lf.first, "↩ $origWord", ST.UNDOFIX))
            } else {
                lastFix = null
            }
        }
        val sw = lastSwipe
        if (sw != null) {
            if (before.endsWith(sw) && swipeAlts.size > 1) {
                return swipeAlts.filter { it != sw.trimEnd() }.take(3).map { Sugg(it, it, ST.SWIPE) }
            }
            if (!before.endsWith(sw)) lastSwipe = null
        }
        PhraseMemory.completion(sentenceSoFar(before))?.let { (full, rest) ->
            val shown = rest.trim().let { if (it.length > 32) it.take(31) + "…" else it }
            out.add(Sugg(rest, "✦ $shown", ST.PHRASE, full = full))
        }
        val word = currentWordFrom(before)
        val d = dict
        if (word.isNotEmpty() && d != null) {
            val lw = word.lowercase()
            val (p1, p2) = prevWords(before, word)
            val auto = if (correctAllowed) autocorrectFor(word, p1, p2) else null
            val known = d.contains(lw) || PhraseMemory.isUserWord(lw)
            val cands = LinkedHashSet<String>()
            if (auto != null) cands.add(auto)
            predictions(before.dropLast(word.length), 20)
                .filter { it.length > lw.length && it.startsWith(lw) }
                .take(2)
                .forEach { cands.add(matchCase(word, it)) }
            PhraseMemory.userCompletions(lw, 2).forEach { cands.add(matchCase(word, it)) }
            d.completions(lw, 6).forEach { cands.add(matchCase(word, it)) }
            if (!known) d.corrections(lw, 3).forEach { cands.add(matchCase(word, it)) }
            cands.remove(word)
            cands.removeAll { PhraseMemory.isBlocked(it) }
            val maxWords = if (out.isEmpty()) 2 else 1
            out.add(Sugg(word, if (known) word else "\"$word\"", ST.TYPED, bold = auto == null && known))
            cands.take(maxWords).forEach { out.add(Sugg(it, it, ST.WORD, bold = it == auto)) }
        } else if (word.isEmpty() && (before.isEmpty() || before.last().isWhitespace())) {
            val ei = currentInputEditorInfo
            val caps = ei != null && ei.inputType != 0 &&
                    (currentInputConnection?.getCursorCapsMode(ei.inputType) ?: 0) != 0
            for (p in predictions(before, 3 - out.size)) {
                val w = if (caps) fixI(p).replaceFirstChar { it.uppercase() } else fixI(p)
                out.add(Sugg(w, w, ST.NEXT))
            }
        }
        return out.take(3)
    }

    // ---------- key actions ----------

    fun onKey(k: K) {
        val u = ui ?: return
        if (searchTarget != null && searchKey(k)) return
        if (k.kind != Kind.DEL) {
            lastWasDelete = false
            if (k.kind != Kind.SHIFT) lastSwipe = null
        }
        when (k.kind) {
            Kind.CHAR -> {
                val t = if (shift != Shift.OFF && k.code.length == 1 && k.code[0].isLetter()) k.code.uppercase() else k.code
                typeText(t)
            }
            Kind.SPACE -> onSeparator(" ")
            Kind.DEL -> onDelete()
            Kind.ENTER -> onEnter()
            Kind.SHIFT -> onShiftTap()
            Kind.SYM -> u.switchMode(Mode.SYM)
            Kind.SYM2 -> u.switchMode(Mode.SYM2)
            Kind.ABC -> u.switchMode(Mode.LETTERS)
            Kind.EMOJI -> u.switchMode(Mode.EMOJI)
            Kind.ACT -> cursorAction(k.code)
            Kind.NUM -> u.switchMode(Mode.NUMPAD)
        }
    }

    /** True when, before this "." was typed, the text since the last auto ". " is one plain word. */
    private fun lastSepWasAutoDotRun(): Boolean {
        val b = textBefore(120).dropLast(2) // drop the ". " just added
        val m = Regex("\\. ([A-Za-z0-9_%+-]+)$").find(b)
        return m != null
    }

    /** The run of non-space characters right before the cursor. */
    private fun currentToken(): String = textBefore(120).takeLastWhile { !it.isWhitespace() }

    /** True while typing an email address or web address (no auto-spaces or corrections there). */
    private fun inAddress(token: String = currentToken()): Boolean {
        val t = token.lowercase()
        return t.contains('@') || t.contains("://") || t.startsWith("www.") || t.startsWith("http")
    }

    /**
     * Typing "@" means the word before it is an email name: undo any automatic
     * ". " spaces inside it, so "paul. mader" + "@" becomes "paul.mader@".
     */
    private fun joinEmailName(ic: InputConnection) {
        val gaps = autoDotChain
        autoDotChain = 0
        if (gaps <= 0) return
        val b = textBefore(120)
        val m = Regex("([A-Za-z0-9_%+-]+(?:\\. [A-Za-z0-9_%+-]+){1,$gaps})$").find(b) ?: return
        // A capitalized word before the dot ("Thanks. jim@") is a real sentence end: leave it.
        if (m.value.substringBefore(". ").any { it.isUpperCase() }) return
        var joined = m.value.replace(". ", ".")
        // Undo the automatic capital after each joined dot ("paul.Mader" -> "paul.mader").
        joined = Regex("([a-z0-9])\\.([A-Z])([a-z])").replace(joined) { mr ->
            mr.groupValues[1] + "." + mr.groupValues[2].lowercase() + mr.groupValues[3]
        }
        if (joined == m.value) return
        ic.deleteSurroundingText(m.value.length, 0)
        ic.commitText(joined, 1)
    }

    fun typeText(t: String) {
        if (searchTarget != null) {
            searchQuery.append(t)
            ui?.onSearchChanged()
            return
        }
        if (t.length == 1 && t[0] in ".,!?;:") {
            onSeparator(t)
            return
        }
        val ic = currentInputConnection ?: return
        if (!(t.length == 1 && (t[0].isLetterOrDigit() || t[0] in "_%+-")) && t != "@") autoDotChain = 0
        if (t == "@" && autoSpaceAllowed) {
            ic.beginBatchEdit()
            if (autoSpace && textBefore(1) == " ") ic.deleteSurroundingText(1, 0)
            joinEmailName(ic)
            ic.commitText(t, 1)
            ic.endBatchEdit()
            autoSpace = false
            undo = null
            return
        }
        ic.commitText(t, 1)
        autoSpace = false
        undo = null
        if (shift == Shift.ON) {
            shift = Shift.OFF
            ui?.updateShift()
        }
    }

    private fun onSeparator(sep: String) {
        val ic = currentInputConnection ?: return
        val now = SystemClock.uptimeMillis()
        // A space was just added for you: tapping space again doesn't double it.
        if (sep == " " && autoSpace && textBefore(1) == " ") {
            autoSpace = false
            lastSpaceTime = now
            lastSwipe = null
            return
        }
        // Double-tap space for ". "
        if (sep == " " && !autoSpace && now - lastSpaceTime < 450) {
            val b = textBefore(2)
            if (b.length == 2 && b[1] == ' ' && b[0].isLetterOrDigit()) {
                ic.beginBatchEdit()
                ic.deleteSurroundingText(1, 0)
                ic.commitText(". ", 1)
                ic.endBatchEdit()
                lastSpaceTime = 0
                autoSpace = true
                undo = null
                learn(lastSentence(textBefore(600)))
                return
            }
        }
        ic.beginBatchEdit()
        val address = inAddress()
        val corrected = if (address) null else applyAutocorrect(ic)
        val fixed = if (address) null else contextFix(ic)
        learnFinished(textBefore(200))
        var committed = sep
        if (sep != " " && autoSpace && textBefore(1) == " ") {
            // Punctuation right after an automatic space attaches to the word: "word. "
            ic.deleteSurroundingText(1, 0)
        }
        val prevChar = textBefore(1).lastOrNull()
        val numberPunct = (sep == "." || sep == ",") && prevChar != null && prevChar.isDigit()
        val addSpace = autoSpaceAllowed && sep in AUTO_SPACE_AFTER && !numberPunct && !address
        val chainBefore = autoDotChain
        committed = if (addSpace) "$sep " else sep
        ic.commitText(committed, 1)
        autoSpace = addSpace
        // Track ". " gaps added inside one word run, in case it turns out to be an email name.
        val wordBeforeDot = prevChar != null && (prevChar.isLetterOrDigit() || prevChar in "_%+-")
        autoDotChain = if (sep == "." && addSpace && wordBeforeDot && !corrected.let { it != null }) {
            if (chainBefore > 0 && lastSepWasAutoDotRun()) chainBefore + 1 else 1
        } else 0
        ic.endBatchEdit()
        undo = corrected?.let { Triple(it.first, it.second, committed) }
        lastFix = fixed?.let { (orig, now) -> (orig + committed) to (now + committed) }
        if (sep == " ") lastSpaceTime = now
        if (shift == Shift.ON && sep != " ") {
            shift = Shift.OFF
            ui?.updateShift()
        }
        if (sep == "." || sep == "!" || sep == "?") learn(lastSentence(textBefore(600)))
    }

    private fun onDelete() {
        autoDotChain = 0
        val ic = currentInputConnection ?: return
        lastWasDelete = true
        val sel = ic.getSelectedText(0)
        if (!sel.isNullOrEmpty()) {
            ic.commitText("", 1)
            return
        }
        val sw = lastSwipe
        lastSwipe = null
        if (sw != null && textBefore(sw.length) == sw) {
            ic.deleteSurroundingText(sw.length, 0)
            autoSpace = false
            undo = null
            return
        }
        val u = undo
        if (u != null) {
            undo = null
            val tail = u.second + u.third
            if (textBefore(tail.length) == tail) {
                ic.beginBatchEdit()
                ic.deleteSurroundingText(tail.length, 0)
                ic.commitText(u.first, 1)
                ic.endBatchEdit()
                rejected.add(u.first.lowercase())
                PhraseMemory.addUserWord(u.first.lowercase())
                autoSpace = false
                return
            }
        }
        autoSpace = false
        sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL)
    }

    /** Held backspace after 5 seconds: remove the whole previous word (and the space before it). */
    fun deleteWord() {
        val ic = currentInputConnection ?: return
        lastWasDelete = true
        lastSwipe = null
        undo = null
        autoSpace = false
        val sel = ic.getSelectedText(0)
        if (!sel.isNullOrEmpty()) {
            ic.commitText("", 1)
            return
        }
        val before = textBefore(100)
        if (before.isEmpty()) {
            sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL)
            return
        }
        var i = before.length
        while (i > 0 && before[i - 1].isWhitespace()) i--
        while (i > 0 && !before[i - 1].isWhitespace()) i--
        ic.deleteSurroundingText(maxOf(1, before.length - i), 0)
    }

    private fun onEnter() {
        autoDotChain = 0
        val ic = currentInputConnection ?: return
        applyAutocorrect(ic)
        contextFix(ic)
        learnFinished(textBefore(200))
        learn(lastSentence(textBefore(600)))
        autoSpace = false
        undo = null
        val opts = currentInputEditorInfo?.imeOptions ?: 0
        val action = opts and EditorInfo.IME_MASK_ACTION
        val noEnterAction = (opts and EditorInfo.IME_FLAG_NO_ENTER_ACTION) != 0
        if (!noEnterAction && action != EditorInfo.IME_ACTION_NONE && action != EditorInfo.IME_ACTION_UNSPECIFIED) {
            ic.performEditorAction(action)
        } else {
            sendDownUpKeyEvents(KeyEvent.KEYCODE_ENTER)
        }
    }

    fun enterLabel(): String {
        when (searchTarget) {
            SearchTarget.GIF -> return "🔍"
            SearchTarget.EMOJI -> return "Done"
            null -> {}
        }
        val opts = currentInputEditorInfo?.imeOptions ?: return "⏎"
        if ((opts and EditorInfo.IME_FLAG_NO_ENTER_ACTION) != 0) return "⏎"
        return when (opts and EditorInfo.IME_MASK_ACTION) {
            EditorInfo.IME_ACTION_GO -> "Go"
            EditorInfo.IME_ACTION_SEARCH -> "🔍"
            EditorInfo.IME_ACTION_SEND -> "➤"
            EditorInfo.IME_ACTION_NEXT -> "Next"
            EditorInfo.IME_ACTION_DONE -> "✓"
            EditorInfo.IME_ACTION_PREVIOUS -> "Prev"
            else -> "⏎"
        }
    }

    private fun onShiftTap() {
        val now = SystemClock.uptimeMillis()
        shift = when {
            shift == Shift.CAPS -> Shift.OFF
            shift == Shift.ON && now - lastShiftTap < 350 -> Shift.CAPS
            shift == Shift.OFF -> Shift.ON
            else -> Shift.OFF
        }
        lastShiftTap = now
        ui?.updateShift()
    }

    fun pickSuggestion(sg: Sugg) {
        autoDotChain = 0
        val ic = currentInputConnection ?: return
        if (sg.type == ST.UNDOFIX) {
            val lf = lastFix
            lastFix = null
            if (lf != null && textBefore(lf.second.length) == lf.second) {
                ic.beginBatchEdit()
                ic.deleteSurroundingText(lf.second.length, 0)
                ic.commitText(lf.first, 1)
                ic.endBatchEdit()
                val ws = tokenRe.findAll(lf.first.lowercase()).map { it.value }.toList()
                if (ws.size >= 2) rejectedFixes.add(ws[0] + "|" + ws[1])
                if (ws.isNotEmpty()) rejectedFixes.add(ws[0] + "|*")
            }
            return
        }
        if (sg.type == ST.SWIPE) {
            val sw = lastSwipe
            if (sw != null && textBefore(sw.length) == sw) {
                ic.beginBatchEdit()
                ic.deleteSurroundingText(sw.length, 0)
                ic.commitText(sg.text + " ", 1)
                ic.endBatchEdit()
                lastSwipe = sg.text + " "
                autoSpace = true
            }
            return
        }
        lastSwipe = null
        when (sg.type) {
            ST.PHRASE -> {
                ic.commitText(sg.text, 1)
                autoSpace = false
            }
            ST.NEXT -> {
                ic.commitText(sg.text + " ", 1)
                autoSpace = true
            }
            else -> {
                val w = currentWord()
                ic.beginBatchEdit()
                ic.deleteSurroundingText(w.length, 0)
                ic.commitText(sg.text + " ", 1)
                ic.endBatchEdit()
                autoSpace = true
                if (sg.type == ST.TYPED) {
                    rejected.add(sg.text.lowercase())
                    PhraseMemory.addUserWord(sg.text.lowercase())
                }
            }
        }
        undo = null
        lastWasDelete = false
        if (sg.type != ST.PHRASE) learnFinished(textBefore(200).trimEnd(' '))
        if (shift == Shift.ON) {
            shift = Shift.OFF
            ui?.updateShift()
        }
    }

    fun insertSnippet(text: String) {
        autoDotChain = 0
        lastSwipe = null
        val ic = currentInputConnection ?: return
        val b = textBefore(1)
        val pre = if (b.isNotEmpty() && !b.last().isWhitespace()) " " else ""
        ic.commitText(pre + text, 1)
        autoSpace = false
        undo = null
        lastWasDelete = false
        if (learnAllowed) {
            PhraseMemory.bump(text)
            lastLearned = text
        }
    }

    fun commitEmoji(e: String) {
        autoDotChain = 0
        lastSwipe = null
        currentInputConnection?.commitText(e, 1)
        prefs.addRecentEmoji(e)
        autoSpace = false
        undo = null
        lastWasDelete = false
    }

    fun pasteText(t: String) {
        autoDotChain = 0
        lastSwipe = null
        currentInputConnection?.commitText(t, 1)
        autoSpace = false
        lastWasDelete = false
    }

    /** Moves the cursor [times] steps in a direction: "left", "right", "up" or "down". */
    fun moveCursor(dir: String, times: Int) {
        repeat(times.coerceAtMost(40)) { cursorAction(dir) }
        lastSwipe = null
    }

    private fun cursorAction(code: String) {
        autoDotChain = 0
        val ic = currentInputConnection ?: return
        fun key(kc: Int, extraMeta: Int = 0) {
            val meta = extraMeta or (if (selecting) KeyEvent.META_SHIFT_ON or KeyEvent.META_SHIFT_LEFT_ON else 0)
            val t = SystemClock.uptimeMillis()
            ic.sendKeyEvent(KeyEvent(t, t, KeyEvent.ACTION_DOWN, kc, 0, meta))
            ic.sendKeyEvent(KeyEvent(t, t, KeyEvent.ACTION_UP, kc, 0, meta))
        }
        val ctrl = KeyEvent.META_CTRL_ON or KeyEvent.META_CTRL_LEFT_ON
        when (code) {
            "left" -> key(KeyEvent.KEYCODE_DPAD_LEFT)
            "right" -> key(KeyEvent.KEYCODE_DPAD_RIGHT)
            "up" -> key(KeyEvent.KEYCODE_DPAD_UP)
            "down" -> key(KeyEvent.KEYCODE_DPAD_DOWN)
            "wleft" -> key(KeyEvent.KEYCODE_DPAD_LEFT, ctrl)
            "wright" -> key(KeyEvent.KEYCODE_DPAD_RIGHT, ctrl)
            "home" -> key(KeyEvent.KEYCODE_MOVE_HOME)
            "end" -> key(KeyEvent.KEYCODE_MOVE_END)
            "select" -> {
                selecting = !selecting
                ui?.renderKeys()
            }
            "all" -> ic.performContextMenuAction(android.R.id.selectAll)
            "copy" -> {
                ic.performContextMenuAction(android.R.id.copy)
                selecting = false
                ui?.renderKeys()
            }
            "cut" -> {
                ic.performContextMenuAction(android.R.id.cut)
                selecting = false
                ui?.renderKeys()
            }
            "paste" -> ic.performContextMenuAction(android.R.id.paste)
        }
        autoSpace = false
        undo = null
    }

    // ---------- swipe typing ----------

    private fun swipeCase(w: String): String = when (shift) {
        Shift.CAPS -> fixI(w).uppercase()
        Shift.ON -> fixI(w).replaceFirstChar { it.uppercase() }
        Shift.OFF -> fixI(w)
    }

    @Volatile private var swipeSeq = 0

    fun onSwipe(path: List<PointF>, keys: Map<Char, PointF>, keyW: Float) {
        val d = dict ?: return
        // A previous swiped word is now final: learn it before moving on.
        val sw = lastSwipe
        val before = textBefore(200)
        val ctxBefore = if (before.isNotEmpty() && !before.last().isWhitespace()) "$before " else before
        val context = HashMap<String, Float>()
        predictions(ctxBefore, 12).forEachIndexed { i, w -> context[w] = 0.45f - i * 0.025f }
        val seq = ++swipeSeq
        Thread {
            val words = SwipeDecoder.decode(path, keys, keyW, d, context)
            handler.post { if (seq == swipeSeq) commitSwipe(words) }
        }.start()
    }

    private fun commitSwipe(words: List<String>) {
        autoDotChain = 0
        if (words.isEmpty()) return
        val ic = currentInputConnection ?: return
        val cased = words.map { swipeCase(it) }
        val best = cased[0]
        val b = textBefore(1)
        val pre = if (b.isNotEmpty() && !b.last().isWhitespace() && b.last() !in "([{\"'“‘/@#-") " " else ""
        ic.beginBatchEdit()
        ic.commitText(pre + best, 1)
        // The swiped word is final enough to check the word before it and learn from it.
        contextFix(ic)
        learnFinished(textBefore(200))
        ic.commitText(" ", 1)
        ic.endBatchEdit()
        lastSwipe = "$best "
        swipeAlts = cased
        autoSpace = true
        undo = null
        lastWasDelete = false
        if (shift == Shift.ON) {
            shift = Shift.OFF
            ui?.updateShift()
        }
    }

    // ---------- feedback ----------

    fun feedback(k: K?) {
        if (prefs.vibrate) {
            try {
                val v = vibrator ?: (if (Build.VERSION.SDK_INT >= 31) {
                    getSystemService(VibratorManager::class.java)?.defaultVibrator
                } else {
                    @Suppress("DEPRECATION")
                    getSystemService(VIBRATOR_SERVICE) as? Vibrator
                }).also { vibrator = it }
                v?.vibrate(VibrationEffect.createOneShot(14, VibrationEffect.DEFAULT_AMPLITUDE))
            } catch (e: Exception) {
            }
        }
        if (prefs.sound) {
            val am = getSystemService(AudioManager::class.java)
            val fx = when (k?.kind) {
                Kind.DEL -> AudioManager.FX_KEYPRESS_DELETE
                Kind.SPACE -> AudioManager.FX_KEYPRESS_SPACEBAR
                Kind.ENTER -> AudioManager.FX_KEYPRESS_RETURN
                else -> AudioManager.FX_KEYPRESS_STANDARD
            }
            am?.playSoundEffect(fx, 0.4f)
        }
    }

    // ---------- clipboard ----------

    fun captureClip() {
        try {
            val cm = getSystemService(ClipboardManager::class.java) ?: return
            val clip = cm.primaryClip ?: return
            val extras = clip.description?.extras
            if (extras != null && (extras.getBoolean("android.content.extra.IS_SENSITIVE") ||
                        (Build.VERSION.SDK_INT >= 33 && extras.getBoolean(ClipDescription.EXTRA_IS_SENSITIVE)))
            ) return
            if (clip.itemCount == 0) return
            val t = clip.getItemAt(0).coerceToText(this)?.toString()?.trim() ?: return
            if (t.isEmpty() || t.length > 2000) return
            prefs.addClip(t)
        } catch (e: Exception) {
        }
    }

    // ---------- voice ----------

    fun toggleVoice() {
        if (listening) {
            stopVoice()
            return
        }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            Toast.makeText(this, "Allow the microphone for voice typing", Toast.LENGTH_SHORT).show()
            openSettings(true)
            return
        }
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            Toast.makeText(this, "No speech service on this phone", Toast.LENGTH_SHORT).show()
            return
        }
        val r = recognizer ?: SpeechRecognizer.createSpeechRecognizer(this).also { recognizer = it }
        r.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {}
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onEvent(eventType: Int, params: Bundle?) {}
            override fun onError(error: Int) {
                listening = false
                ui?.setVoiceText("")
            }
            override fun onPartialResults(partialResults: Bundle?) {
                val p = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                if (!p.isNullOrBlank()) ui?.setVoiceText(p)
            }
            override fun onResults(results: Bundle?) {
                listening = false
                val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                if (!text.isNullOrBlank()) commitVoice(text)
                ui?.setVoiceText("")
            }
        })
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, packageName)
        }
        try {
            r.startListening(intent)
            listening = true
            ui?.setVoiceText("")
        } catch (e: Exception) {
            listening = false
            Toast.makeText(this, "Voice typing could not start", Toast.LENGTH_SHORT).show()
        }
    }

    private fun stopVoice() {
        if (listening) {
            try {
                recognizer?.stopListening()
            } catch (e: Exception) {
            }
            listening = false
            ui?.setVoiceText("")
        }
    }

    private fun commitVoice(text: String) {
        lastSwipe = null
        val ic = currentInputConnection ?: return
        var t = text.trim()
        if (t.isEmpty()) return
        val ei = currentInputEditorInfo
        if (ei != null && ei.inputType != 0 && ic.getCursorCapsMode(ei.inputType) != 0) {
            t = t.replaceFirstChar { it.uppercase() }
        }
        val b = textBefore(1)
        val pre = if (b.isNotEmpty() && !b.last().isWhitespace()) " " else ""
        ic.commitText("$pre$t ", 1)
        autoSpace = true
        lastWasDelete = false
    }

    // ---------- system ----------

    fun showImePicker() {
        getSystemService(InputMethodManager::class.java)?.showInputMethodPicker()
    }

    // ---------- emoji / GIF search ----------

    fun startSearch(t: SearchTarget) {
        searchTarget = t
        searchQuery.clear()
        shift = Shift.OFF
        ui?.let {
            it.mode = Mode.LETTERS
            it.build()
        }
    }

    /** Leaves search typing; for GIFs, [submit] runs the search and shows the results. */
    fun endSearch(submit: Boolean) {
        val t = searchTarget ?: return
        searchTarget = null
        val q = searchQuery.toString().trim()
        val u = ui ?: return
        if (t == SearchTarget.GIF) {
            u.mode = Mode.GIF
            if (submit) u.setGifQuery(q)
        } else {
            u.mode = Mode.EMOJI
        }
        u.build()
    }

    /** Handles a key while the search bar is open. Returns false to let it work normally. */
    private fun searchKey(k: K): Boolean {
        when (k.kind) {
            Kind.CHAR -> {
                val t = if (shift != Shift.OFF && k.code.length == 1 && k.code[0].isLetter()) k.code.uppercase() else k.code
                searchQuery.append(t)
                if (shift == Shift.ON) {
                    shift = Shift.OFF
                    ui?.updateShift()
                }
            }
            Kind.SPACE -> searchQuery.append(' ')
            Kind.DEL -> if (searchQuery.isNotEmpty()) searchQuery.setLength(searchQuery.length - 1)
            Kind.ENTER -> {
                endSearch(searchTarget == SearchTarget.GIF)
                return true
            }
            Kind.EMOJI -> {
                searchTarget = null
                ui?.switchMode(Mode.EMOJI)
                ui?.build()
                return true
            }
            else -> return false
        }
        ui?.onSearchChanged()
        return true
    }

    /**
     * Sends a GIF into the app you're typing in. Apps that accept keyboard images
     * (Messages, WhatsApp, etc.) get the animated GIF; others get its web link.
     */
    fun insertGif(g: Gif) {
        val ei = currentInputEditorInfo
        val ic = currentInputConnection ?: return
        val accepts = (ei?.contentMimeTypes ?: emptyArray()).any { ClipDescription.compareMimeTypes("image/gif", it) }
        if (!accepts) {
            ic.commitText(g.fullUrl, 1)
            Toast.makeText(this, "This app doesn't take GIFs from keyboards, so the GIF link was added", Toast.LENGTH_LONG).show()
            return
        }
        Toast.makeText(this, "Adding GIF…", Toast.LENGTH_SHORT).show()
        val safe = g.id.replace(Regex("[^A-Za-z0-9_-]"), "").take(60).ifEmpty { "gif" }
        val file = java.io.File(java.io.File(cacheDir, "gifs"), "$safe.gif")
        GifClient.download(g.fullUrl, file) { f ->
            val conn = currentInputConnection
            if (f == null || conn == null) {
                Toast.makeText(this, "Couldn't download that GIF", Toast.LENGTH_SHORT).show()
                return@download
            }
            val uri = android.net.Uri.parse("content://com.madwad.keys.gifs/${f.name}")
            val info = android.view.inputmethod.InputContentInfo(
                uri, ClipDescription(g.title.ifEmpty { "GIF" }, arrayOf("image/gif")), android.net.Uri.parse(g.fullUrl)
            )
            val sent = conn.commitContent(info, InputConnection.INPUT_CONTENT_GRANT_READ_URI_PERMISSION, null)
            if (!sent) {
                conn.commitText(g.fullUrl, 1)
                Toast.makeText(this, "The app refused the GIF, so its link was added", Toast.LENGTH_SHORT).show()
            }
        }
        // Keep the GIF folder small.
        java.io.File(cacheDir, "gifs").listFiles()?.sortedBy { it.lastModified() }?.dropLast(20)?.forEach { it.delete() }
    }

    /** Current clipboard text, or null. */
    fun clipboardText(): String? = try {
        val clip = getSystemService(ClipboardManager::class.java)?.primaryClip
        if (clip != null && clip.itemCount > 0) clip.getItemAt(0).coerceToText(this)?.toString() else null
    } catch (e: Exception) {
        null
    }

    /** Removes a suggested word or phrase so it isn't suggested again. */
    fun removeSuggestion(text: String) {
        PhraseMemory.block(text)
        PhraseMemory.save()
        ui?.refreshSnippets()
        scheduleRefresh()
    }

    /** Pastes whatever is on the clipboard right now. */
    fun pasteClipboard() {
        val ic = currentInputConnection ?: return
        val t = clipboardText()
        if (t.isNullOrEmpty()) {
            // Not plain text (or empty): let the app paste it itself (images, rich text).
            if (!ic.performContextMenuAction(android.R.id.paste)) {
                Toast.makeText(this, "Nothing to paste", Toast.LENGTH_SHORT).show()
            }
            return
        }
        pasteText(t)
        undo = null
        lastSwipe = null
        autoDotChain = 0
    }

    fun insertSignature(text: String) {
        val ic = currentInputConnection ?: return
        val b = textBefore(1)
        val pre = if (b.isNotEmpty() && !b.last().isWhitespace()) " " else ""
        ic.commitText(pre + text, 1)
        autoSpace = false
        undo = null
        lastSwipe = null
        autoDotChain = 0
    }

    fun openSignatureEditor() {
        startActivity(
            Intent(this, SettingsActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                .putExtra("signature", true)
        )
    }

    fun openSettings(mic: Boolean) {
        val i = Intent(this, SettingsActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            .putExtra("mic", mic)
        startActivity(i)
    }
}

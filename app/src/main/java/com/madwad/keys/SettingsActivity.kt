package com.madwad.keys

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.provider.Settings
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Spinner
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast

class SettingsActivity : Activity() {
    private lateinit var prefs: Prefs
    private lateinit var content: LinearLayout
    private lateinit var status: TextView
    private lateinit var phraseBox: LinearLayout
    private lateinit var swatchRow: LinearLayout
    private lateinit var sigBox: LinearLayout
    private lateinit var sigInput: EditText
    private lateinit var scrollView: ScrollView

    private val match = ViewGroup.LayoutParams.MATCH_PARENT
    private val wrap = ViewGroup.LayoutParams.WRAP_CONTENT
    private fun dp(v: Int) = (v * resources.displayMetrics.density + 0.5f).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        PhraseMemory.init(this)
        title = "Mader Keys"
        val scroll = ScrollView(this)
        content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(8), dp(18), dp(48))
        }
        scroll.addView(content)
        scrollView = scroll
        setContentView(scroll)
        buildUi()
        if (intent.getBooleanExtra("mic", false)) askMic()
        if (intent.getBooleanExtra("signature", false)) {
            // Opened from the keyboard's "+ Type": jump to the new-signature box.
            scroll.post {
                scroll.smoothScrollTo(0, sigInput.top - dp(80))
                sigInput.requestFocus()
                getSystemService(InputMethodManager::class.java)?.showSoftInput(sigInput, 0)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        updateStatus()
        renderPhrases()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) updateStatus()
    }

    override fun onPause() {
        super.onPause()
        PhraseMemory.save()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        updateStatus()
    }

    // ---------- helpers ----------

    private fun section(t: String) {
        content.addView(TextView(this).apply {
            text = t
            textSize = 19f
            setTypeface(null, Typeface.BOLD)
            setPadding(0, dp(22), 0, dp(6))
        })
    }

    private fun note(t: String): TextView = TextView(this).apply {
        text = t
        textSize = 14f
        setTextColor(Color.DKGRAY)
        setPadding(0, dp(4), 0, dp(6))
    }.also { content.addView(it) }

    private fun button(t: String, onClick: () -> Unit): Button = Button(this).apply {
        text = t
        isAllCaps = false
        setOnClickListener { onClick() }
    }.also { content.addView(it, LinearLayout.LayoutParams(match, wrap)) }

    private fun toggle(t: String, value: Boolean, onChange: (Boolean) -> Unit) {
        content.addView(Switch(this).apply {
            text = t
            textSize = 16f
            isChecked = value
            setPadding(0, dp(10), 0, dp(10))
            setOnCheckedChangeListener { _, v -> onChange(v) }
        }, LinearLayout.LayoutParams(match, wrap))
    }

    private fun spinner(label: String, items: List<String>, selected: Int, onPick: (Int) -> Unit) {
        note(label)
        val sp = Spinner(this)
        sp.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, items)
        sp.setSelection(selected)
        sp.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                onPick(position)
            }
            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }
        content.addView(sp, LinearLayout.LayoutParams(match, wrap))
    }

    // ---------- UI ----------

    private fun buildUi() {
        section("Set up")
        status = note("")
        button("1. Turn on Mader Keys") {
            startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS))
        }
        button("2. Switch to Mader Keys") {
            getSystemService(InputMethodManager::class.java)?.showInputMethodPicker()
        }
        button("3. Allow microphone (voice typing)") { askMic() }
        content.addView(EditText(this).apply {
            hint = "Try it here…"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or InputType.TYPE_TEXT_FLAG_MULTI_LINE
        }, LinearLayout.LayoutParams(match, wrap))

        section("Look")
        spinner("Theme", THEMES.map { it.name }, prefs.themeIndex) {
            prefs.themeIndex = it
            renderSwatches()
        }
        note("Accent color")
        swatchRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        content.addView(swatchRow, LinearLayout.LayoutParams(match, wrap))
        renderSwatches()

        val heightLabel = note("Key height: ${prefs.keyHeight}")
        content.addView(SeekBar(this).apply {
            max = 26
            progress = prefs.keyHeight - 38
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) {
                    prefs.keyHeight = 38 + p
                    heightLabel.text = "Key height: ${38 + p}"
                }
                override fun onStartTrackingTouch(sb: SeekBar?) {}
                override fun onStopTrackingTouch(sb: SeekBar?) {}
            })
        }, LinearLayout.LayoutParams(match, wrap))

        val sides = listOf("off", "left", "right")
        spinner("One-handed mode (also the ✋ button on the keyboard)", listOf("Off", "Left hand", "Right hand"),
            sides.indexOf(prefs.oneHand).coerceAtLeast(0)) { prefs.oneHand = sides[it] }

        section("Typing")
        toggle("Word suggestions", prefs.suggestions) { prefs.suggestions = it }
        toggle("Autocorrect (uses the whole sentence)", prefs.autocorrect) { prefs.autocorrect = it }
        toggle("Swipe typing", prefs.swipe) { prefs.swipe = it }
        toggle("Phrase row above the keys", prefs.snippetRow) { prefs.snippetRow = it }
        toggle("Learn my phrases and words", prefs.learn) { prefs.learn = it }
        toggle("Vibrate on keypress", prefs.vibrate) { prefs.vibrate = it }
        toggle("Sound on keypress", prefs.sound) { prefs.sound = it }
        note("Swipe across the letters to type a word; tap a suggestion to swap it, or backspace to remove the whole word. Tip: long-press a key for accents and symbols, double-tap space for a period, double-tap ⇧ for caps lock, long-press the space bar and slide to move the cursor, tap 🌐 in the toolbar to switch keyboards. Backspace right after an autocorrect puts your word back.")

        section("GIFs")
        note("GIF search uses a free online library. Get a free key at partner.klipy.com (sign up, create an app, copy its API key), then paste it below. A GIPHY key from developers.giphy.com works too. Open GIFs from the GIF button on the toolbar or emoji panel.")
        val providers = listOf("klipy", "giphy")
        spinner("GIF library", listOf("KLIPY (recommended)", "GIPHY"), providers.indexOf(prefs.gifProvider).coerceAtLeast(0)) {
            prefs.gifProvider = providers[it]
        }
        val keyInput = EditText(this).apply {
            hint = "Paste your GIF API key"
            setText(prefs.gifKey)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
            isSingleLine = true
        }
        content.addView(keyInput, LinearLayout.LayoutParams(match, wrap))
        button("Save GIF key") {
            prefs.gifKey = keyInput.text.toString()
            Toast.makeText(this, if (prefs.gifKey.isEmpty()) "GIF key removed" else "GIF key saved", Toast.LENGTH_SHORT).show()
        }

        section("Signatures")
        note("Pre-written text you can insert from the ✍ button on the keyboard toolbar, or by long-pressing 😊. Type or paste a new one here; it can have several lines.")
        sigInput = EditText(this).apply {
            hint = "New signature"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            minLines = 2
            gravity = Gravity.TOP or Gravity.START
        }
        content.addView(sigInput, LinearLayout.LayoutParams(match, wrap))
        button("Save signature") {
            val t = sigInput.text.toString().trim()
            if (t.isNotEmpty()) {
                prefs.addSignature(t)
                sigInput.setText("")
                renderSignatures()
                Toast.makeText(this, "Signature saved", Toast.LENGTH_SHORT).show()
            }
        }
        sigBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        content.addView(sigBox, LinearLayout.LayoutParams(match, wrap))
        renderSignatures()

        section("My phrases")
        note("Pinned phrases always show in the phrase row. Anything you type twice or more is learned on its own. Long-press a phrase in the row to pin or unpin it.")
        val addRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val input = EditText(this).apply {
            hint = "Add a phrase to pin"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        }
        addRow.addView(input, LinearLayout.LayoutParams(0, wrap, 1f))
        addRow.addView(Button(this).apply {
            text = "Pin"
            isAllCaps = false
            setOnClickListener {
                val t = input.text.toString().trim()
                if (t.isNotEmpty()) {
                    PhraseMemory.pin(t)
                    PhraseMemory.save()
                    input.setText("")
                    renderPhrases()
                }
            }
        })
        content.addView(addRow, LinearLayout.LayoutParams(match, wrap))
        phraseBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        content.addView(phraseBox, LinearLayout.LayoutParams(match, wrap))

        section("Privacy")
        note("Everything the keyboard learns stays on this phone. It never learns from password fields or from apps that ask for incognito typing. The keyboard only goes online for GIFs: your GIF search words go to the GIF library you picked, and nothing else you type is sent.")
        button("Clear clipboard history") {
            prefs.saveList("clips", emptyList())
            Toast.makeText(this, "Clipboard history cleared", Toast.LENGTH_SHORT).show()
        }
        button("Erase learned phrases and words") {
            AlertDialog.Builder(this)
                .setTitle("Erase learned data?")
                .setMessage("This removes every learned phrase, word and prediction. Pinned phrases stay.")
                .setPositiveButton("Erase") { _, _ ->
                    PhraseMemory.clearLearned()
                    PhraseMemory.save()
                    renderPhrases()
                }
                .setNegativeButton("Cancel", null)
                .show()
        }
    }

    private fun renderSignatures() {
        sigBox.removeAllViews()
        for (sig in prefs.signatures()) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(4), 0, dp(4))
            }
            row.addView(TextView(this).apply {
                text = sig
                textSize = 15f
            }, LinearLayout.LayoutParams(0, wrap, 1f))
            row.addView(Button(this).apply {
                text = "✕"
                setOnClickListener {
                    AlertDialog.Builder(this@SettingsActivity)
                        .setMessage("Delete this signature?")
                        .setPositiveButton("Delete") { _, _ ->
                            prefs.removeSignature(sig)
                            renderSignatures()
                        }
                        .setNegativeButton("Cancel", null)
                        .show()
                }
            })
            sigBox.addView(row, LinearLayout.LayoutParams(match, wrap))
        }
    }

    private fun renderSwatches() {
        swatchRow.removeAllViews()
        val themeAccent = prefs.theme().accent
        for (a in ACCENTS) {
            val color = if (a == 0) themeAccent else a
            val selected = prefs.accent == a
            val v = TextView(this).apply {
                text = if (a == 0) "A" else ""
                gravity = Gravity.CENTER
                setTextColor(Color.WHITE)
                setTypeface(null, Typeface.BOLD)
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(color)
                    if (selected) setStroke(dp(3), Color.BLACK)
                }
                setOnClickListener {
                    prefs.accent = a
                    renderSwatches()
                }
            }
            val p = LinearLayout.LayoutParams(0, dp(34), 1f)
            p.setMargins(dp(3), dp(4), dp(3), dp(4))
            swatchRow.addView(v, p)
        }
    }

    private fun phraseRow(text: String, sub: String, actionLabel: String, action: () -> Unit, onDelete: () -> Unit) {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(4), 0, dp(4))
        }
        row.addView(TextView(this).apply {
            this.text = if (sub.isEmpty()) text else "$text  ·  $sub"
            textSize = 15f
        }, LinearLayout.LayoutParams(0, wrap, 1f))
        row.addView(Button(this).apply {
            this.text = actionLabel
            isAllCaps = false
            setOnClickListener { action() }
        })
        row.addView(Button(this).apply {
            this.text = "✕"
            setOnClickListener { onDelete() }
        })
        phraseBox.addView(row, LinearLayout.LayoutParams(match, wrap))
    }

    private fun renderPhrases() {
        if (!::phraseBox.isInitialized) return
        phraseBox.removeAllViews()
        val pinned = PhraseMemory.pinnedList()
        val learned = PhraseMemory.learned().filter { (t, _) -> !PhraseMemory.isPinned(t) }
        if (pinned.isEmpty() && learned.isEmpty()) {
            phraseBox.addView(TextView(this).apply {
                text = "Nothing yet. Start typing with Mader Keys and your common phrases will appear here."
                setTextColor(Color.GRAY)
                setPadding(0, dp(8), 0, dp(8))
            })
            return
        }
        for (p in pinned) {
            phraseRow("📌 $p", "", "Unpin", {
                PhraseMemory.unpin(p); PhraseMemory.save(); renderPhrases()
            }, {
                PhraseMemory.forget(p); PhraseMemory.save(); renderPhrases()
            })
        }
        for ((t, n) in learned.take(100)) {
            phraseRow(t, "used ${n}×", "Pin", {
                PhraseMemory.pin(t); PhraseMemory.save(); renderPhrases()
            }, {
                PhraseMemory.forget(t); PhraseMemory.save(); renderPhrases()
            })
        }
    }

    private fun askMic() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 1)
        } else {
            Toast.makeText(this, "Microphone is already allowed", Toast.LENGTH_SHORT).show()
        }
    }

    private fun updateStatus() {
        if (!::status.isInitialized) return
        val imm = getSystemService(InputMethodManager::class.java)
        val enabled = imm?.enabledInputMethodList?.any { it.packageName == packageName } == true
        val current = Settings.Secure.getString(contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD) ?: ""
        val selected = current.startsWith(packageName)
        val mic = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        fun mark(b: Boolean) = if (b) "✅" else "⬜"
        status.text = "${mark(enabled)} Turned on\n${mark(selected)} Set as current keyboard\n${mark(mic)} Microphone allowed"
    }
}

package dev.ergokey

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsetsController
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/**
 * The settings: grouped in cards, in the chosen theme. The first card is a box to try the keyboard in.
 * Changes apply the next time the keyboard opens. Nothing typed in the box is stored.
 */
class MainActivity : Activity() {
    private lateinit var ui: Ui
    private lateinit var theme: Theme
    private var keyboardCard: LinearLayout? = null
    private var setupHolder: LinearLayout? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        theme = Prefs.theme(this)
        ui = Ui(this, theme)
        window.setBackgroundDrawable(ColorDrawable(theme.background))
        window.insetsController?.setSystemBarsAppearance(
            if (theme.dark) 0 else WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS,
            WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS,
        )

        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(ui.dp(14), ui.dp(10), ui.dp(14), ui.dp(28))
        }
        col.addView(ui.text("ErgoKey", 26f, theme.text, true), ui.lp(top = 6))
        col.addView(ui.text("A keyboard for one thumb", 14f, theme.textDim), ui.lp(bottom = 14))

        col.addView(LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }.also { setupHolder = it }, ui.lp())
        col.addView(tryCard(), ui.lp(bottom = 16))
        col.addView(ui.section("Keyboard"), ui.lp())
        col.addView(keyboardCard().also { keyboardCard = it }, ui.lp(bottom = 16))
        col.addView(ui.section("Appearance"), ui.lp())
        col.addView(appearanceCard(), ui.lp(bottom = 16))
        col.addView(ui.section("Typing"), ui.lp())
        col.addView(typingCard(), ui.lp(bottom = 16))
        col.addView(ui.section("Hand and size"), ui.lp())
        col.addView(handCard(), ui.lp(bottom = 16))
        col.addView(ui.section("About"), ui.lp())
        col.addView(aboutCard(), ui.lp())

        setContentView(ScrollView(this).apply {
            isFillViewport = true
            fitsSystemWindows = true
            addView(col, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        })
    }

    override fun onResume() {
        super.onResume()
        // The picker or the fit screen may have changed the keyboard.
        keyboardCard?.let { fillKeyboard(it) }
        fillSetup()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) fillSetup() // back from the system's keyboard list or picker
    }

    private fun imm() = getSystemService(android.view.inputmethod.InputMethodManager::class.java)
    private fun isEnabled() = imm().enabledInputMethodList.any { it.packageName == packageName }
    private fun isSelected() = android.provider.Settings.Secure.getString(contentResolver, android.provider.Settings.Secure.DEFAULT_INPUT_METHOD)
        ?.startsWith("$packageName/") == true

    /** Two steps until ErgoKey is the phone's keyboard: turn it on, then choose it. The card disappears when both are done and comes back if either is undone. */
    private fun fillSetup() {
        val holder = setupHolder ?: return
        holder.removeAllViews()
        val enabled = isEnabled()
        val selected = enabled && isSelected()
        if (selected) return
        val card = ui.card()
        card.addView(ui.text("Set up ErgoKey", 18f, theme.text, true))
        card.addView(ui.text("Two steps and it is your keyboard.", 13f, theme.textDim), ui.lp(top = 2, bottom = 10))
        fun step(n: Int, title: String, done: Boolean, action: String?, onClick: () -> Unit) {
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
            row.addView(ui.text(if (done) "\u2713" else "$n", 18f, if (done) theme.accent else theme.text, true).apply { contentDescription = "Step $n, " + if (done) "done" else "to do" }, LinearLayout.LayoutParams(ui.dp(28), ViewGroup.LayoutParams.WRAP_CONTENT))
            row.addView(ui.text(title, 15f, if (done) theme.textDim else theme.text), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            if (!done && action != null) row.addView(ui.button(action, true, onClick))
            card.addView(row, ui.lp(top = 4))
        }
        step(1, "Turn ErgoKey on in the keyboard list", enabled, "Open list") { startActivity(android.content.Intent(android.provider.Settings.ACTION_INPUT_METHOD_SETTINGS)) }
        step(2, "Choose ErgoKey as your keyboard", selected, if (enabled) "Choose" else null) { imm().showInputMethodPicker() }
        card.addView(ui.text("Android warns that any keyboard can see what you type. ErgoKey has no network access and stores no typed text, only the words you teach it; see Privacy and licences below.", 12f, theme.textDim), ui.lp(top = 10))
        holder.addView(card, ui.lp(bottom = 16))
    }

    private fun tryCard(): View {
        val card = ui.card()
        card.addView(EditText(this).apply {
            hint = "Try ErgoKey here"
            setTextColor(theme.text); setHintTextColor(theme.textDim)
            textSize = 18f
            backgroundTintList = android.content.res.ColorStateList.valueOf(theme.accent)
            isSaveEnabled = false
        }, ui.lp())
        card.addView(ui.text("After a swipe, hold a space key to fix the word or open Fit and Settings.", 13f, theme.textDim), ui.lp(top = 6))
        card.addView(ui.button("Learn the keyboard") { startActivity(Intent(this, TutorialActivity::class.java)) }, ui.lp(top = 12))
        return card
    }

    private fun keyboardCard(): LinearLayout {
        val card = ui.card()
        fillKeyboard(card)
        return card
    }

    /** The current keyboard: a picture of its shape, its name and size, and the two ways to change it. */
    private fun fillKeyboard(card: LinearLayout) {
        card.removeAllViews()
        val file = Prefs.layoutFile(this)
        val engine = LayoutStore.engine(this, file)
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        row.addView(ShapePreview(this, engine, theme), LinearLayout.LayoutParams(ui.dp(76), ui.dp(76)).apply { marginEnd = ui.dp(14) })
        val detail = try {
            engine?.let { "%d keys · %.1f mm".format(java.util.Locale.ROOT, it.keys("base").size, it.keyDiameter("base")) }
        } catch (e: Exception) { null }
        val map = LayoutStore.currentMapping(this, file)?.takeIf { LayoutStore.mappings(this, file).size > 1 }?.name
        row.addView(ui.labels(LayoutStore.title(this, file), listOfNotNull(detail, map?.let { "types: $it" }).joinToString(" · ").ifEmpty { null }), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        card.addView(row, ui.lp())
        val buttons = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        buttons.addView(ui.button("Change keyboard", true) { startActivity(Intent(this, LayoutPickerActivity::class.java)) }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = ui.dp(8) })
        buttons.addView(ui.button("Adjust fit") { startActivity(Intent(this, FitActivity::class.java)) }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        card.addView(buttons, ui.lp(top = 14))
    }

    private fun appearanceCard(): View {
        val card = ui.card()
        card.addView(ui.text("Theme", 16f), ui.lp())
        val strip = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, ui.dp(8), 0, ui.dp(4)) }
        val current = Prefs.themeId(this)
        val options = listOf<Pair<String, Theme?>>(Themes.SYSTEM to null) + Themes.all.map { it.id to it }
        for ((id, t) in options) strip.addView(swatch(id, t, id == current))
        card.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(strip) }, ui.lp())
        card.addView(ui.divider())
        card.addView(ui.toggle("Dart characters on the keys", "Shows what each flick direction types", Prefs.hints(this)) { Prefs.setHints(this, it) })
        card.addView(ui.segmented("Size of those characters", listOf("Small", "Normal", "Large"), Prefs.hintSize(this)) { Prefs.setHintSize(this, it) })
        card.addView(ui.divider())
        card.addView(ui.toggle("Show what a dart will type", "A bubble beside the key while you hold a flick", Prefs.preview(this)) { Prefs.setPreview(this, it) })
        card.addView(ui.toggle("Swipe trail", "Draws your path while swiping a word", Prefs.trail(this)) { Prefs.setTrail(this, it) })
        return card
    }

    /** A little picture of a theme: its background with a key in the key colour and one in the accent. */
    private fun swatch(id: String, t: Theme?, selected: Boolean): View {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL }
        val size = ui.dp(60)
        val face = object : View(this) {
            private val p = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
            override fun onDraw(c: android.graphics.Canvas) {
                val r = ui.dp(12).toFloat()
                val bg = t ?: if (theme.dark) Themes.light else Themes.midnight
                val fg = t ?: if (theme.dark) Themes.midnight else Themes.light
                p.color = bg.background
                c.drawRoundRect(0f, 0f, width.toFloat(), height.toFloat(), r, r, p)
                if (t == null) { // half and half: the system picks
                    p.color = fg.background
                    c.save(); c.clipRect(width / 2f, 0f, width.toFloat(), height.toFloat())
                    c.drawRoundRect(0f, 0f, width.toFloat(), height.toFloat(), r, r, p)
                    c.restore()
                }
                val k = height * 0.17f
                p.color = (t ?: bg).key; c.drawCircle(width * 0.3f, height * 0.38f, k, p)
                p.color = (t ?: fg).key; c.drawCircle(width * 0.7f, height * 0.38f, k, p)
                p.color = (t ?: bg).accent; c.drawCircle(width * 0.5f, height * 0.72f, k, p)
            }
        }
        face.background = null
        val frame = android.widget.FrameLayout(this).apply {
            setPadding(ui.dp(3), ui.dp(3), ui.dp(3), ui.dp(3))
            background = ui.shape(Color.TRANSPARENT, 15, if (selected) theme.accent else Color.TRANSPARENT).also { (it as android.graphics.drawable.GradientDrawable).setStroke(ui.dp(2), if (selected) theme.accent else Color.TRANSPARENT) }
            addView(face, android.widget.FrameLayout.LayoutParams(size, size))
        }
        box.addView(frame)
        box.addView(ui.text(t?.name ?: "Auto", 12f, if (selected) theme.accent else theme.textDim))
        box.setPadding(0, 0, ui.dp(10), 0)
        box.setOnClickListener { Prefs.setThemeId(this, id); recreate() }
        return box
    }

    private fun typingCard(): View {
        val card = ui.card()
        card.addView(ui.toggle("Swipe typing", "Drag across keys to type a word", Prefs.swipeTyping(this)) { Prefs.setSwipeTyping(this, it) })
        card.addView(ui.slider(
            "Word swipe or flick",
            { "A slow straight move counts as a word swipe after $it ms; quicker is a flick" },
            Prefs.MIN_STROKE_MS, Prefs.MAX_STROKE_MS, Prefs.strokeMs(this),
        ) { Prefs.setStrokeMs(this, it) })
        card.addView(ui.divider())
        card.addView(ui.slider(
            "Hold time on space",
            { "Hold a space key $it ms to open the menu" },
            Prefs.MIN_HOLD_MS, Prefs.MAX_HOLD_MS, Prefs.holdMs(this),
        ) { Prefs.setHoldMs(this, it) })
        card.addView(ui.divider())
        card.addView(ui.toggle("Marks decorate letters", "A mark such as ` after an e makes è. Off: it types the mark itself", Prefs.decorations(this)) { Prefs.setDecorations(this, it) })
        card.addView(ui.toggle("A mark replaces a space", "e, space, then a mark gives e` side by side", Prefs.markEatsSpace(this)) { Prefs.setMarkEatsSpace(this, it) })
        card.addView(ui.toggle("Double space for a full stop", "Two spaces after a word give a full stop and a space", Prefs.doubleSpacePeriod(this)) { Prefs.setDoubleSpacePeriod(this, it) })
        card.addView(ui.toggle("Two spaces after a sentence", "Capitals, swiped words and double space follow the two-space convention", Prefs.twoSpaces(this)) { Prefs.setTwoSpaces(this, it) })
        card.addView(voiceRow(), ui.lp(top = 8, bottom = 4))
        card.addView(ui.toggle("Learn words you correct", "Swipe a word, delete it, then type a different one: the keyboard offers to keep it in your personal dictionary", Prefs.learnWords(this)) { Prefs.setLearnWords(this, it) })
        card.addView(ui.toggle("Capital letters", "Start sentences and names with a capital where the field asks for it", Prefs.autoCapitalise(this)) { Prefs.setAutoCapitalise(this, it) })
        card.addView(ui.toggle("Haptic feedback", "Also needs Android touch feedback on", Prefs.haptics(this)) { Prefs.setHaptics(this, it) })
        return card
    }

    private fun handCard(): View {
        val card = ui.card()
        card.addView(ui.toggle("Left-handed", "Mirrors the keyboard and keeps a separate fit for your left thumb", Prefs.leftHanded(this)) { Prefs.setLeftHanded(this, it) })
        card.addView(ui.divider())
        card.addView(ui.labels("Screen width", "Android’s pixel density is often a little off. Hold a ruler to the bar: it should measure 30 mm. Change the width until it does."))
        val box = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
            setText("%.1f".format(java.util.Locale.ROOT, Prefs.screenWidthMm(this@MainActivity)))
            setSelectAllOnFocus(true)
            setTextColor(theme.text); textSize = 18f
            backgroundTintList = android.content.res.ColorStateList.valueOf(theme.accent)
            isSaveEnabled = false
        }
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        row.addView(box, LinearLayout.LayoutParams(ui.dp(110), ViewGroup.LayoutParams.WRAP_CONTENT))
        row.addView(ui.text("mm", 16f, theme.textDim).apply { setPadding(ui.dp(8), 0, 0, 0) })
        card.addView(row, ui.lp(top = 8))
        val bar = View(this).apply { setBackgroundColor(theme.text) }
        card.addView(bar, LinearLayout.LayoutParams(0, ui.dp(6)).apply { topMargin = ui.dp(12) })
        fun update(mm: Float) {
            bar.layoutParams = (bar.layoutParams as LinearLayout.LayoutParams).apply { width = (30f * Prefs.shortSidePx(this@MainActivity) / mm).toInt() }
            bar.requestLayout()
        }
        update(Prefs.screenWidthMm(this))
        box.addTextChangedListener(object : android.text.TextWatcher {
            override fun afterTextChanged(s: android.text.Editable?) {
                val mm = s?.toString()?.replace(',', '.')?.toFloatOrNull()
                if (mm != null && mm in Prefs.MIN_WIDTH_MM..Prefs.MAX_WIDTH_MM) {
                    box.error = null
                    Prefs.setScreenWidthMm(this@MainActivity, mm)
                    update(mm)
                } else {
                    box.error = "Between ${Prefs.MIN_WIDTH_MM.toInt()} and ${Prefs.MAX_WIDTH_MM.toInt()} mm"
                }
            }
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
        })
        return card
    }

    /** Which keyboard the voice action hands over to. ErgoKey does no dictation itself. */
    private fun voiceRow(): View {
        val row = ui.labels("Voice input", "")
        val sub = row.getChildAt(1) as? TextView ?: ui.text("", 13f, theme.textDim).also { row.addView(it) }
        // Every installed keyboard but this one, read fresh each time: a keyboard turned on since is then offered.
        fun choices(): Pair<List<String>, List<String>> {
            val imm = getSystemService(INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager
            val on = imm.enabledInputMethodList.map { it.id }.toSet()
            val all = imm.inputMethodList.filter { it.packageName != packageName }
            return (listOf("Automatic") + all.map { it.loadLabel(packageManager).toString() + if (it.id in on) "" else " (not turned on)" }) to (listOf("") + all.map { it.id })
        }
        fun refresh() {
            val (names, ids) = choices()
            sub.text = "The keyboard the voice key hands over to (nothing is recorded by ErgoKey): ${names[ids.indexOf(Prefs.voiceIme(this)).coerceAtLeast(0)]}"
        }
        refresh()
        row.isClickable = true
        row.setOnClickListener {
            val (names, ids) = choices()
            android.app.AlertDialog.Builder(this)
                .setTitle("Voice input")
                .setItems(names.toTypedArray()) { _, i -> Prefs.setVoiceIme(this, ids[i]); refresh() }
                .show()
        }
        return row
    }

    private fun aboutCard(): View {
        val card = ui.card()
        card.addView(ui.text("Private by design", 16f))
        card.addView(ui.text("ErgoKey has no network access, stores no typed text (only the words you teach its personal dictionary, on this phone) and writes no keystrokes to any log. Password fields get no suggestions, no swiping and no key highlights.", 13f, theme.textDim), ui.lp(top = 4))
        card.addView(ui.button("Personal dictionary") { startActivity(Intent(this, DictionaryActivity::class.java)) }, ui.lp(top = 12))
        card.addView(ui.button("Privacy and licences") { startActivity(Intent(this, AboutActivity::class.java)) }, ui.lp(top = 12))
        return card
    }
}

package dev.ergokey

import android.app.Activity
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsetsController
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import uniffi.ergokey_ffi.Engine

/**
 * A short lesson made from the keyboard in use: tap a key, flick a dart, swipe a word, hold space. The steps are built
 * from the layout, so a custom or remapped keyboard teaches its own keys. The practice field belongs to this screen: its
 * text is looked at here to move to the next step and is never saved, logged or sent anywhere.
 */
class TutorialActivity : Activity() {
    private class Step(val title: String, val body: String, val done: ((String) -> Boolean)?)

    private lateinit var ui: Ui
    private lateinit var theme: Theme
    private lateinit var heading: TextView
    private lateinit var body: TextView
    private lateinit var count: TextView
    private lateinit var field: EditText
    private var steps: List<Step> = emptyList()
    private var index = 0
    private lateinit var skip: android.widget.Button

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        theme = Prefs.theme(this)
        ui = Ui(this, theme)
        window.setBackgroundDrawable(ColorDrawable(theme.background))
        window.insetsController?.setSystemBarsAppearance(
            if (theme.dark) 0 else WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS,
            WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS,
        )
        val engine = LayoutStore.engine(this, Prefs.layoutFile(this))
        steps = if (engine == null) emptyList() else build(engine)

        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(ui.dp(14), ui.dp(10), ui.dp(14), ui.dp(28)) }
        col.addView(ui.text("Learn ErgoKey", 24f, theme.text, true).apply { isAccessibilityHeading = true }, ui.lp(top = 6, bottom = 12))
        val card = ui.card()
        count = ui.text("", 12f, theme.accent, true)
        heading = ui.text("", 20f, theme.text, true)
        body = ui.text("", 15f, theme.textDim)
        heading.isAccessibilityHeading = true
        card.accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        card.addView(count)
        card.addView(heading, ui.lp(top = 4))
        card.addView(body, ui.lp(top = 6))
        col.addView(card, ui.lp(bottom = 14))
        field = EditText(this).apply {
            hint = "Practise here"
            setTextColor(theme.text); setHintTextColor(theme.textDim)
            textSize = 20f
            backgroundTintList = android.content.res.ColorStateList.valueOf(theme.accent)
            isSaveEnabled = false // never kept in saved state
            importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
            contentDescription = "Practice field"
            addTextChangedListener(object : TextWatcher {
                override fun afterTextChanged(s: Editable?) = check()
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = Unit
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = Unit
            })
        }
        col.addView(field, ui.lp(bottom = 12))
        col.addView(
            LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                skip = ui.button("Skip step") { next() }
                addView(skip, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = ui.dp(8) })
                addView(ui.button("Done") { finish() }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            },
        )
        setContentView(ScrollView(this).apply {
            fitsSystemWindows = true
            addView(col, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        })
        show()
        field.requestFocus()
    }

    override fun onStop() {
        super.onStop()
        field.setText("") // nothing typed here outlives the screen
    }

    private fun arrow(deg: Double): String {
        val a = ((Math.round(deg / 45.0).toInt() % 8) + 8) % 8
        return arrayOf("right →", "up-right ↗", "up ↑", "up-left ↖", "left ←", "down-left ↙", "down ↓", "down-right ↘")[a]
    }

    private fun build(engine: Engine): List<Step> {
        val keys = try { engine.keys("base") } catch (e: Exception) { return emptyList() }
        val out = ArrayList<Step>()
        val letters = keys.filter { it.label.length == 1 && it.label[0].isLetter() }
        val tapKey = letters.firstOrNull { it.label == "e" } ?: letters.firstOrNull()
        if (tapKey != null) {
            val c = tapKey.label
            out.add(Step("Tap a key", "Tap the key marked “$c”. One quick touch types its main character.") { it.contains(c, true) })
        }
        // A flick: a key with a dart that types one visible character other than a letter on the key itself.
        var flick: Triple<String, String, Double>? = null
        loop@ for (k in keys) {
            if (k.label.length != 1) continue
            for (d in k.darts) {
                if (d.label.length == 1 && d.label != k.label && !d.label[0].isWhitespace()) { flick = Triple(k.label, d.label, d.angle); break@loop }
            }
        }
        flick?.let { (key, typed, angle) ->
            out.add(Step("Flick for another character", "Put your thumb on “$key”, then flick it ${arrow(angle)} and lift. That types “$typed”. The small characters on the keys show where each flick goes.") { it.contains(typed) })
        }
        // Swiping needs every letter of the practice word on the keyboard.
        val have = letters.map { it.label.lowercase() }.toSet()
        val word = listOf("the", "and", "you").firstOrNull { w -> w.all { it.toString() in have } }
        if (word != null) {
            out.add(Step("Swipe a word", "Without lifting, drag your thumb across the keys of “$word” in order, then lift. A slow, steady move is a word; a quick move is a flick. Suggestions appear if the word list knows it.") { it.contains(word, true) })
            out.add(Step("Fix a wrong word", "If the wrong word came out, hold a space key until a menu opens around your thumb, then slide to a better word. Try it now, or skip.", null))
        }
        out.add(Step("Hold space for the menu", "Hold a space key. The menu offers Fit, to move and turn the keyboard to suit your thumb, and Settings. You can always reach them from the ErgoKey app too.", null))
        return out
    }

    private fun show() {
        if (steps.isEmpty()) {
            count.text = ""; heading.text = "Nothing to practise"; body.text = "This keyboard has no letter keys to learn from."
            return
        }
        if (index >= steps.size) {
            count.text = "All done"; heading.text = "You are set"; body.text = "Adjust the fit from the ErgoKey app or the space-key menu whenever your grip changes."
            skip.visibility = View.GONE
            return
        }
        val s = steps[index]
        count.text = "STEP ${index + 1} OF ${steps.size}"
        heading.text = s.title
        body.text = s.body
        skip.text = if (s.done == null) "Next" else "Skip step"
        field.setText("") // each step starts with an empty field, so the check looks at what this step typed
    }

    private fun check() {
        if (index >= steps.size) return
        val done = steps[index].done ?: return
        if (done(field.text?.toString().orEmpty())) next()
    }

    private fun next() {
        index++
        show()
    }
}

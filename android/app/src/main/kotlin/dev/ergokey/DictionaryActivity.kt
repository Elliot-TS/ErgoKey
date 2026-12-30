package dev.ergokey

import android.app.Activity
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.ViewGroup
import android.view.WindowInsetsController
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import uniffi.ergokey_ffi.Words

/**
 * The personal dictionary (decision 0011): every word the keyboard was taught, with a way to remove one, add one or
 * clear the list. The words stay on this phone; nothing here goes anywhere.
 */
class DictionaryActivity : Activity() {
    private lateinit var ui: Ui
    private lateinit var list: LinearLayout
    private lateinit var count: TextView
    private lateinit var message: TextView
    private lateinit var clearButton: android.widget.Button
    private lateinit var input: EditText
    private val checker = Words("") // only used to check a word before it is kept
    private var confirmClear = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val theme = Prefs.theme(this)
        ui = Ui(this, theme)
        window.setBackgroundDrawable(ColorDrawable(theme.background))
        window.insetsController?.setSystemBarsAppearance(
            if (theme.dark) 0 else WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS,
            WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS,
        )
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(ui.dp(14), ui.dp(10), ui.dp(14), ui.dp(28)) }
        col.addView(ui.text("Personal dictionary", 24f, theme.text, true).apply { isAccessibilityHeading = true }, ui.lp(top = 6, bottom = 4))
        col.addView(
            ui.text("Words you taught the keyboard, so a swipe can find them. They stay on this phone: ErgoKey has no network access and leaves this list out of backups.", 13f, theme.textDim),
            ui.lp(bottom = 12),
        )

        val add = ui.card()
        input = EditText(this).apply {
            hint = "A word to add"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            setTextColor(theme.text); setHintTextColor(theme.textDim)
            textSize = 16f
            isSingleLine = true
        }
        add.addView(input, ui.lp())
        message = ui.text("", 12f, theme.textDim).apply { accessibilityLiveRegion = android.view.View.ACCESSIBILITY_LIVE_REGION_POLITE }
        add.addView(message, ui.lp(top = 4))
        add.addView(ui.button("Add word", true) { addTyped() }, ui.lp(top = 8))
        col.addView(add, ui.lp(bottom = 12))

        count = ui.section("")
        col.addView(count, ui.lp())
        list = ui.card()
        col.addView(list, ui.lp(bottom = 12))
        clearButton = ui.button("Clear the whole list") { clearAll() }
        col.addView(clearButton, ui.lp(top = 4))
        refresh()
        setContentView(ScrollView(this).apply {
            fitsSystemWindows = true
            addView(col, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        })
    }

    private fun addTyped() {
        val w = input.text.toString().trim().lowercase(java.util.Locale.ROOT).replace('\u2019', '\'')
        val existing = PersonalDictionary.words(this)
        when {
            w.isEmpty() -> return
            !checker.canKeep(w) -> message.text = "Use 2 to 32 lowercase letters, with at most one apostrophe inside."
            w in existing -> message.text = "\u201C$w\u201D is already in the list."
            existing.size >= PersonalDictionary.MAX_WORDS ->
                message.text = "The list is full (${PersonalDictionary.MAX_WORDS} words). Remove one first."
            PersonalDictionary.add(this, checker, w) -> { message.text = "Added “$w”."; input.setText("") }
            else -> message.text = "That word could not be saved."
        }
        refresh()
    }

    private fun clearAll() {
        if (!confirmClear) {
            confirmClear = true
            clearButton.text = "Tap again to clear every word"
            clearButton.announceForAccessibility("Tap again to clear every word")
            return
        }
        PersonalDictionary.clear(this, null)
        message.text = "The list is empty."
        refresh()
    }

    override fun onPause() {
        super.onPause()
        confirmClear = false
        clearButton.text = "Clear the whole list"
    }

    private fun refresh() {
        confirmClear = false
        clearButton.text = "Clear the whole list"
        val words = PersonalDictionary.words(this)
        count.text = "${words.size} of ${PersonalDictionary.MAX_WORDS} words".uppercase(java.util.Locale.ROOT)
        clearButton.isEnabled = words.isNotEmpty()
        clearButton.alpha = if (words.isEmpty()) 0.55f else 1f
        list.removeAllViews()
        if (words.isEmpty()) {
            list.addView(ui.text("No words yet. Swipe a word, delete it and type the word you meant: the keyboard offers to keep it. Or add one above.", 13f, Prefs.theme(this).textDim))
            return
        }
        for (w in words.asReversed()) { // newest first
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
            row.addView(ui.text(w, 16f), LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            row.addView(
                ui.button("Remove") { PersonalDictionary.remove(this, null, w); message.text = "Removed \u201C$w\u201D."; refresh() }.apply { contentDescription = "Remove $w" },
                LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT),
            )
            list.addView(row, ui.lp(top = 2, bottom = 2))
        }
    }
}

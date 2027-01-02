package dev.ergokey

import android.inputmethodservice.InputMethodService
import android.text.InputType
import android.util.Log
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import uniffi.ergokey_ffi.Engine
import uniffi.ergokey_ffi.Output
import uniffi.ergokey_ffi.Words
import java.text.Normalizer

/** The system keyboard. Decisions about touches live in the Rust core; this commits text. */
class ErgoKeyService : InputMethodService() {
    private var shiftState = false
    private var shift: Boolean
        get() = shiftState
        set(v) {
            shiftState = v
            view?.shifted = v
        }
    private var layoutFile = LayoutStore.BUNDLED[0]
    private var mappingStamp = ""
    private var manualShift = false
    /** Shift stays on after letters until shift is pressed again. */
    private var capsLock = false
    private var lastCursor = -1 // where the cursor sat after the last swiped word, once the editor reports it

    // The word the last swipe typed, so backspace and the menu fan can replace it.
    private var lastWord: String? = null
    private var lastCandidates: List<String> = emptyList()
    private var lastCapitalised = false
    private var lastLead = ""
    private var dictionaryStamp = 0L

    // Learning a word: armed when a swipe is deleted, it follows the letters typed next (in memory only) and, when
    // the word ends, offers to keep it if neither the word list nor the dictionary has it. Never in fields that
    // block word features, and it gives up after a while or on anything but typing.
    private var learnArmedAt = 0L
    private val learnBuf = StringBuilder()
    private val learning get() = learnArmedAt != 0L
    private var learnSkip = 0
    private var lastShiftBefore = false
    private var field = FieldKind.SAFE
    private var view: KeyboardView? = null

    private val words: Words? by lazy {
        try {
            Words(assets.open("en.txt").bufferedReader().use { it.readText() }).also { PersonalDictionary.load(this, it) }
        } catch (e: Exception) {
            Log.e(TAG, "cannot load the word list", e)
            null
        }
    }

    private fun loadEngine(name: String): Engine? = try {
        LayoutStore.newEngine(this, name, words)
    } catch (e: Exception) {
        Log.e(TAG, "cannot load layout $name", e)
        null
    }

    /** The chosen mapping plus a stamp of the user's mapping files, so an edit of the mapping in use reloads the keyboard. */
    private fun currentMappingStamp() = Prefs.mapping(this, layoutFile) + "#" + LayoutStore.userStamp(this, layoutFile)

    override fun onCreateInputView(): View {
        layoutFile = Prefs.layoutFile(this)
        val engine = loadEngine(layoutFile)
            ?: loadEngine(LayoutStore.BUNDLED[0].also { layoutFile = it; Prefs.setLayoutFile(this, it) })
            ?: error("bundled layout QWERTY.json is unusable")
        mappingStamp = currentMappingStamp() // after a fallback the layout may have changed
        return KeyboardView(this, engine, Prefs.screenWidthMm(this), ::onOutput, ::onWord, host).also {
            it.secure = field.secure // the view is rebuilt on rotation, folding, theme change
            it.strokesEnabled = field.wordFeatures && Prefs.swipeTyping(this)
            it.shifted = shift
            view = it
            applySettings()
        }
    }

    /** Copy the saved settings into the view. */
    private fun applySettings() {
        val v = view ?: return
        v.theme = Prefs.theme(this)
        v.holdMs = Prefs.holdMs(this)
        v.leftHanded = Prefs.leftHanded(this)
        v.fit = Prefs.fit(this, v.leftHanded, layoutFile)
        v.hintSize = Prefs.hintSize(this)
        v.haptics = Prefs.haptics(this)
        v.showTrail = Prefs.trail(this)
        v.showPreview = Prefs.preview(this)
        v.showHints = Prefs.hints(this)
        v.strokeMs = Prefs.strokeMs(this).toDouble()
    }

    /** What the keyboard's menu fan can ask of the app. */
    private val host = object : MenuHost {
        override fun openSettings() = open(MainActivity::class.java)
        override fun openFit() = open(FitActivity::class.java)
        override fun chooseWord(i: Int, variant: Int) = pickCandidate(i, variant)
    }

    private fun open(activity: Class<*>) {
        startActivity(android.content.Intent(this, activity).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    override fun onStartInputView(info: EditorInfo?, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        clearSwipe() // candidates and the remembered word never carry into another field or a restart
        stopLearning()
        view?.hideNotice()
        selecting = info != null && info.initialSelStart != info.initialSelEnd
        field = FieldKind.of(info)
        val stamp = PersonalDictionary.stamp(this)
        if (stamp != dictionaryStamp) {
            dictionaryStamp = stamp
            words?.let { PersonalDictionary.load(this, it) }
        }
        if (Prefs.layoutFile(this) != layoutFile || currentMappingStamp() != mappingStamp) {
            setInputView(onCreateInputView()) // the settings screen changed the layout
        }
        view?.setScreenWidthMm(Prefs.screenWidthMm(this))
        applySettings()
        view?.secure = field.secure
        view?.strokesEnabled = field.wordFeatures && Prefs.swipeTyping(this)
        if (!restarting) {
            shift = false
            manualShift = false
            capsLock = false
            clearSwipe()
            view?.resetLayer()
            if (field.numeric) view?.showLayer("numeric")
            refreshShift()
        }
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        super.onFinishInputView(finishingInput)
        clearSwipe()
        stopLearning()
        view?.hideNotice()
    }

    /** Anything that moves the cursor or selects text other than our own word commit ends the word memory. */
    override fun onUpdateSelection(
        oldSelStart: Int, oldSelEnd: Int, newSelStart: Int, newSelEnd: Int, candidatesStart: Int, candidatesEnd: Int,
    ) {
        super.onUpdateSelection(oldSelStart, oldSelEnd, newSelStart, newSelEnd, candidatesStart, candidatesEnd)
        selecting = newSelStart != newSelEnd
        if (learning) {
            // The cursor jumping or a selection means the person moved elsewhere: stop following their typing.
            if (learnSkip > 0) learnSkip-- else if (selecting || Math.abs(newSelStart - oldSelStart) > 1) stopLearning()
        }
        if (lastWord == null) return
        if (newSelStart != newSelEnd) {
            clearSwipe()
        } else if (lastCursor < 0) {
            lastCursor = newSelStart
        } else if (newSelStart != lastCursor) {
            clearSwipe()
        }
    }

    override fun onFinishInput() {
        super.onFinishInput()
        field = FieldKind.SAFE // until the next field says otherwise
        clearSwipe()
        stopLearning()
        view?.secure = true
        view?.strokesEnabled = false
    }

    /**
     * A swiped word: type the best candidate and keep the others for the menu fan. A space goes before the
     * word when a word or punctuation precedes it, never after, so punctuation can follow the word.
     */
    private fun onWord(candidates: List<String>) {
        if (!field.wordFeatures || candidates.isEmpty()) return
        stopLearning()
        val ic = currentInputConnection ?: return
        val before = shift
        // One batch, so the editor reports a single cursor change for the space and the word.
        ic.beginBatchEdit()
        try {
            val lead = needsSpaceBefore()
            if (lead.isNotEmpty()) {
                ic.commitText(lead, 1)
                refreshShift() // a sentence end followed by the space now asks for a capital
            }
            commitWord(candidates, 0, shift, lead, before)
        } finally {
            ic.endBatchEdit()
        }
    }

    /**
     * Whether a swiped word needs a space in front of it. At most two characters before the cursor
     * are read: the second only to tell an opening quote (`"word`) from a closing one (`"word" and`).
     */
    private fun needsSpaceBefore(): String {
        val two = Prefs.twoSpaces(this)
        val before = currentInputConnection?.getTextBeforeCursor(if (two) 3 else 2, 0)?.toString().orEmpty()
        val c = before.lastOrNull() ?: return ""
        if (c.isWhitespace()) return "" // a lone space after a full stop is an abbreviation: leave it
        val sp = if (two && c in SENTENCE_END) "  " else " "
        if (c == '"' || c == '\'') {
            val prev = before.dropLast(1).lastOrNull()
            return if (prev != null && !prev.isWhitespace() && prev !in NO_SPACE_AFTER) (if (two && prev in SENTENCE_END) "  " else " ") else ""
        }
        return if (c !in NO_SPACE_AFTER) sp else ""
    }

    private fun commitWord(candidates: List<String>, index: Int, capitalise: Boolean, lead: String, shiftBefore: Boolean, text: String? = null) {
        val ic = currentInputConnection ?: return
        var w = text ?: candidates[index]
        if (capitalise) w = w.replaceFirstChar { it.uppercase() }
        val text = lead + w
        ic.commitText(w, 1)
        lastWord = text
        lastLead = lead
        lastCandidates = candidates
        lastCapitalised = capitalise
        lastShiftBefore = shiftBefore
        lastCursor = -1
        view?.setCandidates(candidates)
        if (capsLock) {
            shift = true
            manualShift = true
        } else {
            shift = false
            manualShift = false
            refreshShift()
        }
    }

    /**
     * The menu fan chose a candidate: swap the swiped word for it, as the engine gave it (a sentence start is still
     * capitalised), capitalised or in upper case. Only a form of one
     * of the engine's own candidates can be typed, never text from outside.
     */
    private fun pickCandidate(i: Int, variant: Int = 0) {
        val ic = currentInputConnection ?: return
        val prev = lastWord ?: return
        if (!field.wordFeatures || i !in lastCandidates.indices || !endsBeforeCursor(ic, prev)) return
        // Remove the word but leave its leading space in place, then put the chosen word after it.
        ic.beginBatchEdit()
        try {
            ic.deleteSurroundingText(prev.length - lastLead.length, 0)
            // The candidate list itself stays as the engine gave it; only the typed text takes the chosen form.
            val w = lastCandidates[i]
            val text = when (variant) {
                1 -> w.replaceFirstChar { it.titlecase(java.util.Locale.ROOT) }
                2 -> w.uppercase(java.util.Locale.ROOT)
                else -> null
            }
            commitWord(lastCandidates, i, lastCapitalised, lastLead, lastShiftBefore, text)
        } finally {
            ic.endBatchEdit()
        }
    }

    /** Whether the text just before the cursor is exactly `s` (only ever our own committed word). */
    private fun endsBeforeCursor(ic: android.view.inputmethod.InputConnection, s: String) =
        ic.getTextBeforeCursor(s.length, 0)?.toString() == s

    private fun stopLearning() {
        learnArmedAt = 0L
        learnSkip = 0
        learnBuf.setLength(0)
    }

    /** Follows what is typed after a deleted swipe. Called before the output is carried out. */
    private fun learn(out: Output) {
        if (!learning) return
        if (!field.wordFeatures || !Prefs.learnWords(this) || System.currentTimeMillis() - learnArmedAt > LEARN_WINDOW_MS) return stopLearning()
        when (out) {
            is Output.Shift -> Unit
            is Output.Backspace -> if (learnBuf.isNotEmpty()) learnBuf.setLength(learnBuf.length - 1) else stopLearning()
            is Output.Text -> {
                val t = out.text
                val c = t.singleOrNull()
                if (c != null && c.code < 128 && (c.isLetter() || (c == '\'' && learnBuf.isNotEmpty()))) {
                    if (learnBuf.length >= 32) stopLearning() else learnBuf.append(c.lowercaseChar())
                } else if (c != null && c.code < 128 && !c.isLetterOrDigit()) {
                    // A space, punctuation or newline ends the word.
                    val word = learnBuf.toString().trimEnd('\'')
                    stopLearning()
                    keepWord(word)
                } else {
                    stopLearning() // a digit, an accented letter or a longer text: not a plain word
                }
            }
            else -> stopLearning()
        }
    }

    private fun keepWord(word: String) {
        val w = words ?: return
        if (word.length < 2 || !w.canKeep(word) || w.knows(word)) return
        if (!PersonalDictionary.add(this, w, word)) return
        dictionaryStamp = PersonalDictionary.stamp(this)
        view?.showNotice("\u201C$word\u201D added") {
            PersonalDictionary.remove(this, w, word)
            dictionaryStamp = PersonalDictionary.stamp(this)
        }
    }

    private fun clearSwipe() {
        lastWord = null
        lastCandidates = emptyList()
        lastCursor = -1
        view?.setCandidates(emptyList())
    }

    /** Capitalise the next letter when the field asks for it (sentence start and so on). */
    private fun refreshShift() {
        if (manualShift) return // the user pressed shift: keep it until a letter is typed
        val ic = currentInputConnection ?: return
        val info = currentInputEditorInfo ?: return
        // Only text fields have capitalisation flags: in a number field the same bit means "decimal".
        val isText = (info.inputType and android.text.InputType.TYPE_MASK_CLASS) == android.text.InputType.TYPE_CLASS_TEXT
        shift = isText && !field.secure && Prefs.autoCapitalise(this) && ic.getCursorCapsMode(info.inputType) != 0
        // With two spaces after a sentence, a single space after a full stop (an abbreviation) is not a sentence end.
        if (shift && field.wordFeatures && Prefs.twoSpaces(this)) {
            val b = ic.getTextBeforeCursor(3, 0)?.toString().orEmpty()
            val n = b.length
            if (n >= 2 && b[n - 1] == ' ' && b[n - 2] in SENTENCE_END && (n < 3 || !b[n - 3].isWhitespace())) shift = false
        }
    }

    private fun onOutput(out: Output) {
        val ic = currentInputConnection ?: return
        learn(out)
        if (out !is Output.Shift && out !is Output.Backspace && out !is Output.DeleteWord) clearSwipe()
        when (out) {
            is Output.Text -> {
                if (out.text == "\n") {
                    enter()
                } else if (!doubleSpace(ic, out.text)) {
                    val t = if (shift && out.text.length == 1) out.text.uppercase() else out.text
                    ic.commitText(t, 1)
                }
                if (capsLock) {
                    shift = true
                    manualShift = true
                } else {
                    shift = false
                    manualShift = false
                    refreshShift()
                }
            }
            is Output.Accent -> accent(out.mark, out.text)
            is Output.Backspace -> backspace()
            is Output.DeleteWord -> deleteWord()
            is Output.Shift -> {
                shift = !shift
                manualShift = shift
                capsLock = false
            }
            is Output.Command -> command(out.name)
            is Output.Cursor -> {
                cursor(out.name)
                refreshShift()
            }
            is Output.SwitchLayer, is Output.Menu, is Output.Nothing -> Unit
        }
    }

    /** Enter performs the field's action (Search, Go, Send, Done) when it has one, else a newline. */
    private fun enter() {
        val info = currentInputEditorInfo
        val action = (info?.imeOptions ?: 0) and EditorInfo.IME_MASK_ACTION
        val multiLine = ((info?.inputType ?: 0) and InputType.TYPE_TEXT_FLAG_MULTI_LINE) != 0
        val noEnterAction = ((info?.imeOptions ?: 0) and EditorInfo.IME_FLAG_NO_ENTER_ACTION) != 0
        if (!multiLine && !noEnterAction &&
            action != EditorInfo.IME_ACTION_NONE && action != EditorInfo.IME_ACTION_UNSPECIFIED
        ) {
            currentInputConnection?.performEditorAction(action)
        } else {
            sendDownUp(KeyEvent.KEYCODE_ENTER)
        }
    }

    private fun backspace() {
        val ic = currentInputConnection ?: return
        val prev = lastWord
        if (prev != null && field.wordFeatures && endsBeforeCursor(ic, prev)) {
            // Right after a swipe, backspace removes the whole word and its space, and restores shift.
            ic.deleteSurroundingText(prev.length, 0)
            val before = lastShiftBefore
            clearSwipe()
            stopLearning()
            if (Prefs.learnWords(this)) {
                learnArmedAt = System.currentTimeMillis()
                learnSkip = 1 // the editor's report of this very deletion
            }
            shift = before || capsLock
            return
        }
        clearSwipe()
        // A real delete key press: the editor deletes the selection, or one whole character
        // (emoji included). The keyboard never reads the selected text.
        sendDownUp(KeyEvent.KEYCODE_DEL)
        refreshShift()
    }

    /**
     * Two spaces in a row after a letter or digit become a full stop and a space (a setting). Reads the two characters
     * before the cursor, only where word features are allowed. True if it handled the space.
     */
    private fun doubleSpace(ic: android.view.inputmethod.InputConnection, typed: String): Boolean {
        if (typed != " " || selecting || !field.wordFeatures || !Prefs.doubleSpacePeriod(this)) return false
        val before = ic.getTextBeforeCursor(2, 0)?.toString() ?: return false
        if (before.length != 2 || before[1] != ' ' || !before[0].isLetterOrDigit()) return false
        ic.deleteSurroundingText(1, 0)
        ic.commitText(if (Prefs.twoSpaces(this)) ".  " else ". ", 1)
        return true
    }

    /**
     * Hands over to another input method for dictation. Which one: the one chosen in settings, else the first enabled
     * method that declares a voice subtype, else the system's keyboard picker so the person can choose (voice apps
     * such as Whisper+ are keyboards that do not always say they are voice). ErgoKey itself never records or
     * handles audio and holds no audio permission; the other input method does all of that.
     */
    private fun voiceInput() {
        val imm = getSystemService(INPUT_METHOD_SERVICE) as? android.view.inputmethod.InputMethodManager ?: return
        val others = imm.enabledInputMethodList.filter { it.packageName != packageName }
        val chosen = Prefs.voiceIme(this)
        val target = others.firstOrNull { it.id == chosen }
            ?: others.firstOrNull { m -> imm.getEnabledInputMethodSubtypeList(m, true).any { it.mode.equals("voice", ignoreCase = true) } }
        if (target != null) {
            val voice = imm.getEnabledInputMethodSubtypeList(target, true).firstOrNull { it.mode.equals("voice", ignoreCase = true) }
            try {
                if (voice != null) switchInputMethod(target.id, voice) else switchInputMethod(target.id)
                return
            } catch (_: Exception) {
                // fall through to the picker
            }
        }
        val off = imm.inputMethodList.filter { it.packageName != packageName && it !in others }
        val text = when {
            target != null -> "Could not switch to ${target.loadLabel(packageManager)}."
            others.isEmpty() && off.isNotEmpty() -> "Turn on ${off.first().loadLabel(packageManager)} in the keyboard settings to use it for voice."
            others.isEmpty() -> "No other keyboard is installed. Install a voice input and turn it on in the keyboard settings."
            else -> "Choose your voice input. Pick it once in ErgoKey settings (Voice input) to make this one tap."
        }
        android.widget.Toast.makeText(this, text, android.widget.Toast.LENGTH_LONG).show()
        if (others.isNotEmpty()) {
            imm.showInputMethodPicker()
        } else if (off.isNotEmpty()) {
            startActivity(android.content.Intent(android.provider.Settings.ACTION_INPUT_METHOD_SETTINGS).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    /** The editor and keyboard commands a key can be set to. The editor itself acts; the keyboard reads nothing. */
    private fun command(name: String) {
        val ic = currentInputConnection
        when (name) {
            "selectAll" -> ic?.performContextMenuAction(android.R.id.selectAll)
            "cut" -> ic?.performContextMenuAction(android.R.id.cut)
            "copy" -> ic?.performContextMenuAction(android.R.id.copy)
            "paste" -> ic?.performContextMenuAction(android.R.id.paste)
            "undo" -> ic?.performContextMenuAction(android.R.id.undo)
            "redo" -> ic?.performContextMenuAction(android.R.id.redo)
            "capsLock" -> {
                capsLock = !capsLock
                shift = capsLock
                manualShift = capsLock
                if (!capsLock) refreshShift()
            }
            "nextKeyboard" -> if (!switchToNextInputMethod(false)) {
                (getSystemService(INPUT_METHOD_SERVICE) as? android.view.inputmethod.InputMethodManager)?.showInputMethodPicker()
            }
            "hideKeyboard" -> requestHideSelf(0)
            "voiceInput" -> voiceInput()
        }
    }

    /** True while the editor reports a selection (the keyboard learns this from the editor, never by reading the text). */
    private var selecting = false

    /**
     * Delete the word before the cursor, whether it was swiped or typed: the spaces just before the cursor and the run of
     * non-space characters before them. Right after a swipe that is the swipe's own undo. With a selection, or in a
     * field that does not allow word features (password, no-learning, unknown: the keyboard reads nothing there), it is a plain backspace. It looks at no more than [MAX_WORD_SCAN]
     * characters before the cursor, only to find where the word starts, and keeps none of it; a longer word loses only its
     * last [MAX_WORD_SCAN] characters per hold.
     */
    private fun deleteWord() {
        val ic = currentInputConnection ?: return
        val prev = lastWord
        if (prev != null && field.wordFeatures && endsBeforeCursor(ic, prev)) {
            backspace()
            return
        }
        clearSwipe()
        if (selecting || !field.wordFeatures) {
            sendDownUp(KeyEvent.KEYCODE_DEL)
            refreshShift()
            return
        }
        val before = ic.getTextBeforeCursor(MAX_WORD_SCAN, 0)?.toString().orEmpty()
        var end = before.length
        while (end > 0 && before[end - 1].isWhitespace()) end--
        var start = end
        while (start > 0 && !before[start - 1].isWhitespace()) start--
        if (before.isEmpty()) sendDownUp(KeyEvent.KEYCODE_DEL) else ic.deleteSurroundingText(before.length - start, 0)
        refreshShift()
    }

    /**
     * Combine the mark with a preceding letter if they form one character, else insert the mark's text. If the mark
     * comes after a letter and a space, the setting "a mark replaces the space" removes that space and types the mark
     * as itself, so letter and mark can sit side by side (e, space, ` gives e`). With decorations off, a mark just types
     * itself and nothing is read.
     */
    private fun accent(mark: String, text: String) {
        val ic = currentInputConnection ?: return
        // Never read the text of a password or unknown field: there the mark just types its own text.
        if (field.secure || !Prefs.decorations(this)) {
            ic.commitText(text, 1)
            return
        }
        val eats = Prefs.markEatsSpace(this)
        val before = ic.getTextBeforeCursor(if (eats) 2 else 1, 0)?.toString().orEmpty()
        if (before.isNotEmpty() && before.last().isLetter()) {
            val combined = Normalizer.normalize(before.last() + mark, Normalizer.Form.NFC)
            if (combined.length == 1) {
                ic.deleteSurroundingText(1, 0)
                ic.commitText(combined, 1)
                return
            }
        }
        if (eats && before.length == 2 && before[1] == ' ' && before[0].isLetter()) {
            ic.deleteSurroundingText(1, 0)
            ic.commitText(text, 1)
            return
        }
        ic.commitText(text, 1)
    }

    private fun cursor(name: String) {
        val code = when (name) {
            "left" -> KeyEvent.KEYCODE_DPAD_LEFT
            "right" -> KeyEvent.KEYCODE_DPAD_RIGHT
            "up" -> KeyEvent.KEYCODE_DPAD_UP
            "down" -> KeyEvent.KEYCODE_DPAD_DOWN
            "home" -> KeyEvent.KEYCODE_MOVE_HOME
            "end" -> KeyEvent.KEYCODE_MOVE_END
            "pageUp" -> KeyEvent.KEYCODE_PAGE_UP
            "pageDown" -> KeyEvent.KEYCODE_PAGE_DOWN
            else -> return
        }
        sendDownUp(code)
    }

    private fun sendDownUp(code: Int) {
        val ic = currentInputConnection ?: return
        val flags = KeyEvent.FLAG_SOFT_KEYBOARD or KeyEvent.FLAG_KEEP_TOUCH_MODE
        val t = System.currentTimeMillis()
        ic.sendKeyEvent(KeyEvent(t, t, KeyEvent.ACTION_DOWN, code, 0, 0, -1, 0, flags))
        ic.sendKeyEvent(KeyEvent(t, t, KeyEvent.ACTION_UP, code, 0, 0, -1, 0, flags))
    }

    private companion object {
        const val TAG = "ErgoKey"
        /** How much text before the cursor delete-word looks at, in characters. */
        const val MAX_WORD_SCAN = 64
        /** After these, a swiped word follows directly (opening brackets and quotes, joiners). */
        const val LEARN_WINDOW_MS = 30_000L
        const val SENTENCE_END = ".!?"
        const val NO_SPACE_AFTER = "([{\u201C\u2018\u00BF\u00A1/\\-@#$"
    }
}

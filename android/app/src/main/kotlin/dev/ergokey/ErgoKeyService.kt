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
    private var shift = false
    private var field = FieldKind.SAFE
    private var view: KeyboardView? = null

    private val words: Words? by lazy {
        try {
            Words(assets.open("en.txt").bufferedReader().use { it.readText() })
        } catch (e: Exception) {
            Log.e(TAG, "cannot load the word list", e)
            null
        }
    }

    private fun loadEngine(name: String): Engine? = try {
        Engine(assets.open(name).bufferedReader().use { it.readText() }, words)
    } catch (e: Exception) {
        Log.e(TAG, "cannot load layout $name", e)
        null
    }

    override fun onCreateInputView(): View {
        val engine = loadEngine("QWERTY.json") ?: error("bundled layout QWERTY.json is unusable")
        return KeyboardView(this, engine, Prefs.screenWidthMm(this), ::onOutput, ::onWord).also {
            it.secure = field.secure // the view is rebuilt on rotation, folding, theme change
            it.strokesEnabled = field.wordFeatures
            view = it
        }
    }

    override fun onStartInputView(info: EditorInfo?, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        view?.setScreenWidthMm(Prefs.screenWidthMm(this))
        field = FieldKind.of(info)
        view?.secure = field.secure
        view?.strokesEnabled = field.wordFeatures
        if (!restarting) {
            shift = false
            view?.resetLayer()
        }
    }

    override fun onFinishInput() {
        super.onFinishInput()
        field = FieldKind.SAFE // until the next field says otherwise
        view?.secure = true
        view?.strokesEnabled = false
    }

    /** A swiped word: type the best candidate and a space. */
    private fun onWord(candidates: List<String>) {
        val ic = currentInputConnection ?: return
        if (!field.wordFeatures || candidates.isEmpty()) return
        var w = candidates[0]
        if (shift) {
            w = w.replaceFirstChar { it.uppercase() }
            shift = false
        }
        ic.commitText("$w ", 1)
    }

    private fun onOutput(out: Output) {
        val ic = currentInputConnection ?: return
        when (out) {
            is Output.Text -> {
                if (out.text == "\n") {
                    enter()
                } else {
                    val t = if (shift && out.text.length == 1) out.text.uppercase() else out.text
                    ic.commitText(t, 1)
                }
                if (shift) shift = false
            }
            is Output.Accent -> accent(out.mark, out.text)
            is Output.Backspace -> backspace()
            is Output.Shift -> shift = !shift
            is Output.Cursor -> cursor(out.name)
            is Output.SwitchLayer, is Output.Nothing -> Unit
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
        // A real delete key press: the editor deletes the selection, or one whole character
        // (emoji included). The keyboard never reads the selected text.
        sendDownUp(KeyEvent.KEYCODE_DEL)
    }

    /** Combine the mark with a preceding letter if they form one character, else insert the mark's text. */
    private fun accent(mark: String, text: String) {
        val ic = currentInputConnection ?: return
        val before = ic.getTextBeforeCursor(1, 0)?.toString().orEmpty()
        if (before.isNotEmpty() && before.last().isLetter()) {
            val combined = Normalizer.normalize(before + mark, Normalizer.Form.NFC)
            if (combined.length == 1) {
                ic.deleteSurroundingText(1, 0)
                ic.commitText(combined, 1)
                return
            }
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
    }
}

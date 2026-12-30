package dev.ergokey

import android.inputmethodservice.InputMethodService
import android.view.KeyEvent
import android.view.View
import uniffi.ergokey_ffi.Output

/** The system keyboard. Decisions about touches live in the Rust core; this commits text. */
class ErgoKeyService : InputMethodService() {
    private var shift = false

    override fun onCreateInputView(): View {
        val json = assets.open("QWERTY.json").bufferedReader().use { it.readText() }
        return KeyboardView(this, json, ::onOutput)
    }

    private fun onOutput(out: Output) {
        val ic = currentInputConnection ?: return
        when (out) {
            is Output.Text -> {
                val t = if (shift && out.text.length == 1) out.text.uppercase() else out.text
                if (out.text == "\n") sendDownUp(KeyEvent.KEYCODE_ENTER) else ic.commitText(t, 1)
                if (shift && out.text.length == 1) shift = false
            }
            is Output.Backspace -> ic.deleteSurroundingText(1, 0)
            is Output.Shift -> shift = !shift
            is Output.Cursor -> cursor(out.name)
            is Output.Accent, is Output.SwitchLayer, is Output.Nothing -> Unit
        }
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
        ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
        ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
    }
}

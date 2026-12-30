package dev.ergokey

import android.text.InputType
import android.view.inputmethod.EditorInfo

/**
 * What kind of field the keyboard is typing into, decided once per field.
 * [secure] fields (passwords) get no key highlights, no swipe, no suggestions and no recording,
 * so a screen recording or a shoulder surfer sees as little as possible (decision 0005).
 * [incognito] fields (the app asked for no learning or no suggestions) get no suggestions and
 * no recording either, but keys still light up.
 * Anything unknown is treated as secure.
 */
data class FieldKind(val secure: Boolean, val incognito: Boolean) {
    /** Swipe, suggestions and recording are allowed only when neither flag is set. */
    val wordFeatures: Boolean get() = !secure && !incognito

    companion object {
        /** Used when there is no field, or the field is not known yet. */
        val SAFE = FieldKind(secure = true, incognito = true)

        fun of(info: EditorInfo?): FieldKind {
            if (info == null) return SAFE
            val cls = info.inputType and InputType.TYPE_MASK_CLASS
            val variation = info.inputType and InputType.TYPE_MASK_VARIATION
            val secure = when (cls) {
                InputType.TYPE_CLASS_TEXT -> variation == InputType.TYPE_TEXT_VARIATION_PASSWORD ||
                    variation == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD ||
                    variation == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD
                InputType.TYPE_CLASS_NUMBER -> variation == InputType.TYPE_NUMBER_VARIATION_PASSWORD
                else -> false
            }
            val noLearning = (info.imeOptions and EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING) != 0
            val noSuggestions = cls == InputType.TYPE_CLASS_TEXT &&
                (info.inputType and InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS) != 0
            return FieldKind(secure = secure, incognito = secure || noLearning || noSuggestions)
        }
    }
}

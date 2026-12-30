package dev.ergokey

import android.text.InputType
import android.view.inputmethod.EditorInfo

/**
 * What kind of field the keyboard is typing into, decided once per field.
 * [secure] fields (passwords) get no key highlights, no swipe, no suggestions and no recording,
 * so a screen recording or a shoulder surfer sees as little as possible (decision 0005).
 * [incognito] fields (the app asked for no learning) get no suggestions and no recording either.
 */
data class FieldKind(val secure: Boolean, val incognito: Boolean) {
    /** Swipe, suggestions and recording are allowed only when neither flag is set. */
    val wordFeatures: Boolean get() = !secure && !incognito

    companion object {
        val DEFAULT = FieldKind(secure = false, incognito = false)

        fun of(info: EditorInfo?): FieldKind {
            if (info == null) return FieldKind(secure = true, incognito = true) // unknown field: be careful
            val cls = info.inputType and InputType.TYPE_MASK_CLASS
            val variation = info.inputType and InputType.TYPE_MASK_VARIATION
            val textPassword = cls == InputType.TYPE_CLASS_TEXT && variation in setOf(
                InputType.TYPE_TEXT_VARIATION_PASSWORD,
                InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD,
                InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD,
            )
            val numberPassword = cls == InputType.TYPE_CLASS_NUMBER && variation == InputType.TYPE_NUMBER_VARIATION_PASSWORD
            val secure = textPassword || numberPassword
            val noLearning = (info.imeOptions and EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING) != 0
            val noSuggestions = cls == InputType.TYPE_CLASS_TEXT &&
                (info.inputType and InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS) != 0 &&
                variation == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
            return FieldKind(secure = secure, incognito = secure || noLearning || noSuggestions)
        }
    }
}

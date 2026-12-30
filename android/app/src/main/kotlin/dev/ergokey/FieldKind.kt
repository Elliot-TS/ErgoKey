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
data class FieldKind(
    val secure: Boolean,
    val incognito: Boolean,
    val plainText: Boolean = true,
    /** Number, phone and date fields: open on the numeric layer when the layout has one. */
    val numeric: Boolean = false,
) {
    /**
     * Swipe, suggestions and recording are allowed only when neither flag is set, and the field
     * takes ordinary prose (not an email address, web address, number or phone number, where an
     * automatic space after a word would be wrong).
     */
    val wordFeatures: Boolean get() = !secure && !incognito && plainText

    companion object {
        private val PROSE_EXCLUDED = intArrayOf(
            InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS,
            InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS,
            InputType.TYPE_TEXT_VARIATION_URI,
            InputType.TYPE_TEXT_VARIATION_FILTER,
        )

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
            val plainText = cls == InputType.TYPE_CLASS_TEXT && !PROSE_EXCLUDED.contains(variation)
            val numeric = cls == InputType.TYPE_CLASS_NUMBER || cls == InputType.TYPE_CLASS_PHONE ||
                cls == InputType.TYPE_CLASS_DATETIME
            return FieldKind(secure = secure, incognito = secure || noLearning || noSuggestions, plainText = plainText, numeric = numeric)
        }
    }
}

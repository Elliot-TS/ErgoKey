package dev.ergokey

import android.text.InputType
import android.view.inputmethod.EditorInfo
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Security and privacy rules for field handling (M4-8): word features only in plain prose. */
class FieldKindTest {
    private fun field(inputType: Int, ime: Int = 0) = FieldKind.of(EditorInfo().apply {
        this.inputType = inputType
        imeOptions = ime
    })

    private val text = InputType.TYPE_CLASS_TEXT

    @Test fun plainProseGetsWordFeatures() {
        assertTrue(field(text).wordFeatures)
        assertTrue(field(text or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or InputType.TYPE_TEXT_FLAG_MULTI_LINE).wordFeatures)
    }

    @Test fun everyPasswordKindIsSecureAndHasNoWordFeatures() {
        val kinds = listOf(
            text or InputType.TYPE_TEXT_VARIATION_PASSWORD,
            text or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD,
            text or InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD,
            InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD,
        )
        for (k in kinds) {
            val f = field(k)
            assertTrue("secure $k", f.secure)
            assertTrue("incognito $k", f.incognito)
            assertFalse("word features $k", f.wordFeatures)
        }
    }

    @Test fun noPersonalizedLearningTurnsWordFeaturesOff() {
        val f = field(text, EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING)
        assertTrue(f.incognito)
        assertFalse(f.wordFeatures)
    }

    @Test fun noSuggestionsFlagTurnsWordFeaturesOff() {
        assertFalse(field(text or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS).wordFeatures)
    }

    @Test fun emailWebAddressNumberPhoneAndFilterFieldsGetNoAutoSpaceWords() {
        val kinds = listOf(
            text or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS,
            text or InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS,
            text or InputType.TYPE_TEXT_VARIATION_URI,
            text or InputType.TYPE_TEXT_VARIATION_FILTER,
            InputType.TYPE_CLASS_NUMBER,
            InputType.TYPE_CLASS_PHONE,
            InputType.TYPE_CLASS_DATETIME,
        )
        for (k in kinds) assertFalse("word features $k", field(k).wordFeatures)
    }

    @Test fun noFieldAndUnknownFieldsAreTreatedAsSecure() {
        assertTrue(FieldKind.of(null).secure)
        assertFalse(FieldKind.of(null).wordFeatures)
        assertFalse(FieldKind.SAFE.wordFeatures)
        assertFalse(field(InputType.TYPE_NULL).wordFeatures)
    }
}

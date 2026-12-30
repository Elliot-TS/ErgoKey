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

    @Test fun passwordWithOtherFlagsIsStillSecure() {
        val flags = listOf(
            InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS, InputType.TYPE_TEXT_FLAG_MULTI_LINE,
            InputType.TYPE_TEXT_FLAG_CAP_WORDS, InputType.TYPE_TEXT_FLAG_AUTO_CORRECT, 0,
        )
        val variations = listOf(
            InputType.TYPE_TEXT_VARIATION_PASSWORD, InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD,
            InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD,
        )
        for (v in variations) for (f in flags) {
            val f2 = field(text or v or f, EditorInfo.IME_ACTION_DONE)
            assertTrue("0x${(text or v or f).toString(16)}", f2.secure && !f2.wordFeatures)
        }
        val n = field(InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD or InputType.TYPE_NUMBER_FLAG_DECIMAL)
        assertTrue(n.secure)
    }

    @Test fun otherProseVariationsStillGetWordFeatures() {
        val kinds = listOf(
            InputType.TYPE_TEXT_VARIATION_PERSON_NAME, InputType.TYPE_TEXT_VARIATION_POSTAL_ADDRESS,
            InputType.TYPE_TEXT_VARIATION_SHORT_MESSAGE, InputType.TYPE_TEXT_VARIATION_LONG_MESSAGE,
            InputType.TYPE_TEXT_VARIATION_NORMAL,
        )
        for (k in kinds) assertTrue("0x${k.toString(16)}", field(text or k).wordFeatures)
        assertTrue(field(text or InputType.TYPE_TEXT_FLAG_MULTI_LINE).wordFeatures)
    }

    @Test fun otherClassesWithTheTextPasswordBitsAreNotMistakenForPasswords() {
        // 0x80 is the text password variation; in other classes the same bits mean something else.
        assertTrue(!field(InputType.TYPE_CLASS_PHONE or 0x80).secure)
        assertTrue(!field(InputType.TYPE_CLASS_DATETIME or 0x80).secure)
    }

    @Test fun noFieldIsFullyLockedDown() {
        val f = FieldKind.of(null)
        assertTrue(f.secure && f.incognito && !f.wordFeatures)
    }

    @Test fun numberPhoneAndDateFieldsOpenOnNumbers() {
        for (c in listOf(InputType.TYPE_CLASS_NUMBER, InputType.TYPE_CLASS_PHONE, InputType.TYPE_CLASS_DATETIME)) {
            assertTrue("0x${c.toString(16)}", field(c).numeric)
        }
        assertFalse(field(text).numeric)
        assertFalse(field(text or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS).numeric)
    }
}

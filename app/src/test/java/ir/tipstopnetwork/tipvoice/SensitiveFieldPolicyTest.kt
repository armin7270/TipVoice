package ir.tipstopnetwork.tipvoice

import android.text.InputType
import ir.tipstopnetwork.tipvoice.text.SensitiveFieldPolicy
import ir.tipstopnetwork.tipvoice.text.SensitiveFieldPolicy.Field
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SensitiveFieldPolicyTest {
    private fun sensitive(f: Field) = SensitiveFieldPolicy.isSensitive(f)

    @Test fun nodeFlaggedAsPasswordIsSensitive() = assertTrue(sensitive(Field(isPassword = true)))

    @Test fun textPasswordVariantsAreSensitive() {
        listOf(
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD,
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD,
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD,
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS,
        ).forEach { assertTrue("$it", sensitive(Field(inputType = it))) }
    }

    @Test fun numericPinIsSensitive() =
        assertTrue(sensitive(Field(inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD)))

    @Test fun ordinaryFieldsAreNotSensitive() {
        listOf(
            InputType.TYPE_CLASS_TEXT,
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE,
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS,
            InputType.TYPE_CLASS_NUMBER,
            InputType.TYPE_CLASS_PHONE,
        ).forEach { assertFalse("$it", sensitive(Field(inputType = it))) }
    }

    @Test fun hintsAndIdsMarkCardPinAndCodeFields() {
        assertTrue(sensitive(Field(hintText = "Card number")))
        assertTrue(sensitive(Field(hintText = "CVV")))
        assertTrue(sensitive(Field(hintText = "Enter your PIN")))
        assertTrue(sensitive(Field(hintText = "One-time code")))
        assertTrue(sensitive(Field(viewId = "com.bank:id/otp_input")))
        assertTrue(sensitive(Field(viewId = "com.shop:id/card_number")))
        assertTrue(sensitive(Field(hintText = "رمز عبور")))
        assertTrue(sensitive(Field(contentDescription = "Password")))
    }

    @Test fun lookalikeWordsAreNotSensitive() {
        assertFalse(sensitive(Field(hintText = "Pinterest board")))
        assertFalse(sensitive(Field(hintText = "Type a message")))
        assertFalse(sensitive(Field(viewId = "com.chat:id/compose_text")))
        assertFalse(sensitive(Field()))
    }
}

package ir.tipstopnetwork.tipvoice.text

import android.text.InputType

/**
 * Decides whether a focused field holds secrets (passwords, card numbers, PINs, one-time codes).
 * TipVoice never records for, inserts into or reads text from such fields.
 *
 * Pure function over the values an accessibility node exposes, so it is unit-testable on the JVM.
 */
object SensitiveFieldPolicy {

    data class Field(
        val isPassword: Boolean = false,
        val inputType: Int = 0,
        val hintText: String? = null,
        val viewId: String? = null,
        val contentDescription: String? = null,
    )

    private val hintPattern = Regex(
        "(pass\\s?word|passcode|passphrase|\\bpin\\b|\\botp\\b|one[- ]time|verification code|security code|" +
            "\\bcvv2?\\b|\\bcvc2?\\b|card\\s?(number|no)|credit card|debit card|\\biban\\b|routing number|" +
            "secret|رمز|گذرواژه|کلمه عبور|شماره کارت|پین)",
        RegexOption.IGNORE_CASE
    )

    fun isSensitive(field: Field): Boolean {
        if (field.isPassword) return true
        if (isPasswordInputType(field.inputType)) return true
        val hints = listOfNotNull(field.hintText, field.viewId, field.contentDescription)
            .joinToString(" ")
            .replace('_', ' ')
            .replace('-', ' ')
        return hints.isNotBlank() && hintPattern.containsMatchIn(hints)
    }

    fun isPasswordInputType(inputType: Int): Boolean {
        val cls = inputType and InputType.TYPE_MASK_CLASS
        val variation = inputType and InputType.TYPE_MASK_VARIATION
        return when (cls) {
            InputType.TYPE_CLASS_TEXT ->
                variation == InputType.TYPE_TEXT_VARIATION_PASSWORD ||
                    variation == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD ||
                    variation == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD
            InputType.TYPE_CLASS_NUMBER -> variation == InputType.TYPE_NUMBER_VARIATION_PASSWORD
            else -> false
        }
    }
}

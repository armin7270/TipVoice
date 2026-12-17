package ir.tipstopnetwork.tipvoice

import ir.tipstopnetwork.tipvoice.text.PersianTextNormalizer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PersianTextNormalizerTest {

    @Test
    fun normalize_convertsArabicYehAndKafToPersianAndPreservesZwnj() {
        // Contains Arabic ي (\u064A), Arabic ك (\u0643), and ZWNJ (\u200C)
        val input = "من مي\u200Cخواهم كتاب فارسى بخوانم"
        val expected = "من می\u200Cخواهم کتاب فارسی بخوانم"

        assertTrue(PersianTextNormalizer.containsPersianOrArabicScript(input))
        assertEquals(expected, PersianTextNormalizer.normalize(input))
    }

    @Test
    fun normalize_leavesEnglishUntouchedAndHandlesMixedText() {
        val english = "Hello world, testing 123."
        assertFalse(PersianTextNormalizer.containsPersianOrArabicScript(english))
        assertEquals(english, PersianTextNormalizer.normalize(english))

        val mixed = "سرور Tailscale روي كامپيوتر من"
        assertEquals("سرور Tailscale روی کامپیوتر من", PersianTextNormalizer.normalize(mixed))
    }
}

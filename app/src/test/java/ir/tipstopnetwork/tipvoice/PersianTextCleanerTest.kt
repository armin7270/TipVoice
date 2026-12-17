package ir.tipstopnetwork.tipvoice

import ir.tipstopnetwork.tipvoice.text.PersianTextCleaner
import ir.tipstopnetwork.tipvoice.text.PersianTextNormalizer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

/**
 * Branch 3 (Persian final-text cleaning, ported from SedaType).
 * Expected ZWNJ joins use the literal U+200C character.
 */
class PersianTextCleanerTest {

    @Test
    fun spokenPunctuation_midSentenceAndAtEnd() {
        // The device sentence: «نقطه» mid-sentence before a new
        // sentence and «علامت سوال» at the end both become marks,
        // with no leftover «نقطه»/«سوال» words.
        assertEquals(
            "خب الآن دارم با کیبورد جدید صحبت می‌کنم. چه خبر چیکار می‌کنی؟",
            PersianTextCleaner.clean(
                "خب الآن دارم با کیبورد جدید صحبت می‌کنم نقطه چه خبر چیکار می‌کنی علامت سوال"
            )
        )
    }

    @Test
    fun spokenPunctuation_residueAfterEngineMarkIsDropped() {
        // Engine already emitted the marks and left the command words
        // (and a repetition) behind: «…می‌کنم. نقطه … می‌کنی؟ علامت سوال سوال».
        assertEquals(
            "خب الآن دارم با کیبورد جدید صحبت می‌کنم. چه خبر؟ چیکار می‌کنی؟",
            PersianTextCleaner.clean(
                "خب الآن دارم با کیبورد جدید صحبت می‌کنم. نقطه چه خبر؟ چیکار می‌کنی؟ علامت سوال سوال"
            )
        )
    }

    @Test
    fun zwnj_prefixAndSuffixWithSpokenPeriod() {
        assertEquals(
            "نمی‌روم خانه‌ها.",
            PersianTextCleaner.clean("نمی روم خانه ها نقطه")
        )
        assertEquals(
            "می‌خواهم کتاب‌های من را بخوانم",
            PersianTextCleaner.clean("می خواهم کتاب های من را بخوانم")
        )
    }

    @Test
    fun ordinaryCollocations_stayWords() {
        assertEquals("یه سوال دارم", PersianTextCleaner.clean("یه سوال دارم"))
        assertEquals("نقطه ضعف", PersianTextCleaner.clean("نقطه ضعف"))
        assertEquals(
            "علامت سوال روی تابلو",
            PersianTextCleaner.clean("علامت سوال روی تابلو")
        )
    }

    @Test
    fun digits_persianInPersianSentence_technicalTokenUntouched() {
        // Already-Persian digit stays; Latin digits become Persian.
        assertEquals(
            "من ۵ کتاب و ۱۲ دفتر دارم",
            PersianTextCleaner.clean("من ۵ کتاب و 12 دفتر دارم")
        )
        // Version token keeps its Latin digits and dots.
        assertEquals(
            "نسخه 0.3.4 با ۵ قابلیت آمد",
            PersianTextCleaner.clean("نسخه 0.3.4 با 5 قابلیت آمد")
        )
    }

    @Test
    fun arabicYehKaf_becomePersian() {
        // Arabic ي (\u064A) and ك (\u0643) in, Persian ی/ک out.
        assertEquals(
            "می‌خواهم کتاب بخوانم",
            PersianTextCleaner.clean("مي خواهم كتاب بخوانم")
        )
    }

    @Test
    fun normalizer_englishUntouched_evenWhenForced() {
        val english = "Hello world, testing 123."
        assertEquals(english, PersianTextNormalizer.normalize(english))
        assertEquals(english, PersianTextNormalizer.normalize(english, forcePersian = true))
    }

    @Test
    fun normalizer_persianFinalIsCleaned_andLineBreaksSurvive() {
        assertEquals(
            "نمی‌روم خانه‌ها.\nچه خبر؟",
            PersianTextNormalizer.normalize("نمی روم خانه ها نقطه\nچه خبر علامت سوال")
        )
        // Forced digits-only final (no script, no Latin letters).
        assertEquals("۵", PersianTextNormalizer.normalize("5", forcePersian = true))
        assertFalse(PersianTextNormalizer.normalize("نمی روم خانه ها نقطه").contains("نقطه"))
    }
}

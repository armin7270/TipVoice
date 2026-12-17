package ir.tipstopnetwork.tipvoice

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import ir.tipstopnetwork.tipvoice.data.AppCategory
import ir.tipstopnetwork.tipvoice.data.KnownApps
import ir.tipstopnetwork.tipvoice.data.SettingsRepository
import ir.tipstopnetwork.tipvoice.data.StyleExamples
import ir.tipstopnetwork.tipvoice.data.StyleSettings
import ir.tipstopnetwork.tipvoice.data.WritingStyle
import ir.tipstopnetwork.tipvoice.text.StyleFormatter
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class WritingStylesTest {
    private fun f(t: String, s: WritingStyle) = StyleFormatter.apply(t, s)

    @Test fun asSpokenNeverChangesText() = assertEquals("hey, what's up", f("hey, what's up", WritingStyle.AS_SPOKEN))

    @Test fun formalCapitalisesAndEndsWithPeriod() {
        assertEquals("Hello there.", f("hello there", WritingStyle.FORMAL))
        assertEquals("Are you coming?", f("are you coming?", WritingStyle.FORMAL))
    }

    @Test fun casualDropsFinalPeriodButKeepsQuestions() {
        assertEquals("Sounds good", f("sounds good.", WritingStyle.CASUAL))
        assertEquals("Sounds good?", f("sounds good?", WritingStyle.CASUAL))
        assertEquals("Wait...", f("wait...", WritingStyle.CASUAL))
    }

    @Test fun veryCasualLowercasesAndRemovesCommas() {
        assertEquals("hey are you free", f("Hey, are you free.", WritingStyle.VERY_CASUAL))
        assertEquals("I'm there soon", f("I'm there, soon.", WritingStyle.VERY_CASUAL))
        assertEquals("NASA called", f("NASA called", WritingStyle.VERY_CASUAL))
    }

    @Test fun excitedEndsWithExclamation() {
        assertEquals("Great news!", f("great news.", WritingStyle.EXCITED))
        assertEquals("Great news!", f("great news", WritingStyle.EXCITED))
        assertEquals("Really?!", f("Really?!", WritingStyle.EXCITED))
    }

    @Test fun persianTextKeepsWordsAndOnlyAdjustsPunctuation() {
        assertEquals("سلام، خوبی؟", f("سلام، خوبی؟", WritingStyle.FORMAL))
        assertEquals("سلام خوبی", f("سلام، خوبی.", WritingStyle.VERY_CASUAL))
        assertEquals("خوبه!", f("خوبه.", WritingStyle.EXCITED))
        assertEquals("خوبه.", f("خوبه", WritingStyle.FORMAL))
    }

    @Test fun emptyAndBlankAreUntouched() {
        assertEquals("", f("", WritingStyle.FORMAL))
        assertEquals("   ", f("   ", WritingStyle.FORMAL))
    }

    @Test fun everyStyleHasEnglishAndPersianExample() {
        WritingStyle.entries.forEach {
            assertTrue(StyleExamples.english(it).isNotBlank())
            assertTrue(StyleExamples.persian(it).isNotBlank())
        }
        assertEquals(StyleExamples.english(WritingStyle.VERY_CASUAL), StyleExamples.english(WritingStyle.VERY_CASUAL).lowercase())
        assertTrue(StyleExamples.english(WritingStyle.EXCITED).endsWith("!"))
    }

    @Test fun categoriesFromKnownAndCustomApps() {
        var s = StyleSettings()
        assertEquals(AppCategory.EMAIL, s.categoryFor("com.google.android.gm"))
        assertEquals(AppCategory.PERSONAL, s.categoryFor("org.telegram.messenger"))
        assertEquals(AppCategory.OTHER, s.categoryFor("com.unknown.app"))
        assertEquals(AppCategory.OTHER, s.categoryFor(null))
        s = s.withApp("com.unknown.app", AppCategory.WORK).withApp("com.google.android.gm", AppCategory.PERSONAL)
        assertEquals(AppCategory.WORK, s.categoryFor("com.unknown.app"))
        assertEquals(AppCategory.PERSONAL, s.categoryFor("com.google.android.gm"))
        assertEquals(listOf("com.unknown.app"), s.customAppsIn(AppCategory.WORK))
        assertEquals(AppCategory.OTHER, s.withoutApp("com.unknown.app").categoryFor("com.unknown.app"))
    }

    @Test fun invalidPackageNamesAreRejected() {
        val s = StyleSettings().withApp("not a package", AppCategory.WORK).withApp("", AppCategory.WORK)
        assertTrue(s.customApps.isEmpty())
        assertTrue(KnownApps.isValidPackage("com.example.app_1"))
    }

    @Test fun defaultsAreAsSpokenAndPersist() = runBlocking {
        val repo = SettingsRepository(ApplicationProvider.getApplicationContext<Context>())
        assertEquals(WritingStyle.AS_SPOKEN, repo.getSettings().styles.styleFor(AppCategory.EMAIL))
        repo.setStyles(StyleSettings().withStyle(AppCategory.EMAIL, WritingStyle.FORMAL).withApp("com.x.y", AppCategory.WORK))
        val s = repo.getSettings().styles
        assertEquals(WritingStyle.FORMAL, s.styleFor(AppCategory.EMAIL))
        assertEquals(AppCategory.WORK, s.categoryFor("com.x.y"))
    }
}

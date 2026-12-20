package ir.tipstopnetwork.tipvoice

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import ir.tipstopnetwork.tipvoice.data.AppSettings
import ir.tipstopnetwork.tipvoice.data.LanguageOption
import ir.tipstopnetwork.tipvoice.data.Languages
import ir.tipstopnetwork.tipvoice.data.SettingsRepository
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LanguagesTest {
    private val repo get() = SettingsRepository(ApplicationProvider.getApplicationContext<Context>())

    @After fun reset() = runBlocking { repo.setLanguages(emptySet()) }

    @Test fun noneOrSeveralMeansAutoDetect() {
        assertNull(Languages.sttCode(emptySet()))
        assertNull(Languages.sttCode(setOf("en", "fa")))
        assertEquals("fa", Languages.sttCode(setOf("fa")))
    }

    @Test fun onlyEnglishAndPersianHaveSpecialHandling() {
        assertEquals(LanguageOption.PERSIAN, Languages.optionFor(setOf("fa")))
        assertEquals(LanguageOption.ENGLISH, Languages.optionFor(setOf("en")))
        assertEquals(LanguageOption.UNSPECIFIED, Languages.optionFor(setOf("en", "fa")))
        assertEquals(LanguageOption.UNSPECIFIED, Languages.optionFor(setOf("de")))
    }

    @Test fun encodeDecodeAndSanitize() {
        assertEquals("en,fa", Languages.encode(setOf("fa", "en")))
        assertEquals(setOf("en", "de"), Languages.decode("en,xx, DE ,"))
        assertEquals(emptySet<String>(), Languages.decode(null))
    }

    @Test fun summaries() {
        assertEquals("—", Languages.summary(emptySet()))
        assertEquals("English, Persian", Languages.summary(setOf("en", "fa")))
        assertEquals("3 languages", Languages.summary(setOf("en", "fa", "de")))
    }

    @Test fun searchMatchesNameNativeAndCode() {
        assertEquals(listOf("fa"), Languages.filter("فارسی").map { it.code })
        assertEquals(listOf("de"), Languages.filter("deut").map { it.code })
        // Istanbul Turkish is never offered (Armin, 0.1.21); Azerbaijani is.
        assertEquals(emptyList<String>(), Languages.filter("TR").map { it.code })
        assertEquals(listOf("az"), Languages.filter("آذربایجانی").map { it.code })
        org.junit.Assert.assertNull(Languages.normalizeCode("turkish"))
        org.junit.Assert.assertNull(Languages.normalizeCode("tr"))
        assertEquals(Languages.all.size, Languages.filter(" ").size)
    }

    @Test fun normalizeCodeAcceptsIsoAndEnglishNames() {
        assertEquals("en", Languages.normalizeCode("english"))
        assertEquals("fa", Languages.normalizeCode("Persian"))
        assertEquals("fa", Languages.normalizeCode("fa-IR"))
        assertEquals("de", Languages.normalizeCode("de"))
        assertEquals("cs", Languages.normalizeCode("czech"))
        org.junit.Assert.assertNull(Languages.normalizeCode("not-a-language"))
        org.junit.Assert.assertNull(Languages.normalizeCode(null))
    }

    @Test fun settingsHintFollowsSelection() {
        assertEquals("fa", AppSettings().sttLanguageCode)
        assertEquals("de", AppSettings(languages = setOf("de")).sttLanguageCode)
        assertNull(AppSettings(languages = setOf("en", "de")).sttLanguageCode)
        // Legacy single choice with no new selection still works.
        assertEquals("fa", AppSettings(language = LanguageOption.PERSIAN).sttLanguageCode)
    }

    @Test fun persistsAndKeepsLegacyLanguageInSync() = runBlocking {
        val r = repo
        r.setLanguages(setOf("fa"))
        assertEquals(setOf("fa"), r.getSettings().languages)
        assertEquals(LanguageOption.PERSIAN, r.getSettings().language)
        r.setLanguages(setOf("en", "fa", "zz"))
        assertEquals(setOf("en", "fa"), r.getSettings().languages)
        assertEquals(LanguageOption.UNSPECIFIED, r.getSettings().language)
    }
}

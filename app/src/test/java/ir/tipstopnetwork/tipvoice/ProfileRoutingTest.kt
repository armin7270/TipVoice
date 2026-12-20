package ir.tipstopnetwork.tipvoice

import ir.tipstopnetwork.tipvoice.data.AppSettings
import ir.tipstopnetwork.tipvoice.data.ProfileRouting
import ir.tipstopnetwork.tipvoice.data.RoutingPlan
import ir.tipstopnetwork.tipvoice.data.ServerProfile
import org.junit.Assert.assertEquals
import org.junit.Test

class ProfileRoutingTest {
    private fun profile(
        id: String,
        langs: List<String>,
        enabled: Boolean = true,
        url: String = "http://stt.example.test",
        model: String = "whisper-large-v3-turbo",
        cleanup: Boolean = false,
        name: String = id
    ) = ServerProfile(
        id = id,
        name = name,
        baseUrl = url,
        sttModel = model,
        cleanupEnabled = cleanup,
        languages = langs,
        enabled = enabled
    )

    @Test fun oneEnabledLocksToThatLanguage() {
        val settings = AppSettings(
            profiles = listOf(profile("en", listOf("en"), cleanup = true), profile("fa", listOf("fa"), enabled = false)),
            activeProfileId = "fa"
        )
        val plan = ProfileRouting.plan(settings) as RoutingPlan.Locked
        assertEquals("en", plan.profile.id)
        assertEquals("en", plan.profile.languageHint)
        assertEquals("EN", ProfileRouting.badge(settings))
        assertEquals("en", settings.sttLanguageCode)
    }

    @Test fun twoEnabledStillLockToManualActiveProfile() {
        val en = profile("en", listOf("en"), cleanup = true, name = "English")
        val fa = profile("fa", listOf("fa"), name = "Persian")
        val settings = AppSettings(profiles = listOf(en, fa), activeProfileId = "fa")
        val plan = ProfileRouting.plan(settings) as RoutingPlan.Locked
        assertEquals("fa", plan.profile.id)
        assertEquals("FA", ProfileRouting.badge(settings))
        assertEquals("fa", settings.sttLanguageCode)
        assertEquals(setOf("fa"), settings.effectiveLanguages)
    }

    @Test fun notificationTitleShowsManualLanguageCode() {
        val en = profile("en", listOf("en"), name = "English")
        val fa = profile("fa", listOf("fa"), name = "Persian")
        val settings = AppSettings(profiles = listOf(en, fa), activeProfileId = "en")
        assertEquals("TipVoice · English · EN", ProfileRouting.notificationTitle("TipVoice", settings))
    }
}

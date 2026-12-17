package ir.tipstopnetwork.tipvoice

import ir.tipstopnetwork.tipvoice.data.AppSettings
import ir.tipstopnetwork.tipvoice.data.ProfileRouting
import ir.tipstopnetwork.tipvoice.data.RoutingPlan
import ir.tipstopnetwork.tipvoice.data.ServerProfile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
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
        assertNull(ProfileRouting.autoSummary(settings))
        assertEquals("en", settings.sttLanguageCode)
    }

    @Test fun twoEnabledUseAutoAndSharedEndpoint() {
        val en = profile("en", listOf("en"), cleanup = true, name = "English")
        val fa = profile("fa", listOf("fa"), name = "Persian")
        val settings = AppSettings(profiles = listOf(en, fa), activeProfileId = "en")
        val plan = ProfileRouting.plan(settings) as RoutingPlan.Auto
        assertEquals("en", plan.endpoint.id)
        assertEquals("en", plan.preferred.id)
        assertEquals(2, plan.candidates.size)
        assertEquals("Auto", ProfileRouting.badge(settings))
        assertEquals("Auto: English · فارسی", ProfileRouting.autoSummary(settings))
        assertNull(settings.sttLanguageCode)
    }

    @Test fun differentEndpointsPreferTheActiveProfile() {
        val en = profile("en", listOf("en"), url = "http://a.example.test")
        val fa = profile("fa", listOf("fa"), url = "http://b.example.test")
        val settings = AppSettings(profiles = listOf(en, fa), activeProfileId = "fa")
        val plan = ProfileRouting.plan(settings) as RoutingPlan.Auto
        assertEquals("fa", plan.endpoint.id)
    }

    @Test fun matchUsesDetectedLanguageAndPrefersActiveOnTie() {
        val en = profile("en", listOf("en"))
        val alsoEn = profile("en2", listOf("en"))
        val fa = profile("fa", listOf("fa"))
        val cands = listOf(en, alsoEn, fa)
        assertEquals("fa", ProfileRouting.match("persian", cands, en)?.id)
        assertEquals("fa", ProfileRouting.match("fa", cands, en)?.id)
        assertEquals("en", ProfileRouting.match("english", cands, en)?.id)
        assertEquals("en2", ProfileRouting.match("en", cands, alsoEn)?.id)
        assertNull(ProfileRouting.match("cs", cands, en))
        assertNull(ProfileRouting.match(null, cands, en))
    }

    @Test fun emptyLanguageProfileIsCatchAllOnlyWhenNothingSpecificMatches() {
        val auto = profile("auto", emptyList())
        val en = profile("en", listOf("en"))
        val cands = listOf(auto, en)
        assertEquals("en", ProfileRouting.match("en", cands, auto)?.id)
        assertEquals("auto", ProfileRouting.match("de", cands, auto)?.id)
    }

    @Test fun notificationTitleShowsAutoOrLanguageCode() {
        val en = profile("en", listOf("en"), name = "English")
        val fa = profile("fa", listOf("fa"), name = "Persian")
        val auto = AppSettings(profiles = listOf(en, fa), activeProfileId = "en")
        assertEquals("TipVoice · Auto", ProfileRouting.notificationTitle("TipVoice", auto))
        val locked = AppSettings(profiles = listOf(en, fa.copy(enabled = false)), activeProfileId = "en")
        assertEquals("TipVoice · English · EN", ProfileRouting.notificationTitle("TipVoice", locked))
    }
}

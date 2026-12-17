// SPDX-License-Identifier: GPL-3.0-or-later
package ir.tipstopnetwork.tipvoice

import ir.tipstopnetwork.tipvoice.data.AppSettings
import ir.tipstopnetwork.tipvoice.data.AuthType
import ir.tipstopnetwork.tipvoice.data.DictationStart
import ir.tipstopnetwork.tipvoice.data.ServerProfile
import ir.tipstopnetwork.tipvoice.data.SpeechEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The bubble (tap or hold) must never ask for a server when an on-device profile can run,
 * including after an upgrade that still has old Own-server profiles, and on a fresh install
 * with no server at all.
 */
class DictationStartTest {
    private fun device(id: String = "phone", enabled: Boolean = true) =
        ServerProfile.onDevice("en-fa", listOf("en", "fa"), "On this phone").copy(id = id, enabled = enabled)

    private fun server(id: String = "srv", url: String = "http://100.64.0.2:8000", enabled: Boolean = true) =
        ServerProfile(id = id, name = "Home server", baseUrl = url, authType = AuthType.NONE, enabled = enabled)

    private fun settings(vararg profiles: ServerProfile, active: String? = profiles.firstOrNull()?.id) =
        AppSettings(profiles = profiles.toList(), activeProfileId = active, onboardingCompleted = true)

    @Test fun freshInstallWithOnlyOnDeviceAndNoServerUrlCanStart() {
        val s = settings(device())
        assertTrue(s.activeProfile!!.isOnDevice)
        assertEquals("", s.serverUrl)
        assertTrue(DictationStart.canStart(s))
        assertNull(DictationStart.blockedReason(s))
    }

    @Test fun upgradedInstallWithOnlyBlankServerProfilesIsBlockedAndPointsToAPack() {
        // v0.4 upgrade: onboarding already done, one Own-server profile, no URL, no pack.
        val s = settings(server(url = ""))
        assertEquals(SpeechEngine.SERVER, s.activeProfile!!.engine)
        assertFalse(s.profiles.any { it.isOnDevice })
        assertFalse(DictationStart.canStart(s))
        assertEquals(DictationStart.DOWNLOAD_A_LANGUAGE, DictationStart.blockedReason(s))
        assertFalse(DictationStart.blockedReason(s)!!.contains("server", ignoreCase = true))
    }

    @Test fun upgradedInstallWithAConfiguredServerCanStillStart() {
        assertTrue(DictationStart.canStart(settings(server())))
    }

    @Test fun autoModeWithOnDeviceAndAServerThatHasNoUrlDoesNotNeedAServer() {
        val s = settings(device(), server(url = ""), active = "srv")
        // Active profile is the empty server one; auto-routing still has the on-device profile.
        assertEquals("srv", s.activeProfileId)
        assertTrue(s.enabledProfiles.any { it.isOnDevice })
        assertTrue(DictationStart.canStart(s))
        assertNull(DictationStart.blockedReason(s))
    }

    @Test fun disabledOnDeviceProfileDoesNotCountWhenOnlyABlankServerRemains() {
        val s = settings(device(enabled = false), server(url = ""), active = "srv")
        assertFalse(DictationStart.canStart(s))
        assertEquals(DictationStart.DOWNLOAD_A_LANGUAGE, DictationStart.blockedReason(s))
    }

    @Test fun noProfilesAtAllPointsToALanguagePack() {
        val s = settings(active = null)
        assertFalse(DictationStart.canStart(s))
        assertEquals(DictationStart.DOWNLOAD_A_LANGUAGE, DictationStart.blockedReason(s))
    }

    @Test fun oldProfileJsonWithoutEngineIsAServerProfileAndNeedsAUrl() {
        val json = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }
        val p = json.decodeFromString<ServerProfile>(
            """{"id":"x","name":"Home","baseUrl":"","languages":["en"],"enabled":true}"""
        )
        assertEquals(SpeechEngine.SERVER, p.engine)
        assertFalse(p.isOnDevice)
        assertFalse(DictationStart.usable(p))
        val withUrl = json.decodeFromString<ServerProfile>(
            """{"id":"x","name":"Home","baseUrl":"http://stt.example.test","enabled":true}"""
        )
        assertTrue(DictationStart.usable(withUrl))
    }
}

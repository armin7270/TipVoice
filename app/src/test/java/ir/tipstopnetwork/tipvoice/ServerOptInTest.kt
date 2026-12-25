// SPDX-License-Identifier: GPL-3.0-or-later
package ir.tipstopnetwork.tipvoice

import ir.tipstopnetwork.tipvoice.data.AppSettings
import ir.tipstopnetwork.tipvoice.data.AuthType
import ir.tipstopnetwork.tipvoice.data.DictationLanguageSwitch
import ir.tipstopnetwork.tipvoice.data.DictationStart
import ir.tipstopnetwork.tipvoice.data.ProfilePreset
import ir.tipstopnetwork.tipvoice.data.ProfileSecrets
import ir.tipstopnetwork.tipvoice.data.ServerProfile
import ir.tipstopnetwork.tipvoice.data.SpeechEngine
import ir.tipstopnetwork.tipvoice.engine.OnDeviceTranscriber
import ir.tipstopnetwork.tipvoice.network.SttResult
import ir.tipstopnetwork.tipvoice.network.SttTranscriber
import ir.tipstopnetwork.tipvoice.text.DictationPipeline
import ir.tipstopnetwork.tipvoice.text.PipelineResult
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Own-server mode is opt-in only (0.1.35, Armin's order): off by default,
 * never created active, and a server failure falls back to the phone.
 */
class ServerOptInTest {
    private val wav = byteArrayOf(1, 2, 3)

    @Test fun defaultDictationIsOnDevicePersianWithNoServer() {
        val switched = DictationLanguageSwitch.switch(emptyList(), "fa")
        val active = switched.profiles.first { it.id == switched.activeProfileId }
        assertTrue(active.isOnDevice)
        assertEquals("en-fa", active.packId)
        assertTrue(switched.profiles.none { it.engine == SpeechEngine.SERVER })
        assertFalse(AppSettings().profiles.any { it.engine == SpeechEngine.SERVER })
    }

    @Test fun freshServerProfileStartsDisabledWithoutUrl() {
        for (preset in ProfilePreset.entries) {
            val created = ServerProfile.fromPreset(preset)
            assertEquals(SpeechEngine.SERVER, created.engine)
            assertFalse("new server profile must start disabled", created.enabled)
            assertTrue(created.baseUrl.isBlank())
            assertFalse(DictationStart.usable(created))
        }
    }

    private fun serverFa() = ServerProfile(
        id = "srv", name = "srv", baseUrl = "https://stt.example.test",
        authType = AuthType.NONE, languages = listOf("fa"), enabled = true,
        engine = SpeechEngine.SERVER,
    )

    private fun onDeviceFa() = ServerProfile.onDevice(
        packId = "en-fa", languages = listOf("fa"), name = "فارسی آفلاین",
    ).copy(id = "fa-offline", enabled = false)

    @Test fun serverErrorFallsBackToOnDevice() = runBlocking {
        val failingServer = SttTranscriber { SttResult.Error("Server unreachable", latencyMs = 5) }
        val engine = OnDeviceTranscriber { _, packId, langs ->
            assertEquals("en-fa", packId)
            assertEquals(setOf("fa"), langs)
            SttResult.Success("سلام دنیا", 10, detectedLanguage = "fa")
        }
        val settings = AppSettings(
            profiles = listOf(serverFa(), onDeviceFa()), activeProfileId = "srv",
        )
        val result = DictationPipeline(sttClient = failingServer, onDevice = engine)
            .processTrimmedWav(wav, 1_000, settings, secretsFor = { ProfileSecrets() })
        assertTrue(result is PipelineResult.Success)
        assertEquals("سلام دنیا", (result as PipelineResult.Success).rawText)
    }

    @Test fun serverErrorWithoutOnDevicePackReportsError() = runBlocking {
        val failingServer = SttTranscriber { SttResult.Error("Server unreachable", latencyMs = 5) }
        val settings = AppSettings(profiles = listOf(serverFa()), activeProfileId = "srv")
        val result = DictationPipeline(sttClient = failingServer, onDevice = null)
            .processTrimmedWav(wav, 1_000, settings, secretsFor = { ProfileSecrets() })
        assertTrue(result is PipelineResult.Error)
        assertEquals("Server unreachable", (result as PipelineResult.Error).message)
    }

    @Test fun commandModeNeverCallsLlmWhenCleanupOptInIsOff() = runBlocking {
        val server = SttTranscriber { SttResult.Success("کوتاه‌ترش کن", 10) }
        val profile = serverFa().copy(
            cleanupEnabled = false,
            llmUrl = "https://llm.example.test",
            llmModel = "some-model",
        )
        val settings = AppSettings(profiles = listOf(profile), activeProfileId = "srv")
        val result = DictationPipeline(sttClient = server).processTrimmedWav(
            wav, 1_000, settings,
            selectedTextForCommand = "متن انتخاب‌شده",
            secretsFor = { ProfileSecrets() },
        ) as PipelineResult.Success
        // No LLM call was attempted: no fallback flag, raw instruction kept.
        assertFalse(result.cleanupUsedFallback)
        assertEquals("کوتاه‌ترش کن", result.textAfterCleanup)
    }
}

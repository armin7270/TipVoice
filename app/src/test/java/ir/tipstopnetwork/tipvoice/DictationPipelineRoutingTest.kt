// SPDX-License-Identifier: GPL-3.0-or-later
package ir.tipstopnetwork.tipvoice

import ir.tipstopnetwork.tipvoice.data.AppSettings
import ir.tipstopnetwork.tipvoice.data.AuthType
import ir.tipstopnetwork.tipvoice.data.DictationLanguageMode
import ir.tipstopnetwork.tipvoice.data.DictationLanguageSwitch
import ir.tipstopnetwork.tipvoice.data.ProfileSecrets
import ir.tipstopnetwork.tipvoice.data.ServerProfile
import ir.tipstopnetwork.tipvoice.data.SpeechEngine
import ir.tipstopnetwork.tipvoice.engine.OnDeviceTranscriber
import ir.tipstopnetwork.tipvoice.network.SttResult
import ir.tipstopnetwork.tipvoice.network.SttTranscribeRequest
import ir.tipstopnetwork.tipvoice.network.SttTranscriber
import ir.tipstopnetwork.tipvoice.text.DictationPipeline
import ir.tipstopnetwork.tipvoice.text.PipelineResult
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Manual routing only (0.1.25): no auto-detection, no dual-pack decode. */
class DictationPipelineRoutingTest {
    private val wav = byteArrayOf(1, 2, 3)

    private fun profile(id: String, langs: List<String>) = ServerProfile(
        id = id, name = id, baseUrl = "http://stt.example.test",
        authType = AuthType.NONE, languages = langs, enabled = true,
    )

    private fun settings(vararg profiles: ServerProfile, active: String = profiles.first().id) =
        AppSettings(profiles = profiles.toList(), activeProfileId = active, transcriptGuard = true)

    @Test fun oneEnabledSendsLockedLanguage() = runBlocking {
        val calls = mutableListOf<SttTranscribeRequest>()
        val fake = SttTranscriber { req ->
            calls += req
            assertEquals("en", req.language)
            SttResult.Success("hello world", 10)
        }
        val result = DictationPipeline(sttClient = fake).processTrimmedWav(
            wav, 1_000,
            settings(profile("en", listOf("en")), profile("fa", listOf("fa")).copy(enabled = false)),
            secretsFor = { ProfileSecrets() },
        ) as PipelineResult.Success
        assertTrue(result.rawText.contains("hello", ignoreCase = true))
        assertEquals(1, calls.size)
    }

    @Test fun twoEnabledRunOnlyManualActiveProfile() = runBlocking {
        val calls = mutableListOf<SttTranscribeRequest>()
        val fake = SttTranscriber { req ->
            calls += req
            SttResult.Success("سلام دنیا", 10)
        }
        val result = DictationPipeline(sttClient = fake).processTrimmedWav(
            wav, 1_000,
            settings(profile("en", listOf("en")), profile("fa", listOf("fa")), active = "fa"),
            secretsFor = { ProfileSecrets() },
        ) as PipelineResult.Success
        assertEquals("سلام دنیا", result.rawText)
        assertEquals(1, calls.size)
        assertEquals("fa", calls.single().language)
    }

    private fun manualSettings(code: String): AppSettings {
        val switched = DictationLanguageSwitch.switch(emptyList(), code)
        return AppSettings(
            profiles = switched.profiles, activeProfileId = switched.activeProfileId,
            transcriptGuard = true,
            dictationLanguageMode = if (code == "az") {
                DictationLanguageMode.AZERBAIJANI
            } else {
                DictationLanguageMode.PERSIAN
            },
        )
    }

    @Test fun manualPersianDecodesOnlyPersianPack() = runBlocking {
        val calls = mutableListOf<Pair<String, Set<String>>>()
        val engine = OnDeviceTranscriber { _, packId, langs ->
            calls += packId to langs
            SttResult.Success("کی میای تقریباً", 10, detectedLanguage = "fa")
        }
        val result = DictationPipeline(onDevice = engine).processTrimmedWav(
            wav, 2_000, manualSettings("fa"), secretsFor = { ProfileSecrets() },
        ) as PipelineResult.Success
        assertEquals(listOf("en-fa" to setOf("fa")), calls)
        assertEquals("fa", result.detectedLanguageCode)
    }

    @Test fun manualAzerbaijaniDecodesOnlyAzerbaijaniPackInPersoArabic() = runBlocking {
        val calls = mutableListOf<Pair<String, Set<String>>>()
        val engine = OnDeviceTranscriber { _, packId, langs ->
            calls += packId to langs
            SttResult.Success(
                "ana halın necədir nə xəbər", 10, detectedLanguage = "az",
            )
        }
        val result = DictationPipeline(onDevice = engine).processTrimmedWav(
            wav, 2_000, manualSettings("az"), secretsFor = { ProfileSecrets() },
        ) as PipelineResult.Success
        assertEquals(listOf("tr-az" to setOf("az")), calls)
        assertEquals("az", result.detectedLanguageCode)
        assertTrue(result.finalText.none { it in 'a'..'z' })
    }

    @Test fun manualSwitchKeepsExactlyOneDedicatedProfileEnabled() {
        val az = DictationLanguageSwitch.switch(emptyList(), "az")
        assertEquals(1, az.profiles.count { it.enabled && it.isOnDevice })
        assertEquals(DictationLanguageSwitch.AZERBAIJANI_PROFILE_ID, az.activeProfileId)
        val back = DictationLanguageSwitch.switch(az.profiles, "fa")
        assertEquals(1, back.profiles.count { it.enabled })
        assertEquals(SpeechEngine.ON_DEVICE, back.profiles.first { it.enabled }.engine)
        assertEquals(DictationLanguageSwitch.PERSIAN_PROFILE_ID, back.activeProfileId)
    }
}

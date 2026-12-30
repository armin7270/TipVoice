// SPDX-License-Identifier: GPL-3.0-or-later
package ir.tipstopnetwork.tipvoice

import ir.tipstopnetwork.tipvoice.data.AppSettings
import ir.tipstopnetwork.tipvoice.data.DictationLanguageSwitch
import ir.tipstopnetwork.tipvoice.data.ProfileSecrets
import ir.tipstopnetwork.tipvoice.engine.LanguageDetector
import ir.tipstopnetwork.tipvoice.engine.OnDeviceTranscriber
import ir.tipstopnetwork.tipvoice.network.SttResult
import ir.tipstopnetwork.tipvoice.text.DictationPipeline
import ir.tipstopnetwork.tipvoice.text.PipelineResult
import kotlinx.coroutines.runBlocking
import ir.tipstopnetwork.tipvoice.engine.AutoLanguageDecision
import ir.tipstopnetwork.tipvoice.engine.AutoLanguageDecision.Reason
import ir.tipstopnetwork.tipvoice.engine.LidDetection
import ir.tipstopnetwork.tipvoice.engine.ModelPacks
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Opt-in tinylid automatic fa/az (0.1.38): manual stays default and fallback. */
class AutoLanguageDecisionTest {
    private fun decide(
        auto: Boolean = true,
        onDevice: Boolean = true,
        manual: String = "fa",
        speechMs: Int = 3_000,
        detection: LidDetection? = LidDetection("az", 0.9f),
        packs: Set<String> = setOf("fa", "az"),
    ) = AutoLanguageDecision.decide(auto, onDevice, manual, speechMs, detection) { it in packs }

    @Test fun autoIsOffByDefault() {
        assertFalse(AppSettings().autoDetectLanguage)
    }

    @Test fun confidentOtherLanguageSwitches() {
        val d = decide()
        assertTrue(d.switched)
        assertEquals("az", d.language)
        // And back: manual Azerbaijani, confident Persian.
        val back = decide(manual = "az", detection = LidDetection("fa", 0.8f))
        assertTrue(back.switched)
        assertEquals("fa", back.language)
    }

    @Test fun autoOffNeverSwitches() {
        val d = decide(auto = false)
        assertEquals(Reason.AUTO_OFF, d.reason)
        assertEquals("fa", d.language)
    }

    @Test fun serverProfileNeverRerouted() {
        val d = decide(onDevice = false)
        assertEquals(Reason.SERVER_PROFILE, d.reason)
        assertEquals("fa", d.language)
    }

    @Test fun shortSpeechStaysManual() {
        val d = decide(speechMs = AutoLanguageDecision.MIN_SPEECH_MS - 1)
        assertEquals(Reason.TOO_SHORT, d.reason)
        assertEquals("fa", d.language)
        // Exactly at the minimum is judged.
        assertTrue(decide(speechMs = AutoLanguageDecision.MIN_SPEECH_MS).switched)
    }

    @Test fun lowConfidenceStaysManual() {
        val d = decide(detection = LidDetection("az", AutoLanguageDecision.MIN_PROBABILITY - 0.01f))
        assertEquals(Reason.LOW_CONFIDENCE, d.reason)
        assertEquals("fa", d.language)
        assertTrue(decide(detection = LidDetection("az", AutoLanguageDecision.MIN_PROBABILITY)).switched)
    }

    @Test fun noDetectionStaysManual() {
        assertEquals(Reason.NO_DETECTION, decide(detection = null).reason)
        // A language outside the fa/az candidates can never hijack a dictation.
        assertEquals(Reason.NO_DETECTION, decide(detection = LidDetection("ar", 0.99f)).reason)
        assertEquals(Reason.NO_DETECTION, decide(detection = LidDetection("tr", 0.99f)).reason)
    }

    @Test fun sameAsManualStays() {
        val d = decide(detection = LidDetection("fa", 0.95f))
        assertEquals(Reason.SAME_AS_MANUAL, d.reason)
        assertEquals("fa", d.language)
    }

    @Test fun missingPackStaysManual() {
        val d = decide(packs = setOf("fa"))
        assertEquals(Reason.PACK_MISSING, d.reason)
        assertEquals("fa", d.language)
    }

    @Test fun candidatesAreOnlyFaAz() {
        assertEquals(listOf("fa", "az"), AutoLanguageDecision.CANDIDATES)
    }

    @Test fun singleModelCodeIsDeterministic() {
        val enFa = ModelPacks.find("en-fa")!!
        assertEquals("fa", ModelPacks.singleModelCode(enFa, setOf("fa")))
        assertEquals("en", ModelPacks.singleModelCode(enFa, setOf("en")))
        // Whole pack / both: Persian first (app default), never a list for v10.
        assertEquals("fa", ModelPacks.singleModelCode(enFa, emptySet()))
        assertEquals("fa", ModelPacks.singleModelCode(enFa, setOf("en", "fa")))
        val trAz = ModelPacks.find("tr-az")!!
        assertEquals("az", ModelPacks.singleModelCode(trAz, setOf("az")))
        assertEquals("az", ModelPacks.singleModelCode(trAz, emptySet()))
        val frDe = ModelPacks.find("fr-de")!!
        assertEquals("fr", ModelPacks.singleModelCode(frDe, emptySet()))
        assertEquals("de", ModelPacks.singleModelCode(frDe, setOf("de")))
        // Requested language the pack lacks: fall back inside the pack.
        assertEquals("fa", ModelPacks.singleModelCode(enFa, setOf("az")))
    }

    @Test fun candidateModelCodesOnlyWhenSeveral() {
        val enFa = ModelPacks.find("en-fa")!!
        assertEquals(listOf("en", "fa"), ModelPacks.candidateModelCodes(enFa, emptySet()))
        assertEquals(emptyList<String>(), ModelPacks.candidateModelCodes(enFa, setOf("fa")))
        assertEquals(emptyList<String>(), ModelPacks.candidateModelCodes(ModelPacks.find("ar")!!, emptySet()))
    }

    @Test fun lidModelIsPinnedLikePacks() {
        assertEquals(10, ModelPacks.LIBRARY_VERSION)
        assertTrue(ModelPacks.lid.url.endsWith("/models/tinylid.bin.gz"))
        assertTrue(ModelPacks.lid.url.contains(ModelPacks.SOURCE_COMMIT))
        assertTrue(ModelPacks.lid.sha256.matches(Regex("[0-9a-f]{64}")))
        assertTrue(ModelPacks.lid.installedBytes > ModelPacks.lid.downloadBytes)
        assertTrue(ModelPacks.lid.downloadBytes in 1_000_000..10_000_000)
        assertEquals(listOf("drive", "github"), ModelPacks.lid.sources.map { it.id })
        // Distinct from every pack and the VAD.
        val shas = ModelPacks.all.map { it.sha256 } + ModelPacks.vad.sha256 + ModelPacks.lid.sha256
        assertEquals(shas.size, shas.toSet().size)
    }

    // ---- Pipeline: per-dictation reroute, manual setting untouched ----

    private class FakeDetector(
        val verdict: LidDetection?,
        val packs: Set<String> = setOf("en-fa", "tr-az"),
    ) : LanguageDetector {
        var calls = 0
        override suspend fun detect(samples: ShortArray, candidates: List<String>): LidDetection? {
            calls++
            assertEquals(listOf("fa", "az"), candidates)
            return verdict
        }
        override fun isPackInstalled(packId: String) = packId in packs
        override fun isDetectorInstalled() = true
    }

    private fun speechSamples(seconds: Int = 2): ShortArray {
        val samples = ShortArray(16_000 * (seconds + 1))
        for (i in 8_000 until 8_000 + 16_000 * seconds) samples[i] = 2_500
        return samples
    }

    private fun autoSettings(auto: Boolean): AppSettings {
        val switched = DictationLanguageSwitch.switch(emptyList(), "fa")
        return AppSettings(
            profiles = switched.profiles, activeProfileId = switched.activeProfileId,
            transcriptGuard = true, autoDetectLanguage = auto,
        )
    }

    @Test fun pipelineReroutesConfidentAzerbaijaniToAzPack() = runBlocking {
        val calls = mutableListOf<Pair<String, Set<String>>>()
        val engine = OnDeviceTranscriber { _, packId, langs ->
            calls += packId to langs
            SttResult.Success("ana halın necədir", 10, detectedLanguage = "az")
        }
        val detector = FakeDetector(LidDetection("az", 0.92f))
        val settings = autoSettings(auto = true)
        val result = DictationPipeline(onDevice = engine, languageDetector = detector)
            .processPcm(speechSamples(), settings, secretsFor = { ProfileSecrets() })
            as PipelineResult.Success
        assertEquals(listOf("tr-az" to setOf("az")), calls)
        assertEquals("az", result.detectedLanguageCode)
        // Azerbaijani Latin output still becomes Perso-Arabic script.
        assertTrue(result.finalText.none { it in 'a'..'z' })
        // Manual setting and stored profiles are untouched by the reroute.
        assertEquals("fa", settings.dictationLanguageMode.stored)
        assertEquals(DictationLanguageSwitch.PERSIAN_PROFILE_ID, settings.activeProfileId)
    }

    @Test fun pipelineAutoOffNeverDetects() = runBlocking {
        val calls = mutableListOf<Pair<String, Set<String>>>()
        val engine = OnDeviceTranscriber { _, packId, langs ->
            calls += packId to langs
            SttResult.Success("سلام دنیا", 10, detectedLanguage = "fa")
        }
        val detector = FakeDetector(LidDetection("az", 0.99f))
        val result = DictationPipeline(onDevice = engine, languageDetector = detector)
            .processPcm(speechSamples(), autoSettings(auto = false), secretsFor = { ProfileSecrets() })
            as PipelineResult.Success
        assertEquals(0, detector.calls)
        assertEquals(listOf("en-fa" to setOf("fa")), calls)
        assertEquals("fa", result.detectedLanguageCode)
    }

    @Test fun pipelineMissingAzPackStaysPersian() = runBlocking {
        val calls = mutableListOf<Pair<String, Set<String>>>()
        val engine = OnDeviceTranscriber { _, packId, langs ->
            calls += packId to langs
            SttResult.Success("سلام دنیا", 10, detectedLanguage = "fa")
        }
        val detector = FakeDetector(LidDetection("az", 0.92f), packs = setOf("en-fa"))
        DictationPipeline(onDevice = engine, languageDetector = detector)
            .processPcm(speechSamples(), autoSettings(auto = true), secretsFor = { ProfileSecrets() })
        assertEquals(listOf("en-fa" to setOf("fa")), calls)
    }

    @Test fun pipelineLowConfidenceStaysPersian() = runBlocking {
        val calls = mutableListOf<Pair<String, Set<String>>>()
        val engine = OnDeviceTranscriber { _, packId, langs ->
            calls += packId to langs
            SttResult.Success("سلام دنیا", 10, detectedLanguage = "fa")
        }
        val detector = FakeDetector(LidDetection("az", 0.55f))
        DictationPipeline(onDevice = engine, languageDetector = detector)
            .processPcm(speechSamples(), autoSettings(auto = true), secretsFor = { ProfileSecrets() })
        assertEquals(listOf("en-fa" to setOf("fa")), calls)
    }
}

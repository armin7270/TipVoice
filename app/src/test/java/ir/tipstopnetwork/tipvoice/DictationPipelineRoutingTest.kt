package ir.tipstopnetwork.tipvoice

import ir.tipstopnetwork.tipvoice.data.AppSettings
import ir.tipstopnetwork.tipvoice.data.DictationLanguageMode
import ir.tipstopnetwork.tipvoice.data.DictationLanguageSwitch
import ir.tipstopnetwork.tipvoice.data.SpeechEngine
import ir.tipstopnetwork.tipvoice.engine.OnDeviceTranscriber
import ir.tipstopnetwork.tipvoice.data.AuthType
import ir.tipstopnetwork.tipvoice.data.ProfileSecrets
import ir.tipstopnetwork.tipvoice.data.ServerProfile
import ir.tipstopnetwork.tipvoice.network.SttResult
import ir.tipstopnetwork.tipvoice.network.SttTranscribeRequest
import ir.tipstopnetwork.tipvoice.network.SttTranscriber
import ir.tipstopnetwork.tipvoice.text.DictationPipeline
import ir.tipstopnetwork.tipvoice.text.PipelineResult
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DictationPipelineRoutingTest {
    private val wav = byteArrayOf(1, 2, 3)

    private fun profile(id: String, langs: List<String>, cleanup: Boolean = false, url: String = "http://stt.example.test") =
        ServerProfile(
            id = id,
            name = id,
            baseUrl = url,
            authType = AuthType.NONE,
            sttModel = "whisper-large-v3-turbo",
            cleanupEnabled = cleanup,
            languages = langs,
            enabled = true
        )

    private fun settings(vararg profiles: ServerProfile, active: String = profiles.first().id) =
        AppSettings(profiles = profiles.toList(), activeProfileId = active, transcriptGuard = true)

    private fun pipeline(fake: FakeStt) = DictationPipeline(sttClient = fake)

    private fun run(p: DictationPipeline, s: AppSettings) = runBlocking {
        p.processTrimmedWav(wav, speechDurationMs = 1_000, settings = s, secretsFor = { ProfileSecrets() })
    }

    @Test fun oneEnabledSendsLockedLanguage() {
        val fake = FakeStt { req ->
            assertEquals("en", req.language)
            assertEquals(null, req.responseFormat)
            SttResult.Success("hello world", 10)
        }
        val result = run(pipeline(fake), settings(profile("en", listOf("en")), profile("fa", listOf("fa")).copy(enabled = false)))
        val ok = result as PipelineResult.Success
        assertTrue(ok.rawText.contains("hello", ignoreCase = true))
        assertEquals(1, fake.calls.size)
    }

    @Test fun twoEnabledAutoDetectsAndRoutesToPersianProfile() {
        val fake = FakeStt { req ->
            if (req.language == null && req.responseFormat == "verbose_json") {
                SttResult.Success("سلام دنیا", 12, detectedLanguage = "fa")
            } else error("unexpected ${req.language} ${req.responseFormat}")
        }
        val en = profile("en", listOf("en"), cleanup = true)
        val fa = profile("fa", listOf("fa"), cleanup = false)
        val result = run(pipeline(fake), settings(en, fa, active = "en")) as PipelineResult.Success
        assertEquals("سلام دنیا", result.rawText)
        assertEquals(1, fake.calls.size)
        assertEquals(null, fake.calls[0].language)
        assertEquals("verbose_json", fake.calls[0].responseFormat)
    }

    @Test fun twoEnabledRoutesEnglishDetectedNameToEnglishProfile() {
        val fake = FakeStt { req ->
            SttResult.Success("this is a short test", 8, detectedLanguage = "english")
        }
        val result = run(pipeline(fake), settings(profile("en", listOf("en")), profile("fa", listOf("fa")))) as PipelineResult.Success
        assertEquals("this is a short test", result.rawText.lowercase())
        assertEquals(1, fake.calls.size)
    }

    @Test fun missingLanguageInResponseFallsBackGracefullyThenRetriesIfUnmatched() {
        // Czech-looking text, no language field, does not match fa/en by script as English (latin).
        // Script guess is "en", which matches the English profile, and guard may drop nothing.
        // Use a string with heavy repetition so the first pass is suspicious and locked retry runs.
        val loop = "که " + "که ".repeat(20)
        val fake = FakeStt { req ->
            when (req.language) {
                null -> SttResult.Success(loop + " Čero", 10, detectedLanguage = null)
                "en" -> SttResult.Success("this is a clean english sentence", 11)
                "fa" -> SttResult.Success("این یک جملهی تمیز است", 11)
                else -> error("unexpected language ${req.language}")
            }
        }
        val result = run(pipeline(fake), settings(profile("en", listOf("en")), profile("fa", listOf("fa")))) as PipelineResult.Success
        assertTrue("calls=${fake.calls.map { it.language }} text=${result.rawText}", fake.calls.size >= 2)
        assertTrue(result.rawText.contains("clean") || result.rawText.contains("تمیز"))
        assertFalseLoop(result.rawText)
    }

    @Test fun guardFlagOnFirstPassRetriesLockedLanguagesAndKeepsCleanest() {
        val fake = FakeStt { req ->
            when {
                req.language == null -> SttResult.Success("میگه " + "میگه ".repeat(30), 9, detectedLanguage = "fa")
                req.language == "fa" -> SttResult.Success("بذار ببینم چی میگه", 10)
                req.language == "en" -> SttResult.Success("okay let me see", 10)
                else -> error("unexpected")
            }
        }
        val result = run(pipeline(fake), settings(profile("en", listOf("en")), profile("fa", listOf("fa")))) as PipelineResult.Success
        assertEquals("بذار ببینم چی میگه", result.rawText)
        assertTrue(fake.calls.any { it.language == "fa" })
        assertTrue(fake.calls.any { it.language == "en" })
    }

    @Test fun verboseJsonRejectionFallsBackToPlainJson() {
        val fake = FakeStt { req ->
            if (req.responseFormat == "verbose_json") SttResult.Error("bad format", httpCode = 400)
            else SttResult.Success("hello there", 7, detectedLanguage = null)
        }
        val result = run(pipeline(fake), settings(profile("en", listOf("en")), profile("fa", listOf("fa")))) as PipelineResult.Success
        assertTrue(result.rawText.contains("hello", ignoreCase = true))
        assertEquals(2, fake.calls.size)
        assertEquals("verbose_json", fake.calls[0].responseFormat)
        assertEquals(null, fake.calls[1].responseFormat)
    }

    // ---- Automatic fa/az (0.1.15): sequential dual decode, winner only ----

    private fun autoSettings(prior: String = "fa"): AppSettings {
        val switched = DictationLanguageSwitch.switchAuto(emptyList(), prior)
        return AppSettings(
            profiles = switched.profiles, activeProfileId = switched.activeProfileId,
            transcriptGuard = true,
            dictationLanguageMode = DictationLanguageMode.AUTO_FA_AZ,
            autoLanguagePrior = prior,
        )
    }

    @Test fun autoModeDecodesBothPacksRestrictedAndPicksAzerbaijani() = runBlocking {
        val calls = mutableListOf<Pair<String, Set<String>>>()
        val engine = OnDeviceTranscriber { _, packId, langs ->
            calls += packId to langs
            if (packId == "tr-az") {
                SttResult.Success("mən indi evə gedirəm və çox yaxşıdır", 10,
                    detectedLanguage = "az", logpSum = -4.8, tokenCount = 16, wordCount = 7)
            } else {
                SttResult.Success("من خانه", 10,
                    detectedLanguage = "fa", logpSum = -14.4, tokenCount = 8, wordCount = 2)
            }
        }
        val result = DictationPipeline(onDevice = engine)
            .processTrimmedWav(wav, speechDurationMs = 3_000, settings = autoSettings(),
                secretsFor = { ProfileSecrets() }) as PipelineResult.Success
        assertEquals(listOf("en-fa" to setOf("fa"), "tr-az" to setOf("az")), calls)
        assertEquals("az", result.detectedLanguageCode)
        // Azerbaijani winner is written in Perso-Arabic script, never Latin.
        assertTrue(result.finalText.none { it in 'a'..'z' })
    }

    @Test fun autoModeBothSpeculativeWholeDecodesNeedNoPostEndpointDecode() = runBlocking {
        // 0.1.18 fast path: BOTH packs whole-decoded speculatively during the
        // silence; the live-final (misspelled on device) is never scored/inserted.
        var calls = 0
        val engine = OnDeviceTranscriber { _, _, _ ->
            calls++
            SttResult.Error("must not decode after endpoint")
        }
        val pcm = ShortArray(16_000 * 3) { 8000 }
        val liveFinal = ir.tipstopnetwork.tipvoice.engine.LiveFinalTranscript(
            text = "من خونه میرم غلط غلط", packId = "en-fa", languages = setOf("fa"),
            audioMs = 3_000, finishMs = 180, liveCharsBeforeFinish = 6, committedWords = 2,
            logpSum = -1.0, tokenCount = 8, wordCount = 4,
        )
        val speculativePrior = ir.tipstopnetwork.tipvoice.engine.SpeculativeAttempt(
            code = "fa", packId = "en-fa",
            result = SttResult.Success(
                "من خانه می روم", 380,
                detectedLanguage = "fa", logpSum = -2.0, tokenCount = 10, wordCount = 4,
            ),
            decodeMs = 380, startedAtSilenceMs = 600,
        )
        val speculative = ir.tipstopnetwork.tipvoice.engine.SpeculativeAttempt(
            code = "az", packId = "tr-az",
            result = SttResult.Success(
                "mən indi evə gedirəm və çox yaxşıdır", 410,
                detectedLanguage = "az", logpSum = -14.4, tokenCount = 16, wordCount = 7,
            ),
            decodeMs = 410, startedAtSilenceMs = 600,
        )
        val result = DictationPipeline(onDevice = engine).processPcm(
            pcmSamples = pcm, settings = autoSettings(),
            secretsFor = { ProfileSecrets() },
            liveFinal = liveFinal, speculative = speculative,
            speculativePrior = speculativePrior,
        ) as PipelineResult.Success
        assertEquals(0, calls)
        assertEquals("fa", result.detectedLanguageCode)
        // Winner text is the whole decode (not live), Persian corrections applied.
        assertTrue(result.finalText.contains("می‌روم"))
        assertTrue(!result.finalText.contains("غلط"))
    }

    @Test fun autoModeSpeculativeMissWholeDecodesBothPacksNotLive() = runBlocking {
        // No speculative attempts: both packs whole-decode after the endpoint
        // (0.1.15 quality), even though a usable live-final exists.
        val calls = mutableListOf<String>()
        val engine = OnDeviceTranscriber { _, packId, _ ->
            calls += packId
            if (packId == "tr-az") {
                SttResult.Success("mən indi evə gedirəm", 400, detectedLanguage = "az",
                    logpSum = -3.0, tokenCount = 12, wordCount = 4)
            } else {
                SttResult.Success("من خانه", 380, detectedLanguage = "fa",
                    logpSum = -14.4, tokenCount = 8, wordCount = 2)
            }
        }
        val pcm = ShortArray(16_000 * 3) { 8000 }
        val liveFinal = ir.tipstopnetwork.tipvoice.engine.LiveFinalTranscript(
            text = "من خانه", packId = "en-fa", languages = setOf("fa"),
            audioMs = 3_000, finishMs = 180, liveCharsBeforeFinish = 6, committedWords = 2,
            logpSum = -14.4, tokenCount = 8, wordCount = 2,
        )
        val result = DictationPipeline(onDevice = engine).processPcm(
            pcmSamples = pcm, settings = autoSettings(),
            secretsFor = { ProfileSecrets() }, liveFinal = liveFinal, speculative = null,
        ) as PipelineResult.Success
        assertEquals(listOf("en-fa", "tr-az"), calls)
        assertEquals("az", result.detectedLanguageCode)
    }

    @Test fun autoModeEmptySpeculativeRetriesWholeNeverLiveFinal() = runBlocking {
        // 0.1.19 witness 20:47: speculative az came back empty (chars=0) and
        // the old fallback scored/inserted the garbled live-final
        // (priorSource=live-final). 0.1.20: empty side whole-decodes again on
        // the trimmed audio; live-final never enters auto mode.
        val calls = mutableListOf<String>()
        val engine = OnDeviceTranscriber { _, packId, _ ->
            calls += packId
            if (packId == "tr-az") SttResult.Success(
                "ana halın necədir nə xəbər", 300, detectedLanguage = "az",
                logpSum = -4.5, tokenCount = 14, wordCount = 5)
            else SttResult.Error("fa side must come from speculative")
        }
        val pcm = ShortArray(16_000 * 3) { 8000 }
        val liveFinal = ir.tipstopnetwork.tipvoice.engine.LiveFinalTranscript(
            text = "آنا هالته تؤرجه خبر", packId = "tr-az", languages = setOf("az"),
            audioMs = 3_000, finishMs = 284, liveCharsBeforeFinish = 30, committedWords = 2,
            logpSum = -10.98, tokenCount = 17, wordCount = 5,
        )
        fun attempt(code: String, pack: String, text: String, lp: Double, tokens: Int, words: Int) =
            ir.tipstopnetwork.tipvoice.engine.SpeculativeAttempt(
                code = code, packId = pack,
                result = SttResult.Success(text, 170, detectedLanguage = code,
                    logpSum = lp, tokenCount = tokens, wordCount = words),
                decodeMs = 170, startedAtSilenceMs = 460,
            )
        val result = DictationPipeline(onDevice = engine).processPcm(
            pcmSamples = pcm, settings = autoSettings(prior = "az"),
            secretsFor = { ProfileSecrets() }, liveFinal = liveFinal,
            speculative = attempt("fa", "en-fa", "آنا هالته تؤرجه خبر", -5.54, 11, 5),
            speculativePrior = attempt("az", "tr-az", "", 0.0, 0, 0),
        ) as PipelineResult.Success
        assertEquals(listOf("tr-az"), calls)
        assertEquals("az", result.detectedLanguageCode)
        assertTrue(result.finalText.contains("حالین"))
        assertTrue(!result.finalText.contains("تؤرجه"))
    }

    @Test fun autoModeWholeFailureNeverFallsBackToLiveFinal() = runBlocking {
        // Prior whole decode fails transiently: the other pack's whole decode
        // wins alone; the live-final is not scored or inserted (0.1.20).
        // 0.1.21: a failed pack is no language evidence, so the prior (fa)
        // stays the detected/prior language even though az text inserts.
        val engine = OnDeviceTranscriber { _, packId, _ ->
            if (packId == "en-fa") SttResult.Error("native hiccup")
            else SttResult.Success("mən indi evə gedirəm", 400, detectedLanguage = "az",
                logpSum = -3.0, tokenCount = 12, wordCount = 4)
        }
        val pcm = ShortArray(16_000 * 3) { 8000 }
        val liveFinal = ir.tipstopnetwork.tipvoice.engine.LiveFinalTranscript(
            text = "سلام دنیا امروز", packId = "en-fa", languages = setOf("fa"),
            audioMs = 3_000, finishMs = 180, liveCharsBeforeFinish = 6, committedWords = 3,
            logpSum = -2.0, tokenCount = 8, wordCount = 3,
        )
        val result = DictationPipeline(onDevice = engine).processPcm(
            pcmSamples = pcm, settings = autoSettings(),
            secretsFor = { ProfileSecrets() }, liveFinal = liveFinal, speculative = null,
        ) as PipelineResult.Success
        assertEquals("fa", result.detectedLanguageCode)
        assertTrue(!result.finalText.contains("سلام"))
    }

    @Test fun autoOnePackFailedKeepsPriorAndInsertsSurvivor() = runBlocking {
        // 0.1.20 witness: az whole decode empty (chars=0), prior=az, fa won
        // by default and became the new prior. A failed pack is no language
        // evidence: survivor inserts, prior stays az.
        val engine = OnDeviceTranscriber { _, packId, _ ->
            if (packId == "tr-az") SttResult.Success("", 300, detectedLanguage = "az",
                logpSum = null, tokenCount = 0, wordCount = 0)
            else SttResult.Success("آنا چطوری به نظرت کیبورد درست کار می‌کند", 300,
                detectedLanguage = "fa", logpSum = -3.0, tokenCount = 12, wordCount = 7)
        }
        val result = DictationPipeline(onDevice = engine)
            .processTrimmedWav(wav, speechDurationMs = 3_000, settings = autoSettings(prior = "az"),
                secretsFor = { ProfileSecrets() }) as PipelineResult.Success
        assertEquals("az", result.detectedLanguageCode)
        assertTrue(result.finalText.contains("کیبورد"))
    }

    @Test fun autoWinnerTextIsSingleScriptNoLatin() = runBlocking {
        // Azerbaijani winner carrying a technical Latin token: auto mode
        // transliterates it too — no Latin letters reach the user.
        val azEngine = OnDeviceTranscriber { _, packId, _ ->
            if (packId == "tr-az") SttResult.Success(
                "mən Telegram-da evə gedirəm", 10, detectedLanguage = "az",
                logpSum = -2.0, tokenCount = 10, wordCount = 4,
            ) else SttResult.Success("من خانه", 10, detectedLanguage = "fa",
                logpSum = -14.4, tokenCount = 8, wordCount = 2)
        }
        val azResult = DictationPipeline(onDevice = azEngine)
            .processTrimmedWav(wav, speechDurationMs = 2_500, settings = autoSettings(),
                secretsFor = { ProfileSecrets() }) as PipelineResult.Success
        assertEquals("az", azResult.detectedLanguageCode)
        assertTrue(azResult.finalText.none { it in 'a'..'z' || it in 'A'..'Z' })

        // Persian winner with a leaked Latin token: transliterated, and the
        // Persian corrections around it still apply.
        val faEngine = OnDeviceTranscriber { _, packId, _ ->
            if (packId == "en-fa") SttResult.Success(
                "من خانه می روم salam", 10, detectedLanguage = "fa",
                logpSum = -2.0, tokenCount = 10, wordCount = 5,
            ) else SttResult.Success("mən evə", 10, detectedLanguage = "az",
                logpSum = -14.4, tokenCount = 6, wordCount = 2)
        }
        val faResult = DictationPipeline(onDevice = faEngine)
            .processTrimmedWav(wav, speechDurationMs = 2_500, settings = autoSettings(),
                secretsFor = { ProfileSecrets() }) as PipelineResult.Success
        assertEquals("fa", faResult.detectedLanguageCode)
        assertTrue(faResult.finalText.none { it in 'a'..'z' || it in 'A'..'Z' })
        assertTrue(faResult.finalText.contains("می‌روم"))
    }

    @Test fun autoWinnerKeepsWholeDecodeWordEndingsNotLiveTruncation() = runBlocking {
        // 0.1.18 witness: whole sentence roughly right, but word endings and
        // letters dropped — the incremental live-final tail. The inserted
        // text must be the whole decode with complete endings (ه/ا, suffixes),
        // never the truncated live text, and no guessed ending repair.
        var calls = 0
        val engine = OnDeviceTranscriber { _, _, _ -> calls++; SttResult.Error("no post decode") }
        val pcm = ShortArray(16_000 * 4) { 8000 }
        val liveFinal = ir.tipstopnetwork.tipvoice.engine.LiveFinalTranscript(
            text = "من به خونه میرم و کتابا رو میخون", packId = "en-fa", languages = setOf("fa"),
            audioMs = 4_000, finishMs = 180, liveCharsBeforeFinish = 20, committedWords = 5,
            logpSum = -1.0, tokenCount = 14, wordCount = 7,
        )
        fun attempt(code: String, pack: String, text: String, lp: Double, tokens: Int, words: Int) =
            ir.tipstopnetwork.tipvoice.engine.SpeculativeAttempt(
                code = code, packId = pack,
                result = SttResult.Success(text, 400, detectedLanguage = code,
                    logpSum = lp, tokenCount = tokens, wordCount = words),
                decodeMs = 400, startedAtSilenceMs = 600,
            )
        val result = DictationPipeline(onDevice = engine).processPcm(
            pcmSamples = pcm, settings = autoSettings(),
            secretsFor = { ProfileSecrets() }, liveFinal = liveFinal,
            speculative = attempt("az", "tr-az", "mən evə gedirəm", -12.0, 10, 3),
            speculativePrior = attempt(
                "fa", "en-fa", "من به خانه می‌روم و کتاب‌ها را می‌خوانم", -2.4, 16, 8,
            ),
        ) as PipelineResult.Success
        assertEquals(0, calls)
        assertEquals("fa", result.detectedLanguageCode)
        assertTrue(result.finalText.contains("خانه"))
        assertTrue(result.finalText.contains("کتاب‌ها"))
        assertTrue(result.finalText.contains("می‌خوانم"))
        assertTrue(!result.finalText.contains("میخون "))
    }

    @Test fun autoMixedSegmentsPickWinnerPerSegment() = runBlocking {
        // 0.1.19 witness: Persian sentence + Azerbaijani sentence in one take.
        // Whole-take choice picked fa and mangled the Azerbaijani tail; each
        // checkpoint segment now picks its own winner, no post-endpoint decode.
        var calls = 0
        val engine = OnDeviceTranscriber { _, _, _ -> calls++; SttResult.Error("no post decode") }
        fun seg(code: String, pack: String, text: String, lp: Double, tokens: Int,
                words: Int, from: Int, to: Int) =
            ir.tipstopnetwork.tipvoice.engine.SpeculativeAttempt(
                code = code, packId = pack,
                result = SttResult.Success(text, 400, detectedLanguage = code,
                    logpSum = lp, tokenCount = tokens, wordCount = words,
                    audioMs = (to - from) * 1000L / 16_000),
                decodeMs = 400, startedAtSilenceMs = 450,
                coveredFromSample = from, coveredToSample = to,
            )
        val segments = listOf(
            seg("az", "tr-az", "yeni versiya ilə danışıram", -12.0, 12, 4, 0, 64_000),
            seg("fa", "en-fa", "خب آنا با نسخه جدید دارم باهات صحبت می‌کنم", -6.0, 20, 9, 0, 64_000),
            seg("az", "tr-az", "sən halın necədir hardasan", -1.6, 12, 4, 64_000, 112_000),
            seg("fa", "en-fa", "سن هال ن جده هارداسان", -8.0, 14, 6, 64_000, 112_000),
        )
        val pcm = ShortArray(112_000) { 8000 }
        val result = DictationPipeline(onDevice = engine).processPcm(
            pcmSamples = pcm, settings = autoSettings(),
            secretsFor = { ProfileSecrets() },
            speculativeSegments = segments,
        ) as PipelineResult.Success
        assertEquals(0, calls)
        assertEquals("az", result.detectedLanguageCode)
        assertTrue(result.finalText.contains("صحبت می‌کنم"))
        assertTrue(result.finalText.contains("هارداسان"))
        assertTrue(!result.finalText.contains("جده"))
        // Single script: no Latin survives either segment.
        assertTrue(result.finalText.none { it in 'a'..'z' || it in 'A'..'Z' })
    }

    @Test fun autoModeMissingPackIsTransparentError() = runBlocking {
        val engine = OnDeviceTranscriber { _, packId, _ ->
            if (packId == "tr-az") SttResult.Error("Download the Azerbaijani language pack in TipVoice settings.")
            else SttResult.Success("سلام دنیا امروز", 10, detectedLanguage = "fa",
                logpSum = -2.0, tokenCount = 8, wordCount = 3)
        }
        val result = DictationPipeline(onDevice = engine)
            .processTrimmedWav(wav, speechDurationMs = 2_000, settings = autoSettings(),
                secretsFor = { ProfileSecrets() })
        val error = result as PipelineResult.Error
        assertTrue(error.message.contains("both packs"))
    }

    @Test fun switchAutoEnablesBothDedicatedProfilesWithPriorActive() {
        val r = DictationLanguageSwitch.switchAuto(emptyList(), "az")
        assertEquals(2, r.profiles.count { it.enabled && it.isOnDevice })
        assertEquals(DictationLanguageSwitch.AZERBAIJANI_PROFILE_ID, r.activeProfileId)
        val back = DictationLanguageSwitch.switch(r.profiles, "fa")
        assertEquals(1, back.profiles.count { it.enabled })
        assertEquals(SpeechEngine.ON_DEVICE, back.profiles.first { it.enabled }.engine)
    }

    private fun assertFalseLoop(text: String) {
        val words = text.trim().split(Regex("\\s+"))
        if (words.size >= 8) {
            val unique = words.toSet().size
            assertTrue("still looks like a loop: $text", unique > 1)
        }
    }

    private class FakeStt(val handler: (SttTranscribeRequest) -> SttResult) : SttTranscriber {
        val calls = mutableListOf<SttTranscribeRequest>()
        override suspend fun transcribe(request: SttTranscribeRequest): SttResult {
            calls += request
            return handler(request)
        }
    }
}

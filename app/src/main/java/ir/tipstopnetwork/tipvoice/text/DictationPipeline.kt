package ir.tipstopnetwork.tipvoice.text

import ir.tipstopnetwork.tipvoice.audio.AudioNormalize
import ir.tipstopnetwork.tipvoice.audio.SilenceGuard
import ir.tipstopnetwork.tipvoice.audio.WavEncoder
import ir.tipstopnetwork.tipvoice.data.AppSettings
import ir.tipstopnetwork.tipvoice.data.DictationLanguageSwitch
import ir.tipstopnetwork.tipvoice.data.LanguageOption
import ir.tipstopnetwork.tipvoice.data.Languages
import ir.tipstopnetwork.tipvoice.data.ProfileRouting
import ir.tipstopnetwork.tipvoice.data.ProfileSecrets
import ir.tipstopnetwork.tipvoice.data.RoutingPlan
import ir.tipstopnetwork.tipvoice.data.ServerProfile
import ir.tipstopnetwork.tipvoice.data.WritingStyle
import ir.tipstopnetwork.tipvoice.network.AuthHeaderProvider
import ir.tipstopnetwork.tipvoice.network.CleanupClient
import ir.tipstopnetwork.tipvoice.network.SttClient
import ir.tipstopnetwork.tipvoice.network.SttResult
import ir.tipstopnetwork.tipvoice.network.SttTranscribeRequest
import ir.tipstopnetwork.tipvoice.engine.AutoLanguageDecision
import ir.tipstopnetwork.tipvoice.engine.LanguageDetector
import ir.tipstopnetwork.tipvoice.engine.LiveFinalTranscript
import ir.tipstopnetwork.tipvoice.engine.OnDeviceTranscriber
import ir.tipstopnetwork.tipvoice.network.SttTranscriber

sealed class PipelineResult {
    data class Success(
        val finalText: String,
        val rawText: String,
        val textAfterCleanup: String,
        val sttLatencyMs: Long,
        val cleanupUsedFallback: Boolean = false,
        /** Manual dictation language ("fa"/"az") of the profile that ran. */
        val detectedLanguageCode: String? = null
    ) : PipelineResult()

    data object NoSpeech : PipelineResult()
    data class Error(val message: String) : PipelineResult()
}

class DictationPipeline(
    private val sttClient: SttTranscriber = SttClient(),
    private val cleanupClient: CleanupClient = CleanupClient(),
    /** Runs profiles whose engine is "On this phone". Null where no on-device engine exists (some tests). */
    private val onDevice: OnDeviceTranscriber? = null,
    /** tinylid detection for the opt-in automatic fa/az choice (0.1.38). Null: always manual. */
    private val languageDetector: LanguageDetector? = null
) {
    suspend fun processPcm(
        pcmSamples: ShortArray,
        settings: AppSettings,
        selectedTextForCommand: String? = null,
        appPackage: String? = null,
        secretsFor: (String) -> ProfileSecrets = { settings.activeSecrets },
        liveFinal: LiveFinalTranscript? = null,
        /**
         * Lazily finishes the live session ONLY if the whole decode fails/empties
         * (0.1.31). Finishing it unconditionally first cost 833 ms on Armin's
         * 0.1.30 log before the authoritative decode even started.
         */
        liveFinalProvider: (suspend () -> LiveFinalTranscript?)? = null
    ): PipelineResult {
        val vad = SilenceGuard.evaluate(pcmSamples, energyThreshold = settings.audio.energyThreshold)
        ir.tipstopnetwork.tipvoice.data.LiveLog.add(
            "vad",
            "trim originalMs=${vad.originalMs} trimmedMs=${vad.trimmedMs} " +
                "leadingTrimMs=${vad.leadingTrimMs} trailingTrimMs=${vad.trailingTrimMs} " +
                "speechMs=${vad.speechDurationMs} peak=${"%.3f".format(vad.peak)} " +
                "rms=${vad.rms.toInt()} vadBar=${vad.effectiveThreshold.toInt()}"
        )
        if (!vad.hasSpeech || SilenceGuard.shouldDropResult(vad.speechDurationMs)) {
            return PipelineResult.NoSpeech
        }

        // Final pass (0.1.28): the inserted text always comes from the whole-recording
        // decode of the trimmed take (FINAL_BEAM on device). The live session is preview
        // + endpoint hint only — its incremental greedy/beam-4 transcript locked in
        // mis-hearings («برقصیم» -> «برقزیم» on Armin's 0.1.27 device samples). It stays
        // only as the last fallback when the whole decode is empty or fails, so the
        // user's words are never lost.
        val plan = ProfileRouting.plan(settings)
        val lockedProfile = (plan as? RoutingPlan.Locked)?.profile
        val lockedPackId = lockedProfile?.takeIf { it.isOnDevice }?.packId

        // Quiet-voice rescue (0.1.37): a low-but-real peak is lifted toward a healthy level
        // before the final decode (device log peak 0.215 decoded blank). Silence never reaches
        // here — SilenceGuard already required sustained speech above the adaptive bar.
        val normalized = AudioNormalize.normalizePeak(vad.trimmedSamples)
        if (normalized.gain > 1.0) {
            ir.tipstopnetwork.tipvoice.data.LiveLog.add(
                "audio",
                "normalize peak=${"%.3f".format(normalized.peakBefore)} gain=${"%.2f".format(normalized.gain)}"
            )
        }
        val wavBytes = WavEncoder.encodePcm16ToWav(normalized.samples)
        // Automatic fa/az (0.1.38, opt-in): tinylid judges the finished, trimmed take
        // before the final decode — the safest point (the live preview stays in the
        // manual language). A confident verdict for the other language reroutes only
        // this dictation to that language's dedicated profile; the manual setting and
        // the active profile never change. Server profiles are never rerouted.
        val autoProfile = autoLanguageProfile(settings, lockedProfile, normalized.samples, vad.speechDurationMs)
        val whole = processTrimmedWav(
            wavBytes = wavBytes,
            speechDurationMs = vad.speechDurationMs,
            settings = settings,
            profileOverride = autoProfile,
            selectedTextForCommand = selectedTextForCommand,
            appPackage = appPackage,
            secretsFor = secretsFor
        )
        val wholeOutcome = when (whole) {
            is PipelineResult.Success -> FinalPassChoice.WholeOutcome.SUCCESS
            is PipelineResult.NoSpeech -> FinalPassChoice.WholeOutcome.EMPTY
            is PipelineResult.Error -> FinalPassChoice.WholeOutcome.ERROR
        }
        // Whole decode succeeded: never pay the live-finish cost at all.
        val resolvedLiveFinal = if (wholeOutcome == FinalPassChoice.WholeOutcome.SUCCESS) {
            liveFinal
        } else {
            liveFinal ?: liveFinalProvider?.invoke()
        }
        // The live session previewed in the manual language; when automatic detection
        // rerouted this take, its text is the wrong language and never a fallback.
        if (autoProfile == null &&
            FinalPassChoice.decide(resolvedLiveFinal, lockedPackId, vad.originalMs.toLong(), wholeOutcome) ==
            FinalPassChoice.Decision.USE_LIVE_FINAL && resolvedLiveFinal != null && lockedProfile != null
        ) {
            ir.tipstopnetwork.tipvoice.data.LiveLog.add(
                "asr",
                "final source=live-fallback reason=whole-${wholeOutcome.name.lowercase()} " +
                    "livePack=${resolvedLiveFinal.packId} liveAudioMs=${resolvedLiveFinal.audioMs} " +
                    "recordedMs=${vad.originalMs} liveChars=${resolvedLiveFinal.text.length}"
            )
            val fallback = finish(
                raw = resolvedLiveFinal.text,
                profile = lockedProfile,
                secrets = secretsFor(lockedProfile.id),
                settings = settings,
                selectedTextForCommand = selectedTextForCommand,
                appPackage = appPackage,
                latencyMs = resolvedLiveFinal.finishMs
            )
            // Guard rejected even the fallback text: keep the whole-decode verdict.
            return if (fallback is PipelineResult.Success) fallback else whole
        }
        ir.tipstopnetwork.tipvoice.data.LiveLog.add(
            "asr",
            "final source=whole-decode outcome=${wholeOutcome.name.lowercase()} " +
                "liveChars=${resolvedLiveFinal?.text?.length ?: 0} recordedMs=${vad.originalMs} liveFinishSkipped=${wholeOutcome == FinalPassChoice.WholeOutcome.SUCCESS && liveFinalProvider != null}"
        )
        return whole
    }

    suspend fun processTrimmedWav(
        wavBytes: ByteArray,
        speechDurationMs: Int,
        settings: AppSettings,
        selectedTextForCommand: String? = null,
        appPackage: String? = null,
        secretsFor: (String) -> ProfileSecrets = { settings.activeSecrets },
        /** Per-dictation profile from automatic fa/az detection; null: the manual plan. */
        profileOverride: ServerProfile? = null
    ): PipelineResult {
        if (SilenceGuard.shouldDropResult(speechDurationMs)) {
            return PipelineResult.NoSpeech
        }

        val prompt = DictionarySnippetProcessor.buildSttPrompt(settings.dictionaryTerms)
        val effectivePlan = profileOverride?.let { RoutingPlan.Locked(it) } ?: ProfileRouting.plan(settings)
        return when (val plan = effectivePlan) {
            RoutingPlan.None ->
                PipelineResult.Error("No profile set up. Download a language pack or add your server in TipVoice settings.")
            is RoutingPlan.Locked -> {
                var result = transcribe(plan.profile, secretsFor, wavBytes, prompt, plan.profile.languageHint, verbose = false)
                var usedProfile = plan.profile
                // Optional-server fallback (0.1.35): if the user's own server
                // errors/times out, retry once on the phone with the matching
                // on-device profile instead of losing the dictation. Nothing
                // is sent anywhere else; with no on-device pack the original
                // server error is reported unchanged.
                if (result is SttResult.Error && !plan.profile.isOnDevice && onDevice != null) {
                    val wanted = plan.profile.languageCodes.ifEmpty {
                        setOf(settings.dictationLanguageMode.stored)
                    }
                    val fallbackProfile = settings.profiles
                        .filter { it.isOnDevice && it.packId.isNotBlank() }
                        .maxByOrNull { it.languageCodes.intersect(wanted).size }
                        ?.takeIf { it.languageCodes.intersect(wanted).isNotEmpty() }
                    if (fallbackProfile != null) {
                        val retry = transcribe(fallbackProfile, secretsFor, wavBytes, prompt, fallbackProfile.languageHint, verbose = false)
                        ir.tipstopnetwork.tipvoice.data.LiveLog.add(
                            "asr",
                            "server-fallback outcome=${if (retry is SttResult.Success) "on-device-ok" else "on-device-failed"} pack=${fallbackProfile.packId}"
                        )
                        if (retry is SttResult.Success) {
                            result = retry
                            usedProfile = fallbackProfile
                        }
                    }
                }
                when (result) {
                    is SttResult.Error -> PipelineResult.Error(result.message)
                    is SttResult.Success -> finish(
                        raw = result.text,
                        profile = usedProfile,
                        secrets = secretsFor(usedProfile.id),
                        settings = settings,
                        selectedTextForCommand = selectedTextForCommand,
                        appPackage = appPackage,
                        latencyMs = result.latencyMs
                    )
                }
            }
        }
    }

    /**
     * The dedicated profile to decode this take with when automatic fa/az detection
     * confidently hears the other language, or null to keep the manual plan.
     * Logs language/probability/decision only — never user text.
     */
    private suspend fun autoLanguageProfile(
        settings: AppSettings,
        lockedProfile: ServerProfile?,
        samples: ShortArray,
        speechMs: Int,
    ): ServerProfile? {
        val detector = languageDetector
        val manual = settings.dictationLanguageMode.stored
        val onDeviceProfile = lockedProfile?.isOnDevice == true
        // Cheap gates first: no native call when off, on a server profile, or too short.
        val preCheck = AutoLanguageDecision.decide(
            autoEnabled = settings.autoDetectLanguage && detector != null,
            onDeviceProfile = onDeviceProfile,
            manualCode = manual,
            speechMs = speechMs,
            detection = null,
            packInstalled = { false },
        )
        if (preCheck.reason != AutoLanguageDecision.Reason.NO_DETECTION) {
            if (settings.autoDetectLanguage) {
                ir.tipstopnetwork.tipvoice.data.LiveLog.add(
                    "lid", "auto manual=$manual speechMs=$speechMs decision=${preCheck.reason.name.lowercase()}"
                )
            }
            return null
        }
        val detection = detector!!.detect(samples, AutoLanguageDecision.CANDIDATES)
        val decision = AutoLanguageDecision.decide(
            autoEnabled = true,
            onDeviceProfile = true,
            manualCode = manual,
            speechMs = speechMs,
            detection = detection,
            packInstalled = { code -> detector.isPackInstalled(DictationLanguageSwitch.packFor(code)) },
        )
        ir.tipstopnetwork.tipvoice.data.LiveLog.add(
            "lid",
            "auto manual=$manual detected=${detection?.language ?: "none"} " +
                "p=${detection?.let { "%.3f".format(it.probability) } ?: "-"} speechMs=$speechMs " +
                "decision=${decision.reason.name.lowercase()} lang=${decision.language}"
        )
        if (!decision.switched) return null
        // Reuse the dedicated profile if it exists (even disabled — this dictation only),
        // else synthesize the same shape DictationLanguageSwitch would create. The stored
        // profiles/active/manual mode are not touched.
        return DictationLanguageSwitch.profileFor(settings.profiles, decision.language)
            ?.copy(enabled = true)
            ?: ServerProfile(
                id = DictationLanguageSwitch.idFor(decision.language),
                name = DictationLanguageSwitch.nameFor(decision.language),
                authType = ir.tipstopnetwork.tipvoice.data.AuthType.NONE,
                languages = listOf(decision.language),
                enabled = true,
                engine = ir.tipstopnetwork.tipvoice.data.SpeechEngine.ON_DEVICE,
                packId = DictationLanguageSwitch.packFor(decision.language),
            )
    }

    private suspend fun transcribe(
        profile: ServerProfile,
        secretsFor: (String) -> ProfileSecrets,
        wavBytes: ByteArray,
        prompt: String?,
        language: String?,
        verbose: Boolean,
        /** On-device only: languages to recognise in when [language] is null (empty: the profile's, or the whole pack). */
        deviceLangs: Set<String>? = null
    ): SttResult {
        if (profile.isOnDevice) {
            val engine = onDevice ?: return SttResult.Error("The on-device engine is not available.")
            val langs = language?.let { setOf(it) } ?: deviceLangs ?: profile.languageCodes
            return engine.transcribe(wavBytes, profile.packId, langs)
        }
        val secrets = secretsFor(profile.id)
        val authHeader = try {
            AuthHeaderProvider.buildAuthHeader(profile, secrets)
        } catch (e: IllegalArgumentException) {
            return SttResult.Error(e.message ?: "Invalid authentication configuration.")
        }
        return sttClient.transcribe(
            SttTranscribeRequest(
                baseUrl = profile.baseUrl,
                audioWavBytes = wavBytes,
                model = profile.sttModel,
                language = language,
                prompt = prompt,
                authHeader = authHeader,
                trustUserCa = profile.trustUserCa,
                responseFormat = if (verbose) "verbose_json" else null
            )
        )
    }

    private suspend fun finish(
        raw: String,
        profile: ServerProfile,
        secrets: ProfileSecrets,
        settings: AppSettings,
        selectedTextForCommand: String?,
        appPackage: String?,
        latencyMs: Long,
        inspected: GuardResult? = null
    ): PipelineResult {
        val langs = profile.languageCodes.ifEmpty { settings.effectiveLanguages }
        val guard = inspected ?: TranscriptGuard.inspect(raw, langs, settings.transcriptGuard)
        val rawText = guard.text
        if (rawText.isBlank()) return PipelineResult.NoSpeech

        val isCommand = !selectedTextForCommand.isNullOrBlank()
        val languageOption = Languages.optionFor(profile.languageCodes)
        val language = CleanupRules.detectLanguage(rawText, languageOption)
        // LLM cleanup/command rewrite is opt-in per profile (0.1.35): a
        // selection alone never sends text to an LLM server the user did
        // not explicitly enable for this profile.
        val shouldRunCleanup = profile.cleanupEnabled &&
            (isCommand || CleanupRules.shouldClean(settings.cleanup, rawText, languageOption))
        var workingText = rawText
        var fallbackUsed = false

        val style = if (isCommand) WritingStyle.AS_SPOKEN else settings.styles.styleFor(settings.styles.categoryFor(appPackage))
        val styleHint = StyleFormatter.promptHint(style, language)

        if (shouldRunCleanup) {
            val cleanupResult = cleanupClient.cleanup(
                rawText = rawText,
                llmBaseUrl = profile.llmUrl,
                model = profile.llmModel,
                systemPrompt = profile.llmPrompt + CleanupRules.addendum(settings.cleanup, language) +
                    styleHint.let { if (it.isEmpty()) "" else "\n- $it" },
                dictionaryTerms = settings.dictionaryTerms,
                apiKey = secrets.llmApiKey,
                trustUserCa = profile.trustUserCa,
                selectedTextForCommand = selectedTextForCommand
            )
            workingText = cleanupResult.text
            fallbackUsed = cleanupResult.usedFallback
        }

        val styled = StyleFormatter.apply(workingText, style)
        val expanded = DictionarySnippetProcessor.applySnippets(styled, settings.snippets)
        // Azerbaijani: Latin model output becomes Perso-Arabic script here, and the
        // Persian cleaner (می‌/نمی‌, ها/های, spoken Persian punctuation) never touches it.
        val normalized = if (language == "az" || languageOption == LanguageOption.AZERBAIJANI) {
            AzerbaijaniText.convert(expanded, keepTechnical = true)
        } else {
            PersianTextNormalizer.normalize(
                text = expanded,
                forcePersian = language == "fa" || languageOption == LanguageOption.PERSIAN
            )
        }

        return PipelineResult.Success(
            finalText = normalized,
            rawText = rawText,
            textAfterCleanup = workingText,
            sttLatencyMs = latencyMs,
            cleanupUsedFallback = fallbackUsed,
            detectedLanguageCode = profile.languageCodes.singleOrNull()
                ?.takeIf { DictationLanguageSwitch.isSupported(it) } ?: language
        )
    }
}

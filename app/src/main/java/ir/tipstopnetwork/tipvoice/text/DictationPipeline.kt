package ir.tipstopnetwork.tipvoice.text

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
    private val onDevice: OnDeviceTranscriber? = null
) {
    suspend fun processPcm(
        pcmSamples: ShortArray,
        settings: AppSettings,
        selectedTextForCommand: String? = null,
        appPackage: String? = null,
        secretsFor: (String) -> ProfileSecrets = { settings.activeSecrets },
        liveFinal: LiveFinalTranscript? = null
    ): PipelineResult {
        val vad = SilenceGuard.evaluate(pcmSamples, energyThreshold = settings.audio.energyThreshold)
        ir.tipstopnetwork.tipvoice.data.LiveLog.add(
            "vad",
            "trim originalMs=${vad.originalMs} trimmedMs=${vad.trimmedMs} " +
                "leadingTrimMs=${vad.leadingTrimMs} trailingTrimMs=${vad.trailingTrimMs} " +
                "speechMs=${vad.speechDurationMs}"
        )
        if (!vad.hasSpeech || SilenceGuard.shouldDropResult(vad.speechDurationMs)) {
            return PipelineResult.NoSpeech
        }

        // Incremental final pass: when the live session heard the whole take for the one
        // locked on-device profile, its finished transcript is the final text — cleanup,
        // style and Persian normalisation below still run exactly as for a fresh decode.
        val plan = ProfileRouting.plan(settings)
        val lockedPackId = (plan as? RoutingPlan.Locked)?.profile
            ?.takeIf { it.isOnDevice }?.packId
        if (FinalPassChoice.decide(liveFinal, lockedPackId, vad.originalMs.toLong()) ==
            FinalPassChoice.Decision.USE_LIVE_FINAL && liveFinal != null
        ) {
            val profile = (plan as RoutingPlan.Locked).profile
            return finish(
                raw = liveFinal.text,
                profile = profile,
                secrets = secretsFor(profile.id),
                settings = settings,
                selectedTextForCommand = selectedTextForCommand,
                appPackage = appPackage,
                latencyMs = liveFinal.finishMs
            )
        }
        if (liveFinal != null) {
            ir.tipstopnetwork.tipvoice.data.LiveLog.add(
                "asr",
                "final source=whole-decode reason=live-final-not-usable " +
                    "livePack=${liveFinal.packId} lockedPack=$lockedPackId " +
                    "liveAudioMs=${liveFinal.audioMs} recordedMs=${vad.originalMs} " +
                    "liveChars=${liveFinal.text.length}"
            )
        }

        val wavBytes = WavEncoder.encodePcm16ToWav(vad.trimmedSamples)
        return processTrimmedWav(
            wavBytes = wavBytes,
            speechDurationMs = vad.speechDurationMs,
            settings = settings,
            selectedTextForCommand = selectedTextForCommand,
            appPackage = appPackage,
            secretsFor = secretsFor
        )
    }

    suspend fun processTrimmedWav(
        wavBytes: ByteArray,
        speechDurationMs: Int,
        settings: AppSettings,
        selectedTextForCommand: String? = null,
        appPackage: String? = null,
        secretsFor: (String) -> ProfileSecrets = { settings.activeSecrets }
    ): PipelineResult {
        if (SilenceGuard.shouldDropResult(speechDurationMs)) {
            return PipelineResult.NoSpeech
        }

        val prompt = DictionarySnippetProcessor.buildSttPrompt(settings.dictionaryTerms)
        return when (val plan = ProfileRouting.plan(settings)) {
            RoutingPlan.None ->
                PipelineResult.Error("No profile set up. Download a language pack or add your server in TipVoice settings.")
            is RoutingPlan.Locked -> {
                val result = transcribe(plan.profile, secretsFor, wavBytes, prompt, plan.profile.languageHint, verbose = false)
                when (result) {
                    is SttResult.Error -> PipelineResult.Error(result.message)
                    is SttResult.Success -> finish(
                        raw = result.text,
                        profile = plan.profile,
                        secrets = secretsFor(plan.profile.id),
                        settings = settings,
                        selectedTextForCommand = selectedTextForCommand,
                        appPackage = appPackage,
                        latencyMs = result.latencyMs
                    )
                }
            }
        }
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
        val shouldRunCleanup = isCommand ||
            (profile.cleanupEnabled && CleanupRules.shouldClean(settings.cleanup, rawText, languageOption))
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

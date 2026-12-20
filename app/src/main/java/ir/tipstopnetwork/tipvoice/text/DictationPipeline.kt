package ir.tipstopnetwork.tipvoice.text

import ir.tipstopnetwork.tipvoice.audio.SilenceGuard
import ir.tipstopnetwork.tipvoice.audio.WavEncoder
import ir.tipstopnetwork.tipvoice.data.AppSettings
import ir.tipstopnetwork.tipvoice.data.DictationLanguageMode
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
        /** Winning dictation language ("fa"/"az") when known; drives the auto-mode prior. */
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
        liveFinal: LiveFinalTranscript? = null,
        /** Speculative non-prior whole decode finished during the silence (0.1.16). */
        speculative: ir.tipstopnetwork.tipvoice.engine.SpeculativeAttempt? = null,
        /** Speculative prior whole decode finished during the silence (0.1.18). */
        speculativePrior: ir.tipstopnetwork.tipvoice.engine.SpeculativeAttempt? = null,
        /** Per-segment speculative attempts, both packs (0.1.19 segment choice). */
        speculativeSegments: List<ir.tipstopnetwork.tipvoice.engine.SpeculativeAttempt> = emptyList()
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
        // Automatic fa/az never inserts the provisional live-final text: the buffered audio
        // is re-decoded with both packs below and only the winner is finished/inserted.
        val autoFaAz = settings.dictationLanguageMode == DictationLanguageMode.AUTO_FA_AZ
        val lockedPackId = if (autoFaAz) null else (plan as? RoutingPlan.Locked)?.profile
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
        if (autoFaAz) {
            return routeFaAzAuto(
                wavBytes, vad.speechDurationMs, settings, selectedTextForCommand,
                appPackage, secretsFor, liveFinal, vad.originalMs.toLong(), speculative,
                speculativePrior, speculativeSegments,
            )
        }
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
        if (settings.dictationLanguageMode == DictationLanguageMode.AUTO_FA_AZ) {
            return routeFaAzAuto(wavBytes, speechDurationMs, settings, selectedTextForCommand, appPackage, secretsFor)
        }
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
            is RoutingPlan.Auto -> routeAuto(
                plan = plan,
                wavBytes = wavBytes,
                prompt = prompt,
                settings = settings,
                selectedTextForCommand = selectedTextForCommand,
                appPackage = appPackage,
                secretsFor = secretsFor
            )
        }
    }

    /**
     * Automatic Persian/Azerbaijani (0.1.15, faster 0.1.16/17, whole-quality
     * 0.1.18): [AutoLanguageChoice] picks between the two packs, each restricted
     * to its language. 0.1.15 decoded BOTH packs sequentially after the endpoint
     * (device log: 616+612 ms on top of a 1.9 s silence, ~3.5 s to insert).
     * 0.1.16/17 scored/inserted the prior language from the incremental
     * live-final (beam 4, greedy mid-sentence refreshes) — fast (finalPass
     * 215/89 ms on device) but Armin reported the automatic text full of
     * spelling errors. So 0.1.18 whole-decodes BOTH packs speculatively during
     * the trailing silence / periodic checkpoints (beam 5, separate engine,
     * other pack first, then prior; witness decodes 353-522 ms each fit inside
     * the 1.5-1.9 s silence wait), scores whole-vs-whole logp, and inserts the
     * winner's whole-decode text through the same [finish] corrections as the
     * manual path. 0.1.20: the live-final is NEVER scored or inserted in auto
     * mode — Armin's 0.1.19 short-Azerbaijani witness had an empty speculative
     * az decode (chars=0), the old last-resort fallback scored/inserted the
     * garbled live-final (priorSource=live-final) and the take came out
     * mangled. An empty/failed speculative side whole-decodes again on the
     * trimmed audio after the endpoint (source=whole-retry); if that also
     * fails, the other pack's whole decode wins alone or the error is shown —
     * never a fake score. Never two live sessions.
     * A missing pack is reported transparently instead of silently guessing.
     */
    private suspend fun routeFaAzAuto(
        wavBytes: ByteArray,
        speechDurationMs: Int,
        settings: AppSettings,
        selectedTextForCommand: String?,
        appPackage: String?,
        secretsFor: (String) -> ProfileSecrets,
        liveFinal: LiveFinalTranscript? = null,
        recordedMs: Long = 0L,
        speculative: ir.tipstopnetwork.tipvoice.engine.SpeculativeAttempt? = null,
        speculativePrior: ir.tipstopnetwork.tipvoice.engine.SpeculativeAttempt? = null,
        speculativeSegments: List<ir.tipstopnetwork.tipvoice.engine.SpeculativeAttempt> = emptyList(),
    ): PipelineResult {
        val faProfile = DictationLanguageSwitch.profileFor(settings.profiles, "fa")
        val azProfile = DictationLanguageSwitch.profileFor(settings.profiles, "az")
        if (faProfile == null || azProfile == null) {
            return PipelineResult.Error(
                "Automatic Persian/Azerbaijani needs both language packs. " +
                    "Choose Persian or Azerbaijani in TipVoice settings, or download the missing pack."
            )
        }
        val engine = onDevice ?: return PipelineResult.Error("The on-device engine is not available.")
        // Segment-level choice (0.1.19): a mixed fa+az take must not be decided
        // as one block. When checkpoint segments cover the take, each segment
        // picks its own winner; anything doubtful falls through to the
        // whole-take choice below.
        routeFaAzSegments(
            speculativeSegments, settings, selectedTextForCommand, appPackage,
            secretsFor, faProfile, azProfile, recordedMs,
        )?.let { return it }
        val started = System.currentTimeMillis()
        var postEndpointDecodeMs = 0L
        val prior = if (settings.autoLanguagePrior == "az") "az" else "fa"
        val other = if (prior == "az") "fa" else "az"
        val priorProfile = if (prior == "az") azProfile else faProfile
        val otherProfile = if (other == "az") azProfile else faProfile
        // 0.1.20: live-final never enters auto scoring/insertion (see above).
        // A speculative side counts only with real text; an empty speculative
        // decode (chars=0 in the witness) is a failed side and whole-decodes
        // again on the trimmed audio.
        suspend fun wholePost(packId: String, code: String): SttResult {
            val t0 = System.currentTimeMillis()
            val r = engine.transcribe(wavBytes, packId, setOf(code))
            postEndpointDecodeMs += System.currentTimeMillis() - t0
            return r
        }
        fun specUsable(
            attempt: ir.tipstopnetwork.tipvoice.engine.SpeculativeAttempt?,
            code: String, packId: String,
        ): Boolean {
            val r = attempt?.result as? SttResult.Success ?: return false
            return attempt.code == code && attempt.packId == packId &&
                r.text.isNotBlank() && r.tokenCount > 0
        }
        val priorSpecHit = specUsable(speculativePrior, prior, priorProfile.packId)
        val priorSource: String
        val priorResult: SttResult
        if (priorSpecHit) {
            priorSource = "whole-speculative"
            priorResult = speculativePrior!!.result
        } else {
            // Speculative attempt existed but was empty/failed: retry whole.
            priorSource = if (speculativePrior != null) "whole-retry" else "whole-post"
            priorResult = wholePost(priorProfile.packId, prior)
        }
        val otherSpecHit = specUsable(speculative, other, otherProfile.packId)
        val otherSource: String
        val otherResult: SttResult
        if (otherSpecHit) {
            otherSource = "whole-speculative"
            otherResult = speculative!!.result
        } else {
            otherSource = if (speculative != null) "whole-retry" else "whole-post"
            otherResult = wholePost(otherProfile.packId, other)
        }
        val faResult = if (prior == "fa") priorResult else otherResult
        val azResult = if (prior == "az") priorResult else otherResult
        val faSource = if (prior == "fa") priorSource else otherSource
        val azSource = if (prior == "az") priorSource else otherSource
        ir.tipstopnetwork.tipvoice.data.LiveLog.add(
            "asr",
            "speculative=${if (priorSpecHit && otherSpecHit) "hit" else "miss"} " +
                "priorSpeculativeDecodeMs=${speculativePrior?.decodeMs ?: 0} " +
                "otherSpeculativeDecodeMs=${speculative?.decodeMs ?: 0} " +
                "priorSource=$priorSource otherSource=$otherSource " +
                "postEndpointDecodeMs=$postEndpointDecodeMs"
        )
        // Missing pack: say so, do not silently fall back to one language.
        listOf(faResult, azResult).filterIsInstance<SttResult.Error>()
            .firstOrNull { it.message.startsWith("Download the") }
            ?.let { return PipelineResult.Error(it.message + " Automatic Persian/Azerbaijani needs both packs installed.") }
        // A blank whole decode is a failed side, never a scored attempt.
        val faSuccess = (faResult as? SttResult.Success)?.takeIf { it.text.isNotBlank() }
        val azSuccess = (azResult as? SttResult.Success)?.takeIf { it.text.isNotBlank() }
        if (faSuccess == null && azSuccess == null) {
            val message = (faResult as? SttResult.Error)?.message
                ?: (azResult as? SttResult.Error)?.message ?: "On-device transcription failed."
            return PipelineResult.Error(message)
        }
        if (faSuccess == null || azSuccess == null) {
            // One pack failed transiently (not a missing download): keep the dictation.
            val only = faSuccess ?: azSuccess!!
            val profile = if (faSuccess != null) faProfile else azProfile
            val failedCode = if (faSuccess == null) "fa" else "az"
            ir.tipstopnetwork.tipvoice.data.LiveLog.add(
                "asr", "auto-lang one-pack-failed winner=${profile.languageCodes.singleOrNull()} " +
                    "failed=$failedCode prior=$prior " +
                    "winnerSource=${if (faSuccess != null) faSource else azSource} " +
                    "postEndpointDecodeMs=$postEndpointDecodeMs"
            )
            val finished = finish(only.text, profile, secretsFor(profile.id), settings,
                selectedTextForCommand, appPackage, System.currentTimeMillis() - started,
                scriptPure = true)
            // 0.1.21: a failed pack is no evidence about the language, so it
            // must not flip the auto prior — Armin's 0.1.20 log had az empty
            // (chars=0) with prior=az and fa silently won AND became the new
            // prior, making the next Azerbaijani take start from fa. The
            // surviving text is still inserted; the prior stays where it was.
            return if (finished is PipelineResult.Success) {
                finished.copy(detectedLanguageCode = prior)
            } else {
                finished
            }
        }
        fun attempt(code: String, result: SttResult.Success): AutoLanguageChoice.Attempt {
            val guard = TranscriptGuard.inspect(result.text, setOf(code), settings.transcriptGuard)
            return AutoLanguageChoice.Attempt(
                code = code, text = guard.text, logpSum = result.logpSum,
                tokenCount = result.tokenCount, wordCount = result.wordCount, damage = guard.damage,
            )
        }
        val decision = AutoLanguageChoice.choose(
            attempt("fa", faSuccess), attempt("az", azSuccess),
            speechMs = speechDurationMs.toLong(), prior = settings.autoLanguagePrior,
        )
        ir.tipstopnetwork.tipvoice.data.LiveLog.add(
            "asr", AutoLanguageChoice.logLine(decision, speechDurationMs.toLong(), settings.autoLanguagePrior) +
                " winnerSource=${if (decision.winner.attempt.code == "az") azSource else faSource}" +
                " faSource=$faSource azSource=$azSource" +
                " postEndpointDecodeMs=$postEndpointDecodeMs" +
                " dualDecodeMs=${System.currentTimeMillis() - started}"
        )
        val winnerProfile = if (decision.winner.attempt.code == "az") azProfile else faProfile
        val winnerRaw = if (decision.winner.attempt.code == "az") azSuccess.text else faSuccess.text
        val finished = finish(
            raw = winnerRaw, profile = winnerProfile, secrets = secretsFor(winnerProfile.id),
            settings = settings, selectedTextForCommand = selectedTextForCommand,
            appPackage = appPackage, latencyMs = System.currentTimeMillis() - started,
            scriptPure = true,
        )
        // 0.1.23: a narrow whole-take win must not flip the prior and cascade
        // into the next takes (19:59 witness: fa won the long az take, prior
        // flipped to fa, following takes started from the wrong prior).
        // Insert the winner text; flip the prior only on a clear margin.
        return if (finished is PipelineResult.Success &&
            decision.winner.attempt.code != prior && decision.margin < 0.6
        ) {
            finished.copy(detectedLanguageCode = prior)
        } else {
            finished
        }
    }

    /**
     * Segment-level automatic fa/az (0.1.19). Groups the speculative segment
     * attempts by covered sample range; needs at least two segments, both
     * packs successful in each, contiguous coverage of the take. Each segment
     * is scored alone ([AutoSegmentChoice], neighbour smoothing for short
     * uncertain segments), finished with only its winner language's
     * corrections, and joined. Returns null on any doubt — the caller then
     * runs the whole-take choice, exactly the 0.1.18 behaviour.
     */
    private suspend fun routeFaAzSegments(
        segments: List<ir.tipstopnetwork.tipvoice.engine.SpeculativeAttempt>,
        settings: AppSettings,
        selectedTextForCommand: String?,
        appPackage: String?,
        secretsFor: (String) -> ProfileSecrets,
        faProfile: ServerProfile,
        azProfile: ServerProfile,
        recordedMs: Long,
    ): PipelineResult? {
        fun reject(reason: String): PipelineResult? {
            // Numeric-only: why the segment path fell back to whole-take.
            // Silent fallback hid the 0.1.22 mixing root for a full version.
            ir.tipstopnetwork.tipvoice.data.LiveLog.add(
                "asr", "auto-seg rejected reason=$reason attempts=${segments.size}"
            )
            return null
        }
        if (segments.size < 4) return reject("few-attempts")
        val groups = segments.groupBy { it.coveredFromSample to it.coveredToSample }
            .entries.sortedBy { it.key.first }
        if (groups.size < 2) return reject("few-groups")
        // Coverage: starts at the take's beginning, no gaps (the tail segment
        // may overlap the previous one), reaches near the end of the take.
        if (groups.first().key.first > 16_000) return reject("head-gap")
        for (i in 1 until groups.size) {
            if (groups[i].key.first > groups[i - 1].key.second) return reject("coverage-gap")
        }
        if (recordedMs > 0 && groups.last().key.second / 16L < recordedMs - 800) {
            return reject("tail-gap")
        }
        val inputs = mutableListOf<AutoSegmentChoice.SegmentInput>()
        val rawBySegment = mutableListOf<Pair<String, String>>() // fa raw, az raw
        for ((range, attempts) in groups) {
            val fa = attempts.firstOrNull { it.code == "fa" }?.result as? SttResult.Success
            val az = attempts.firstOrNull { it.code == "az" }?.result as? SttResult.Success
            if (fa == null || az == null) return reject("segment-error")
            // 0.1.23 root fix: a blank side in a segment is DECISIVE evidence
            // for the other language in that segment (forced-language blank
            // on mismatched speech, host-proven 0.1.22), not doubt about the
            // whole path. The 0.1.20 rule (any blank segment -> whole-take)
            // is what flipped Armin's 17 s Azerbaijani take to fa on
            // 2026-12-20 19:59: segment 1 az blank killed segment choice,
            // then the merged az score was poisoned null and fa won whole.
            // Both sides blank = silence segment, skipped.
            if (fa.text.isBlank() && az.text.isBlank()) continue
            fun attempt(code: String, result: SttResult.Success): AutoLanguageChoice.Attempt {
                val guard = TranscriptGuard.inspect(result.text, setOf(code), settings.transcriptGuard)
                return AutoLanguageChoice.Attempt(
                    code = code, text = guard.text, logpSum = result.logpSum,
                    tokenCount = result.tokenCount, wordCount = result.wordCount,
                    damage = guard.damage,
                )
            }
            val rangeMs = (range.second - range.first) * 1000L / 16_000
            val speechMs = maxOf(fa.audioMs, az.audioMs).takeIf { it > 0 }
                ?.coerceIn(400L, maxOf(400L, rangeMs)) ?: rangeMs.coerceAtLeast(400L)
            inputs += AutoSegmentChoice.SegmentInput(attempt("fa", fa), attempt("az", az), speechMs)
            rawBySegment += fa.text to az.text
        }
        if (inputs.size < 2) return reject("few-segments")
        val started = System.currentTimeMillis()
        val decisions = AutoSegmentChoice.chooseAll(inputs, settings.autoLanguagePrior)
        val finishedParts = mutableListOf<Pair<String, String>>()
        val rawParts = mutableListOf<Pair<String, String>>()
        for (d in decisions) {
            val faWords = inputs[d.index].fa.wordCount
            val azWords = inputs[d.index].az.wordCount
            ir.tipstopnetwork.tipvoice.data.LiveLog.add(
                "asr",
                "auto-seg index=${d.index} winner=${d.winnerCode} " +
                    "margin=${"%.3f".format(d.decision.margin)} faWords=$faWords azWords=$azWords " +
                    "faScore=${"%.3f".format(if (d.winnerCode == "fa") d.decision.winner.score else d.decision.loser.score)} " +
                    "azScore=${"%.3f".format(if (d.winnerCode == "az") d.decision.winner.score else d.decision.loser.score)} " +
                    "speechMs=${inputs[d.index].speechMs} smoothed=${d.smoothed}"
            )
            val profile = if (d.winnerCode == "az") azProfile else faProfile
            val raw = if (d.winnerCode == "az") rawBySegment[d.index].second
                else rawBySegment[d.index].first
            if (raw.isBlank()) continue
            val finished = finish(
                raw = raw, profile = profile, secrets = secretsFor(profile.id),
                settings = settings, selectedTextForCommand = selectedTextForCommand,
                appPackage = appPackage, latencyMs = 0, scriptPure = true,
            )
            if (finished is PipelineResult.Success) {
                finishedParts += d.winnerCode to finished.finalText
                rawParts += d.winnerCode to raw
            }
        }
        if (finishedParts.isEmpty()) return null
        val finalText = AutoSegmentChoice.joinSegments(finishedParts)
        if (finalText.isBlank()) return null
        ir.tipstopnetwork.tipvoice.data.LiveLog.add(
            "asr",
            "auto-lang segments=${decisions.size} " +
                "winners=${decisions.joinToString(",") { it.winnerCode }} " +
                "postEndpointDecodeMs=0 dualDecodeMs=${System.currentTimeMillis() - started}"
        )
        return PipelineResult.Success(
            finalText = finalText,
            rawText = AutoSegmentChoice.joinSegments(rawParts),
            textAfterCleanup = finalText,
            sttLatencyMs = System.currentTimeMillis() - started,
            detectedLanguageCode = decisions.last().winnerCode,
        )
    }

    private suspend fun routeAuto(
        plan: RoutingPlan.Auto,
        wavBytes: ByteArray,
        prompt: String?,
        settings: AppSettings,
        selectedTextForCommand: String?,
        appPackage: String?,
        secretsFor: (String) -> ProfileSecrets
    ): PipelineResult {
        if (ProfileRouting.mixedEngines(plan.candidates)) {
            // Different packs or engines: no single pass hears every language, so try each and keep the cleanest.
            return fallbackLocked(plan, wavBytes, prompt, settings, selectedTextForCommand, appPackage, secretsFor, first = null)
        }
        val deviceLangs = if (plan.candidates.any { it.languageCodes.isEmpty() }) emptySet()
        else plan.candidates.flatMap { it.languageCodes }.toSet()
        var first = transcribe(plan.endpoint, secretsFor, wavBytes, prompt, language = null, verbose = true, deviceLangs = deviceLangs)
        if (first is SttResult.Error && (first.httpCode == 400 || first.httpCode == 422)) {
            first = transcribe(plan.endpoint, secretsFor, wavBytes, prompt, language = null, verbose = false)
        }
        if (first is SttResult.Error) return PipelineResult.Error(first.message)
        val success = first as SttResult.Success

        var detected = success.detectedLanguage
        if (Languages.normalizeCode(detected) == null && success.text.isNotBlank()) {
            val guessed = CleanupRules.detectLanguage(success.text, LanguageOption.AUTO)
            if (ProfileRouting.match(guessed, plan.candidates, plan.preferred) != null) {
                detected = guessed
            }
        }

        val matched = ProfileRouting.match(detected, plan.candidates, plan.preferred)
        val langs = matched?.languageCodes?.ifEmpty { settings.effectiveLanguages } ?: settings.effectiveLanguages
        val inspected = TranscriptGuard.inspect(success.text, langs, settings.transcriptGuard)
        if (matched != null && !inspected.isSuspicious) {
            return finish(
                raw = success.text,
                profile = matched,
                secrets = secretsFor(matched.id),
                settings = settings,
                selectedTextForCommand = selectedTextForCommand,
                appPackage = appPackage,
                latencyMs = success.latencyMs,
                inspected = inspected
            )
        }

        return fallbackLocked(
            plan = plan,
            wavBytes = wavBytes,
            prompt = prompt,
            settings = settings,
            selectedTextForCommand = selectedTextForCommand,
            appPackage = appPackage,
            secretsFor = secretsFor,
            first = success
        )
    }

    private suspend fun fallbackLocked(
        plan: RoutingPlan.Auto,
        wavBytes: ByteArray,
        prompt: String?,
        settings: AppSettings,
        selectedTextForCommand: String?,
        appPackage: String?,
        secretsFor: (String) -> ProfileSecrets,
        first: SttResult.Success?
    ): PipelineResult {
        data class Attempt(
            val profile: ServerProfile,
            val raw: String,
            val guard: GuardResult,
            val latencyMs: Long,
            val detected: String?
        )

        val attempts = mutableListOf<Attempt>()
        var lastError: String? = null
        fun add(profile: ServerProfile, raw: String, latencyMs: Long, detected: String?) {
            val langs = profile.languageCodes.ifEmpty { settings.effectiveLanguages }
            attempts += Attempt(profile, raw, TranscriptGuard.inspect(raw, langs, settings.transcriptGuard), latencyMs, detected)
        }

        val alreadyTried = mutableSetOf<Pair<Pair<String, String>, String?>>()
        if (first != null) {
            val firstMatch = ProfileRouting.match(first.detectedLanguage, plan.candidates, plan.preferred)
            add(firstMatch ?: plan.preferred, first.text, first.latencyMs, first.detectedLanguage)
            alreadyTried += ProfileRouting.endpointKey(plan.endpoint) to null
        }

        for (profile in plan.candidates) {
            // An on-device pack decides between a profile's languages itself, so it runs once per profile.
            val hints: List<String?> = if (profile.isOnDevice) listOf(profile.languageCodes.sorted().joinToString(",").ifEmpty { null })
            else profile.languageCodes.toList().ifEmpty { listOf(null) }
            for (hint in hints) {
                val key = ProfileRouting.endpointKey(profile) to hint
                if (!alreadyTried.add(key)) continue
                val result = if (profile.isOnDevice) {
                    transcribe(profile, secretsFor, wavBytes, prompt, language = null, verbose = false, deviceLangs = profile.languageCodes)
                } else {
                    transcribe(profile, secretsFor, wavBytes, prompt, hint, verbose = false)
                }
                when (result) {
                    is SttResult.Error -> lastError = result.message
                    is SttResult.Success -> add(profile, result.text, result.latencyMs, result.detectedLanguage)
                }
            }
        }

        val firstDetected = Languages.normalizeCode(first?.detectedLanguage)
        val best = attempts.minWithOrNull(
            compareBy<Attempt> { it.guard.damage }
                .thenBy { attempt ->
                    val code = firstDetected ?: Languages.normalizeCode(attempt.detected)
                    if (code != null && code in attempt.profile.languageCodes) 0 else 1
                }
                .thenByDescending { it.guard.text.length }
        ) ?: return lastError?.let { PipelineResult.Error(it) } ?: PipelineResult.NoSpeech
        if (best.guard.text.isBlank() && best.raw.isBlank()) return PipelineResult.NoSpeech
        return finish(
            raw = best.raw,
            profile = best.profile,
            secrets = secretsFor(best.profile.id),
            settings = settings,
            selectedTextForCommand = selectedTextForCommand,
            appPackage = appPackage,
            latencyMs = best.latencyMs,
            inspected = best.guard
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
        inspected: GuardResult? = null,
        /** Automatic fa/az winner (0.1.18): inserted text must be single-script —
         *  no Latin letters survive, whichever language won. */
        scriptPure: Boolean = false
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
            // Azerbaijani winner: Perso-Arabic conversion only; Persian rules
            // never run on it. Auto mode also transliterates technical Latin.
            AzerbaijaniText.convert(expanded, keepTechnical = !scriptPure)
        } else {
            val persian = PersianTextNormalizer.normalize(
                text = expanded,
                forcePersian = language == "fa" || languageOption == LanguageOption.PERSIAN
            )
            // Persian winner in auto mode: any Latin token the en-fa pack leaked
            // (misheard Azerbaijani/English) is transliterated to Perso-Arabic
            // script without Azerbaijani lexicon/greeting fixes touching the
            // Persian text around it.
            if (scriptPure) {
                AzerbaijaniText.convert(persian, keepTechnical = false, greetingFixes = false)
            } else {
                persian
            }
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

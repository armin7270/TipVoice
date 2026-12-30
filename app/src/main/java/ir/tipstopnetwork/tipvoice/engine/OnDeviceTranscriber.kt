// SPDX-License-Identifier: GPL-3.0-or-later
package ir.tipstopnetwork.tipvoice.engine

import ir.tipstopnetwork.tipvoice.data.LiveLog
import ir.tipstopnetwork.tipvoice.network.SttResult
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

/** Speech-to-text that runs on the phone with a downloaded pack. */
fun interface OnDeviceTranscriber {
    /**
     * @param languages app language codes to recognise in (the pack decides between several); empty: all of the pack's.
     * @return [SttResult.Success] with the pack's detected language as an app code, or [SttResult.Error].
     */
    suspend fun transcribe(wav: ByteArray, packId: String, languages: Set<String>): SttResult
}

@Serializable
data class AsrWord(
    val text: String, val start: Double = 0.0, val end: Double = 0.0, val join: Boolean = false,
    /** Summed token log-probability of this word (native patch, 0.1.15); absent on old builds. */
    val lp: Double = 0.0,
    /** Token count behind [lp]. */
    val nt: Int = 0,
)

/**
 * The live session's finished transcript (preview + last fallback only since 0.1.28):
 * mid-sentence refreshes decode greedily and `finish()` re-decodes only the open tail,
 * so early mis-hearings stay locked in — the inserted text therefore always comes from
 * the whole-recording decode when it succeeds. Counts and durations only in
 * diagnostics; the text itself is the user's dictation.
 */
data class LiveFinalTranscript(
    val text: String,
    val packId: String,
    val languages: Set<String>,
    /** Milliseconds of audio actually pushed into the live session (coverage check). */
    val audioMs: Long,
    val finishMs: Long,
    val liveCharsBeforeFinish: Int,
    val committedWords: Int,
    /** Native decode score of the live words (0.1.16): auto fa/az scores the prior
     *  language from this instead of a second whole decode. Null when unavailable. */
    val logpSum: Double? = null,
    val tokenCount: Int = 0,
    val wordCount: Int = 0,
)

object AsrText {
    private val json = Json { ignoreUnknownKeys = true }

    /** Joins tinyasr words: a space between words, none before a "join" word (Chinese, Khmer) or after a line break. */
    fun join(wordsJson: String): String =
        joinWords(runCatching { json.decodeFromString<List<AsrWord>>(wordsJson) }.getOrDefault(emptyList()))

    fun joinWords(words: List<AsrWord>): String {
        val sb = StringBuilder()
        for (w in words) {
            val t = w.text
            if (t.isEmpty()) continue
            val needsSpace = sb.isNotEmpty() && !w.join && !sb.endsWith("\n") && !t.startsWith("\n")
            if (needsSpace) sb.append(' ')
            sb.append(t)
        }
        return sb.toString().trim()
    }

    /** Splits the native result "<lang>\n[words]" into the language code and the joined text. */
    fun parse(result: String): Pair<String?, String> {
        val parsed = parseScored(result)
        return parsed.lang to parsed.text
    }

    data class Parsed(
        val lang: String?, val text: String,
        val logpSum: Double, val tokenCount: Int, val wordCount: Int,
    )

    /** Like [parse], plus the decode score aggregated over the returned words. */
    fun parseScored(result: String): Parsed {
        val nl = result.indexOf('\n')
        if (nl < 0) return Parsed(null, "", 0.0, 0, 0)
        val lang = result.substring(0, nl).trim().ifEmpty { null }
        val words = runCatching {
            json.decodeFromString<List<AsrWord>>(result.substring(nl + 1))
        }.getOrDefault(emptyList())
        return Parsed(
            lang = lang,
            text = joinWords(words),
            logpSum = words.sumOf { it.lp },
            tokenCount = words.sumOf { it.nt },
            wordCount = words.count { it.text.isNotBlank() },
        )
    }

    /** 16-bit mono PCM WAV (44-byte header, as WavEncoder writes) to floats in [-1, 1]. */
    fun wavToFloats(wav: ByteArray): FloatArray {
        var offset = 12
        var dataStart = 44
        var dataLen = wav.size - 44
        // Walk the chunks to find "data", in case the header is not the plain 44 bytes.
        while (offset + 8 <= wav.size) {
            val id = String(wav, offset, 4, Charsets.US_ASCII)
            val len = ByteBuffer.wrap(wav, offset + 4, 4).order(ByteOrder.LITTLE_ENDIAN).int
            if (id == "data") { dataStart = offset + 8; dataLen = minOf(len, wav.size - dataStart); break }
            offset += 8 + len
        }
        if (dataLen <= 0) return FloatArray(0)
        val shorts = ByteBuffer.wrap(wav, dataStart, dataLen).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
        return FloatArray(shorts.remaining()) { shorts.get(it) / 32768f }
    }
}

/**
 * Runs tinyasr through JNI on one dedicated thread (pinned to the big cores, as tinyasr recommends), keeping the
 * most recently used packs loaded.
 */
class TinyAsrTranscriber(
    private val store: PackStore,
    private val maxLoaded: Int = 2,
    /** Native thread cap; the speculative engine runs beside the live one. */
    private val threadCap: Int = 4,
) : OnDeviceTranscriber, LanguageDetector {
    private val executor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "tipvoice-asr").apply {
            isDaemon = true
            // Live partials race the voice; a background-priority thread let pushes queue up
            // behind unrelated work (0.1.5 log: queued=4, maxMs=664).
            priority = Thread.MAX_PRIORITY
        }
    }
    private val dispatcher = executor.asCoroutineDispatcher()
    private val loaded = LinkedHashMap<String, Long>()
    private var threads = 0

    // Live-preview session state. Confined to the executor thread, like [loaded]; the session is never driven
    // from anywhere else, and its pack is never evicted (freed) while the session is open.
    private var liveSession = 0L
    private var livePackId: String? = null
    private var liveLanguages: Set<String> = emptySet()
    private var livePreview = LivePreview()
    private var liveOnPreview: ((String, Int) -> Unit)? = null
    private var liveOnHint: ((ir.tipstopnetwork.tipvoice.audio.AdaptiveEndpoint.Hint) -> Unit)? = null
    private val liveQueuedPushes = AtomicInteger(0)
    private val liveQueuedPeak = AtomicInteger(0)
    /** Samples merged into native pushes this session; the live-final coverage check. */
    private var liveAudioSamples = 0L
    private var liveCoalescedChunks = 0
    /** Peak queued live audio in samples (chunk counts mislead: batching coalesces on purpose). */
    private val liveQueuedPeakSamples = AtomicInteger(0)
    /** First non-blank preview of this take already logged (executor thread only). */
    @Volatile private var liveFirstPreviewLogged = false
    /** Set before finish is enqueued so stale drain tasks skip instead of delaying it (0.1.8: finishMs=98, finalPassMs=1236). */
    @Volatile private var liveFinishing = false

    // A pre-created live session waiting for the next dictation, so the first tap never pays
    // model/session setup (Armin: "when it appears, until I tap it does not start" — the tap
    // must start instantly). Executor thread only, like the live session itself.
    private var standbySession = 0L
    private var standbyPackId: String? = null
    @Volatile private var standbyReadyFlag = false

    /** True when a live session is already created and the next tap starts with zero setup. */
    val isReady: Boolean get() = standbyReadyFlag || liveSession != 0L

    // Coalescing buffer for live pushes: chunks accumulate here and one executor task drains
    // them merged, so the queue can never grow behind real time (0.1.4 log: queued=8 and the
    // committed words froze, then jumped). Guarded by its own lock.
    private val pendingLock = Any()
    private val pendingChunks = ArrayDeque<FloatArray>()
    private var pendingSamples = 0
    private var drainScheduled = false


    // Speculative whole-decode state (0.1.33, see SpeculativeDecode): the take's
    // audio accumulates here from pushLive so the final whole-decode can run
    // during the trailing silence instead of after it. Guarded by specLock;
    // the decode itself runs on specExecutor so live pushes are never blocked
    // behind it on the ASR thread.
    private val specLock = Any()
    private var specGeneration = 0L
    private var specPackId: String? = null
    private var specLanguages: Set<String> = emptySet()
    private var specAudio = FloatArray(16_000 * 16)
    private var specAudioSize = 0
    private var specSpeechSamples = 0L
    private var specSilenceSamples = 0L
    private var specStartedForSpeechEnd = -1L
    private var specStartedAtMs = 0L
    private var specSkipLoggedFor = -1L
    /** Audio-timeline position of the first speech chunk (first-preview log). */
    @Volatile private var specFirstSpeechSample = -1L
    /** Latest endpoint hint from the live session, for speculative trigger
     *  timing and re-emission when speculative state changes (0.1.34). */
    @Volatile private var lastEndpointHint:
        ir.tipstopnetwork.tipvoice.audio.AdaptiveEndpoint.Hint? = null
    private class SpecResult(
        val generation: Long, val packId: String, val languages: Set<String>,
        val trimmed: FloatArray, val parsed: AsrText.Parsed, val decodeMs: Long,
    )
    private class SpecRunning(
        val generation: Long, val packId: String, val languages: Set<String>,
        val trimmed: FloatArray,
        val future: java.util.concurrent.CompletableFuture<SpecResult?>,
    )
    @Volatile private var specResult: SpecResult? = null
    @Volatile private var specRunning: SpecRunning? = null
    private val specExecutor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "tipvoice-asr-speculative").apply {
            isDaemon = true
            // Below the live thread (MAX_PRIORITY): if speech resumes while a
            // speculative decode is inside a native segment it cannot be
            // cancelled, so it must at least yield to live pushes (0.1.33
            // dictation 1 wasted an 854 ms decode after a resume).
            priority = Thread.NORM_PRIORITY
        }
    }
    /** Guards [loaded]/[threads] now that the speculative thread also loads handles. */
    private val handleLock = Any()

    // Partial-latency accounting for the live session (executor thread only); logged in aggregate so
    // the 100 ms push cadence does not flood the log. Counts and durations only, never text.
    @Volatile private var livePushCount = 0
    private var livePushTotalMs = 0L
    private var livePushMaxMs = 0L

    override suspend fun transcribe(wav: ByteArray, packId: String, languages: Set<String>): SttResult =
        withContext(dispatcher) {
            val started = System.currentTimeMillis()
            val pack = ModelPacks.find(packId)
                ?: return@withContext SttResult.Error("Choose a language pack for this profile in TipVoice settings.")
            TinyAsrNative.loadError?.let {
                return@withContext SttResult.Error("The on-device engine is not available on this phone ($it).")
            }
            if (!store.isInstalled(pack)) {
                return@withContext SttResult.Error("Download the ${PackLabels.title(pack)} language pack in TipVoice settings.")
            }
            try {
                val handle = handleFor(pack)
                // tinyasr v10 recognizes in exactly one language. Several candidates
                // (a multi-language profile): tinylid picks among them when downloaded,
                // else the deterministic fallback (fa, then az, then pack order).
                val candidates = ModelPacks.candidateModelCodes(pack, languages)
                val modelCode = if (candidates.isEmpty()) {
                    ModelPacks.singleModelCode(pack, languages)
                } else {
                    detectModelCode(AsrText.wavToFloats(wav), candidates)
                        ?: ModelPacks.singleModelCode(pack, languages)
                }
                val pcm = AsrText.wavToFloats(wav)
                // Final pass: wider beam than the live preview for accuracy. Long takes are
                // decoded in pause-bounded segments instead of one huge block — the 0.1.4 log
                // showed a 24 s sentence costing decodeMs=3026 in a single pass.
                // (Native beam semantics, tinyasr.h: 0 = default width 4, 1 = greedy.)
                val decodeStarted = System.currentTimeMillis()
                // 0.1.33: use the speculative whole-decode that ran during the
                // trailing silence when it decoded exactly this trimmed audio
                // (exact match gate in SpeculativeDecode); wait for it if it is
                // still running on this audio; otherwise decode serially now.
                // Segment decode is serial again: parallel segments contended
                // on tinyasr's own thread pool (0.1.32 log segments
                // 1002+1067+342 ms parallel vs ~463+494+593 ms serial before).
                val parsed: AsrText.Parsed
                // A speculative decode ran in the fallback language; when tinylid may
                // have picked another candidate for this take, never reuse it.
                val cached = if (candidates.isEmpty()) specResult else null
                val running = if (candidates.isEmpty()) specRunning else null
                when {
                    cached != null && cached.packId == packId && cached.languages == languages &&
                        SpeculativeDecode.matchesOrSilenceTail(cached.trimmed, pcm) -> {
                        LiveLog.add(
                            "asr",
                            "speculative hit decodeMs=${cached.decodeMs} " +
                                "match=${if (SpeculativeDecode.matches(cached.trimmed, pcm)) "exact" else "silence-tail"} " +
                                "audioMs=${pcm.size * 1000 / 16_000} chars=${cached.parsed.text.length}"
                        )
                        parsed = cached.parsed
                    }
                    running != null && running.packId == packId && running.languages == languages &&
                        SpeculativeDecode.matchesOrSilenceTail(running.trimmed, pcm) -> {
                        val waitStarted = System.currentTimeMillis()
                        val done = runCatching { running.future.get() }.getOrNull()
                        if (done != null && SpeculativeDecode.matchesOrSilenceTail(done.trimmed, pcm)) {
                            LiveLog.add(
                                "asr",
                                "speculative hit-wait waitMs=${System.currentTimeMillis() - waitStarted} " +
                                    "decodeMs=${done.decodeMs} chars=${done.parsed.text.length}"
                            )
                            parsed = done.parsed
                        } else {
                            parsed = decodeWholeSerial(handle, pcm, modelCode, FINAL_BEAM, "serial")
                                ?: AsrText.Parsed(null, "", 0.0, 0, 0)
                        }
                    }
                    else -> {
                        if (cached != null || running != null) {
                            LiveLog.add("asr", "speculative miss reason=audio-or-pack-mismatch")
                        }
                        parsed = decodeWholeSerial(handle, pcm, modelCode, FINAL_BEAM, "serial")
                            ?: AsrText.Parsed(null, "", 0.0, 0, 0)
                    }
                }
                // Empty whole decode — root cause (host-verified 0.1.22 with the
                // real packs, and Armin's 0.1.21 device log 2026-12-20 01:00):
                // the RNN-T decoder emits blank on every frame when the forced
                // language does not match the speech (en-fa restricted to fa on
                // English JFK: words=0; tr-az restricted to az on Persian speech:
                // chars=0). It is NOT the Silero VAD gate — the piece is decoded
                // (segmentMs 300-500) and still blank — and NOT trim/gain/beam:
                // 0.1.21's pad/gain-pad/greedy-pad retries all returned chars=0
                // on device and host, while costing ~1.9 s of finalPass on a
                // Persian take (2306 ms, speechEndToInsert 4115 ms). So the
                // retries are gone: an empty restricted decode is itself the
                // mismatch signal auto fa/az scoring needs, logged numerically
                // with the audio peak so silence (peak~0) stays distinguishable
                // from blank-on-speech. The one meaningful second chance stays
                // in auto mode: an empty speculative side whole-decodes once
                // more on the trimmed audio after the endpoint. Never widen the
                // language set — Azerbaijani stays az-only, never Istanbul tr.
                if (parsed.text.isBlank()) {
                    val peak = pcm.maxOfOrNull { kotlin.math.abs(it) } ?: 0f
                    LiveLog.add(
                        "asr",
                        "empty-decode pack=$packId code=$modelCode " +
                            "audioMs=${pcm.size * 1000 / 16_000} peak=${"%.3f".format(peak)} " +
                            "reason=${if (peak > 0.01f) "blank-on-speech" else "silence"}"
                    )
                }
                val lang = parsed.lang
                val logpSum = parsed.logpSum
                val tokenCount = parsed.tokenCount
                val wordCount = parsed.wordCount
                val decodeMs = System.currentTimeMillis() - decodeStarted
                val text = parsed.text
                val appCode = lang?.let { m -> pack.languages.firstOrNull { it.modelCode.equals(m, true) }?.code ?: m.substringBefore('-') }
                SttResult.Success(
                    text = text, latencyMs = System.currentTimeMillis() - started, detectedLanguage = appCode,
                    logpSum = if (tokenCount > 0) logpSum else null,
                    tokenCount = tokenCount, wordCount = wordCount,
                    audioMs = pcm.size * 1000L / 16_000,
                )
            } catch (e: Exception) {
                SttResult.Error(e.message ?: "On-device transcription failed.")
            }
        }


    /**
     * Whole-decode of [audio] at [beam], segments serially in order (0.1.33:
     * parallel segment decode contended on tinyasr's internal thread pool —
     * one parallel step runs at a time, the other caller spins/waits — and
     * each segment roughly doubled on Armin's phone). Returns null only when
     * [aborted] fires between segments (speculative decode invalidated by
     * resumed speech).
     */
    private fun decodeWholeSerial(
        handle: Long,
        audio: FloatArray,
        modelCode: String,
        beam: Int,
        mode: String,
        aborted: () -> Boolean = { false },
    ): AsrText.Parsed? {
        var lang: String? = null
        var logpSum = 0.0
        var tokenCount = 0
        var wordCount = 0
        val parts = ArrayList<String>()
        val segmentMs = ArrayList<Long>()
        val segments = segmentFloatsAtPauses(audio)
        for (segment in segments) {
            if (aborted()) return null
            val segmentStarted = System.currentTimeMillis()
            val raw = TinyAsrNative.nativeTranscribe(handle, segment, modelCode, beam)
            segmentMs.add(System.currentTimeMillis() - segmentStarted)
            val parsed = AsrText.parseScored(raw)
            if (lang == null) lang = parsed.lang
            logpSum += parsed.logpSum
            tokenCount += parsed.tokenCount
            wordCount += parsed.wordCount
            if (parsed.text.isNotBlank()) parts.add(parsed.text.trim())
        }
        LiveLog.add(
            "asr",
            "whole-decode beam=$beam mode=$mode " +
                "segments=${segments.size} segmentMs=${segmentMs.joinToString(",")} " +
                "audioMs=${audio.size * 1000 / 16_000} chars=${parts.joinToString(" ").length} " +
                "logpSum=${"%.2f".format(logpSum)} tokens=$tokenCount words=$wordCount"
        )
        return AsrText.Parsed(lang, parts.joinToString(" "), logpSum, tokenCount, wordCount)
    }

    /** Resets speculative accumulation for a new take (called synchronously from startLive). */
    private fun resetSpeculative(packId: String?, languages: Set<String>) {
        synchronized(specLock) {
            specGeneration++
            specPackId = packId
            specLanguages = languages
            specAudioSize = 0
            specSpeechSamples = 0
            specSilenceSamples = 0
            specStartedForSpeechEnd = -1
            specStartedAtMs = 0
            specSkipLoggedFor = -1
            specFirstSpeechSample = -1
            specResult = null
            specRunning = null
        }
        lastEndpointHint = null
    }

    /** Hint enriched with current speculative state for the endpoint. */
    private fun enrichedHint(
        hint: ir.tipstopnetwork.tipvoice.audio.AdaptiveEndpoint.Hint,
    ) = hint.copy(speculativeActive = specRunning != null || specResult != null)

    /** Re-emit the last hint after speculative start/done/discard so the
     *  endpoint can shorten immediately, without waiting for a live push. */
    private fun emitEndpointHint() {
        val hint = lastEndpointHint ?: return
        liveOnHint?.invoke(
            enrichedHint(hint.copy(receivedAtMs = System.currentTimeMillis()))
        )
    }

    /**
     * Feeds one recorder chunk into the speculative accumulator and starts the
     * speculative whole-decode once the trailing silence is long enough
     * (SpeculativeDecode). Resumed speech invalidates any running/cached
     * speculative result by generation, so it can never be inserted.
     */
    private fun accumulateSpeculative(pcm: FloatArray) {
        var launch: Triple<Long, String, FloatArray>? = null
        var launchLanguages: Set<String> = emptySet()
        var launchSpeechMs = 0L
        var launchSilenceMs = 0L
        var launchTriggerMs = SpeculativeDecode.SILENCE_TRIGGER_MS
        var discarded = false
        synchronized(specLock) {
            val packId = specPackId ?: return
            // Bound memory on very long takes: past 3 minutes the final
            // decode segments anyway and speculative accumulation stops.
            if (specAudioSize > 16_000 * 180) {
                specPackId = null
                specAudioSize = 0
                return
            }
            if (specAudioSize + pcm.size > specAudio.size) {
                specAudio = specAudio.copyOf(maxOf(specAudio.size * 2, specAudioSize + pcm.size))
            }
            val chunkStart = specAudioSize
            pcm.copyInto(specAudio, specAudioSize)
            specAudioSize += pcm.size
            if (SpeculativeDecode.isSpeechChunk(pcm)) {
                if (specFirstSpeechSample < 0) specFirstSpeechSample = chunkStart.toLong()
                if (specStartedForSpeechEnd >= 0) {
                    // Speech resumed after a speculative start: discard it.
                    // A decode already inside a native segment cannot be
                    // cancelled; generation invalidation + the abort check
                    // between segments + lower thread priority bound the waste.
                    val wastedMs = if (specStartedAtMs > 0) {
                        System.currentTimeMillis() - specStartedAtMs
                    } else 0
                    val wasRunning = specRunning != null
                    specGeneration++
                    specStartedForSpeechEnd = -1
                    specStartedAtMs = 0
                    specResult = null
                    specRunning = null
                    discarded = true
                    LiveLog.add(
                        "asr",
                        "speculative discarded reason=speech-resumed " +
                            "wasRunning=$wasRunning wastedMs=$wastedMs"
                    )
                }
                specSpeechSamples += pcm.size
                specSilenceSamples = 0
            } else if (specSpeechSamples > 0) {
                specSilenceSamples += pcm.size
            }
            val speechMs = specSpeechSamples * 1000 / 16_000
            val silenceMs = specSilenceSamples * 1000 / 16_000
            val speechEnd = specAudioSize - specSilenceSamples
            // Incomplete live ending (و/که…): likelier a thinking pause, so
            // wait longer before starting a probably-doomed decode.
            val incompleteEnding = lastEndpointHint?.let {
                ir.tipstopnetwork.tipvoice.audio.AdaptiveEndpoint
                    .isIncompleteEnding(it.lastWord)
            } == true
            val triggerMs = if (incompleteEnding) {
                SpeculativeDecode.INCOMPLETE_TRIGGER_MS
            } else {
                SpeculativeDecode.SILENCE_TRIGGER_MS
            }
            when (SpeculativeDecode.decide(
                speechMs, silenceMs, specStartedForSpeechEnd == speechEnd, triggerMs,
            )) {
                SpeculativeDecode.Decision.START -> {
                    specStartedForSpeechEnd = speechEnd
                    specStartedAtMs = System.currentTimeMillis()
                    launch = Triple(specGeneration, packId, specAudio.copyOf(specAudioSize))
                    launchLanguages = specLanguages
                    launchSpeechMs = speechMs
                    launchSilenceMs = silenceMs
                    launchTriggerMs = triggerMs
                }
                SpeculativeDecode.Decision.SKIP_SHORT_SPEECH -> {
                    // Once per speech end, so a missing speculative line is
                    // always explained in the next diagnostic report.
                    if (specSkipLoggedFor != speechEnd) {
                        specSkipLoggedFor = speechEnd
                        LiveLog.add(
                            "asr",
                            "speculative skip reason=short-speech " +
                                "speechMs=$speechMs silenceMs=$silenceMs " +
                                "minSpeechMs=${SpeculativeDecode.MIN_SPEECH_MS}"
                        )
                    }
                }
                else -> Unit
            }
        }
        if (discarded) emitEndpointHint()
        val (generation, packId, snapshot) = launch ?: return
        val languages = launchLanguages
        val trimmed = SpeculativeDecode.trimFloats(snapshot)
        if (trimmed.isEmpty()) {
            LiveLog.add("asr", "speculative skip reason=empty-trim speechMs=$launchSpeechMs")
            return
        }
        val future = java.util.concurrent.CompletableFuture<SpecResult?>()
        val running = SpecRunning(generation, packId, languages, trimmed, future)
        synchronized(specLock) {
            if (generation != specGeneration) return
            specRunning = running
        }
        LiveLog.add(
            "asr",
            "speculative start audioMs=${trimmed.size * 1000 / 16_000} " +
                "speechMs=$launchSpeechMs silenceMs=$launchSilenceMs " +
                "triggerMs=$launchTriggerMs"
        )
        emitEndpointHint()
        specExecutor.execute {
            val started = System.currentTimeMillis()
            val result = try {
                val pack = ModelPacks.find(packId)
                if (pack == null || !TinyAsrNative.isAvailable || !store.isInstalled(pack)) {
                    null
                } else {
                    val handle = handleFor(pack)
                    val parsed = decodeWholeSerial(
                        handle, trimmed, ModelPacks.singleModelCode(pack, languages),
                        FINAL_BEAM, "speculative"
                    ) {
                        synchronized(specLock) { generation != specGeneration }
                    }
                    parsed?.let {
                        SpecResult(generation, packId, languages, trimmed, it,
                            System.currentTimeMillis() - started)
                    }
                }
            } catch (e: Throwable) {
                LiveLog.add("asr", "speculative failed error=${e.javaClass.simpleName}")
                null
            }
            synchronized(specLock) {
                if (result != null && generation == specGeneration) {
                    specResult = result
                    if (specRunning === running) specRunning = null
                    LiveLog.add(
                        "asr",
                        "speculative done decodeMs=${result.decodeMs} chars=${result.parsed.text.length}"
                    )
                } else if (specRunning === running) {
                    specRunning = null
                }
            }
            emitEndpointHint()
            future.complete(result?.takeIf { synchronized(specLock) { generation == specGeneration } })
        }
    }

    /**
     * Warms [packId] up before the user taps the bubble: loads the model handle and creates/frees
     * one live session so native code pages and model weights are resident. Called when the bubble
     * becomes visible next to the keyboard (the user is about to dictate), once per pack per
     * process — no microphone, no recurring work, so no standing battery cost. The 0.1.2 device
     * log showed firstLivePreviewMs of 1019/1218 ms, part of which was this cold setup racing
     * the first audio chunks. Best-effort and silent on failure, like [startLive].
     */
    fun warmUp(packId: String, languages: Set<String>) {
        executor.execute { prepareStandbyLocked(packId, languages) }
    }

    /**
     * Loads [packId]'s model handle only, without a live session (automatic fa/az: the
     * second pack must be warm for the final dual decode, but there is only ever one
     * live session — the prior language's).
     */
    fun warmPackOnly(packId: String) {
        executor.execute {
            try {
                val pack = ModelPacks.find(packId) ?: return@execute
                if (!TinyAsrNative.isAvailable || !store.isInstalled(pack)) return@execute
                val started = System.currentTimeMillis()
                handleFor(pack)
                LiveLog.add("asr", "warmPack pack=$packId warmMs=${System.currentTimeMillis() - started}")
            } catch (e: Throwable) {
                // Warm-up only.
            }
        }
    }

    /**
     * Loads the model and pre-creates the next live session, keeping it ready. Called when the
     * bubble service starts, when the bubble appears next to the keyboard, and after every
     * dictation ends — readiness is the normal state, not something the tap has to wait for.
     * No microphone, no recurring work, so no standing battery cost. Executor thread only.
     */
    private fun prepareStandbyLocked(packId: String, languages: Set<String>) {
        if (liveSession != 0L) return
        if (standbySession != 0L && standbyPackId == packId) return
        try {
            val pack = ModelPacks.find(packId) ?: return
            if (!TinyAsrNative.isAvailable || !store.isInstalled(pack)) return
            val started = System.currentTimeMillis()
            freeStandbyLocked()
            val handle = handleFor(pack)
            val session = TinyAsrNative.nativeSessionNew(
                handle,
                ModelPacks.singleModelCode(pack, languages),
                LIVE_BEAM,
                // low_cpu: mid-sentence live refreshes decode greedy (fast partials, short
                // queue), while sentence-end and finish() re-decodes use LIVE_BEAM — the
                // inserted text keeps full-context quality (tinyasr session semantics).
                true,
            )
            if (session == 0L) return
            standbySession = session
            standbyPackId = pack.id
            standbyReadyFlag = true
            LiveLog.add(
                "asr",
                "warmUp pack=$packId warmMs=${System.currentTimeMillis() - started} ready=true"
            )
        } catch (e: Throwable) {
            // Warm-up only; the real session start will surface any real failure.
        }
    }

    private fun freeStandbyLocked() {
        if (standbySession != 0L) {
            runCatching { TinyAsrNative.nativeSessionFree(standbySession) }
            standbySession = 0L
        }
        standbyPackId = null
        standbyReadyFlag = false
    }

    /**
     * Starts a live-preview session for [packId] on the ASR thread; [onPreview] is called there with the full
     * preview text whenever it changes (post to the UI thread in the callback). Call before recording starts so
     * queued [pushLive] chunks land after the session exists. Any previous session is closed first.
     *
     * Preview only and best-effort: an unknown/uninstalled pack, a missing native library or any native failure
     * silently leaves the preview off — [transcribe] (the final, inserted text) is unaffected either way.
     */
    fun startLive(
        packId: String, languages: Set<String>, onPreview: (String, Int) -> Unit,
        onHint: ((ir.tipstopnetwork.tipvoice.audio.AdaptiveEndpoint.Hint) -> Unit)? = null,
    ) {
        resetSpeculative(packId, languages)
        executor.execute {
            closeLiveLocked()
            try {
                val pack = ModelPacks.find(packId) ?: return@execute
                if (!TinyAsrNative.isAvailable || !store.isInstalled(pack)) return@execute
                val started = System.currentTimeMillis()
                // Adopt the pre-created standby session when it matches: zero setup on tap.
                val adopted = standbySession != 0L && standbyPackId == pack.id
                val session = if (adopted) {
                    val s = standbySession
                    standbySession = 0L
                    standbyPackId = null
                    standbyReadyFlag = false
                    s
                } else {
                    freeStandbyLocked()
                    val handle = handleFor(pack)
                    // low_cpu as in the standby session: greedy mid-sentence refreshes,
                    // LIVE_BEAM at sentence end and finish. Preview stays in the manual
                    // language; automatic fa/az decides on the finished take (0.1.38).
                    TinyAsrNative.nativeSessionNew(
                        handle,
                        ModelPacks.singleModelCode(pack, languages),
                        LIVE_BEAM,
                        true,
                    )
                }
                if (session == 0L) return@execute
                liveSession = session
                livePackId = pack.id
                liveLanguages = languages
                livePreview = LivePreview()
                liveOnPreview = onPreview
                liveOnHint = onHint
                livePushCount = 0
                livePushTotalMs = 0
                livePushMaxMs = 0
                liveAudioSamples = 0
                liveCoalescedChunks = 0
                liveQueuedPeak.set(0)
                liveQueuedPeakSamples.set(0)
                liveFirstPreviewLogged = false
                liveFinishing = false
                LiveLog.add(
                    "asr",
                    "live session started beam=$LIVE_BEAM standby=$adopted " +
                        "startMs=${System.currentTimeMillis() - started}"
                )
            } catch (e: Throwable) {
                closeLiveLocked()
            }
        }
    }

    /**
     * Feeds one chunk of mono 16 kHz float PCM (ownership passes to the engine; do not reuse the array).
     * No-op when no live session is running. If recognition falls far behind real time the extra chunks are
     * dropped rather than queued without bound — the preview may garble, the final transcript never does.
     */
    fun pushLive(pcm: FloatArray) {
        if (pcm.isEmpty()) return
        // Speculative whole-decode accumulation/trigger (0.1.33): runs on the
        // recorder thread, only copies and measures the chunk here.
        accumulateSpeculative(pcm)
        var scheduleNow = false
        synchronized(pendingLock) {
            pendingChunks.addLast(pcm)
            pendingSamples += pcm.size
            // Hard bound (LivePushPolicy): pending preview audio past 200 ms
            // drops oldest instead of lagging behind the voice; with 50 ms
            // recorder chunks the queue can never exceed 4 chunks (the
            // 0.1.32 log peaked at 7 behind a 537 ms push spike).
            while (pendingSamples > LivePushPolicy.MAX_PENDING_SAMPLES && pendingChunks.size > 1) {
                pendingSamples -= pendingChunks.removeFirst().size
            }
            liveQueuedPushes.set(pendingChunks.size)
            if (pendingChunks.size > liveQueuedPeak.get()) liveQueuedPeak.set(pendingChunks.size)
            if (pendingSamples > liveQueuedPeakSamples.get()) liveQueuedPeakSamples.set(pendingSamples)
            // Fixed measured 100 ms pushes, drained immediately when full:
            // no batch timer and no batch growth after a slow push (that
            // growth caused the spike/queue snowball, see LivePushPolicy).
            if (LivePushPolicy.decide(
                    pendingSamples, drainScheduled,
                    firstPreviewDone = liveFirstPreviewLogged,
                ) == LivePushPolicy.Action.DRAIN_NOW
            ) {
                drainScheduled = true
                scheduleNow = true
            }
        }
        if (scheduleNow) executor.execute { drainPendingLive() }
    }

    /**
     * Executor thread only. Merges everything queued so far into ONE native push: when pushes
     * fall behind, stale chunks are coalesced instead of queueing up (0.1.4 log: queued=8,
     * committed words frozen for 200 pushes, then jumping). Bigger merged pushes also give the
     * native session the context it needs to commit progressively during long sentences.
     * Returns false when there was nothing to drain.
     */
    private fun drainPendingLive(fromFinish: Boolean = false): Boolean {
        if (liveFinishing && !fromFinish) return false
        val merged: FloatArray
        val chunkCount: Int
        synchronized(pendingLock) {
            drainScheduled = false
            if (pendingChunks.isEmpty()) return false
            // Cap one native push at the measured 100 ms optimum
            // (LivePushPolicy): 200 ms pushes spiked to 1503 ms on the host
            // benchmark, 50 ms pushes to 881 ms, 100 ms to 396 ms.
            val take = minOf(pendingSamples, LivePushPolicy.PUSH_SAMPLES)
            val out = FloatArray(take)
            var offset = 0
            var chunks = 0
            while (offset < take) {
                val chunk = pendingChunks.first()
                val n = minOf(chunk.size, take - offset)
                chunk.copyInto(out, offset, 0, n)
                offset += n
                chunks++
                if (n == chunk.size) pendingChunks.removeFirst()
                else pendingChunks[0] = chunk.copyOfRange(n, chunk.size)
            }
            merged = out
            chunkCount = chunks
            pendingSamples -= take
            liveQueuedPushes.set(pendingChunks.size)
        }
        if (chunkCount > 1) liveCoalescedChunks += chunkCount - 1
        val session = liveSession
        if (session == 0L) return true
        try {
            val pushStarted = System.currentTimeMillis()
            val events = TinyAsrNative.nativeSessionPush(session, merged) ?: return true
            liveAudioSamples += merged.size
            val pushMs = System.currentTimeMillis() - pushStarted
            livePushCount++
            livePushTotalMs += pushMs
            if (pushMs > livePushMaxMs) livePushMaxMs = pushMs
            val before = livePreview.text
            val beforeStable = livePreview.stableCharCount
            val text = livePreview.apply(events)
            if (!liveFirstPreviewLogged && text.isNotBlank()) {
                liveFirstPreviewLogged = true
                // Speech-relative first preview is the honest number: the model
                // needs ~0.9 s of speech before the first partial (host bench:
                // first text at 1300 ms audio, speech onset 320 ms; phone log
                // 1832 ms preview - 920 ms first speech = 912 ms).
                val audioMs = liveAudioSamples * 1000 / 16_000
                val firstSpeechAudioMs = if (specFirstSpeechSample >= 0) {
                    specFirstSpeechSample * 1000 / 16_000
                } else -1L
                LiveLog.add(
                    "asr",
                    "live first-preview pushes=$livePushCount " +
                        "audioMs=$audioMs firstSpeechAudioMs=$firstSpeechAudioMs " +
                        "speechRelativeMs=${LivePushPolicy.speechRelativeMs(audioMs, firstSpeechAudioMs)} " +
                        "pushMs=$pushMs queuedPeak=${liveQueuedPeak.get()}"
                )
            }
            if (livePushCount % LIVE_LOG_EVERY_PUSHES == 0) {
                LiveLog.add(
                    "asr",
                    "live partial pushes=$livePushCount avgMs=${livePushTotalMs / livePushCount} " +
                        "maxMs=$livePushMaxMs queued=${liveQueuedPushes.get()} " +
                        "queuedPeak=${liveQueuedPeak.get()} queuedPeakMs=${liveQueuedPeakSamples.get() / 16} " +
                        "coalesced=$liveCoalescedChunks batchMs=${LivePushPolicy.PUSH_SAMPLES / 16} " +
                        "settledWords=${livePreview.shownSettledWordCount} " +
                        "nativeCommittedWords=${livePreview.nativeCommittedWordCount} " +
                        "stableWords=${livePreview.stableWordCount} " +
                        "partialWords=${livePreview.partialWordCount}"
                )
            }
            if (text != before || livePreview.stableCharCount != beforeStable) {
                liveOnPreview?.invoke(text, livePreview.stableCharCount)
            }
            // Adaptive endpoint hint after every push (EOU may arrive without
            // text change), enriched with speculative state (0.1.34).
            val hint = livePreview.endpointHint(System.currentTimeMillis())
            lastEndpointHint = hint
            liveOnHint?.invoke(enrichedHint(hint))
        } catch (e: Throwable) {
            closeLiveLocked()
        }
        // More audio may have arrived while this push ran; drain again immediately
        // when a full 100 ms push is waiting, otherwise the next chunk (or finish)
        // collects it.
        val more = synchronized(pendingLock) {
            val need = if (liveFirstPreviewLogged) {
                LivePushPolicy.PUSH_SAMPLES
            } else {
                LivePushPolicy.FIRST_PREVIEW_PUSH_SAMPLES
            }
            if (pendingSamples >= need && !drainScheduled) {
                drainScheduled = true
                true
            } else {
                false
            }
        }
        if (more) executor.execute { drainPendingLive() }
        return true
    }

    /**
     * Finishes the live session and returns its transcript (preview/fallback only):
     * every queued chunk is drained first, then native finish re-decodes only the open
     * tail and commits everything. Null means no session or a native failure. The
     * whole-recording decode is the authoritative final pass (0.1.28); this text is
     * inserted only when that decode is empty or fails. Standby for the next tap is
     * prepared by the caller after insertion.
     */
    suspend fun finishLiveTranscript(): LiveFinalTranscript? {
        // Flag first, before enqueueing: queued drain/batch tasks then skip immediately
        // instead of running ahead of finish on the single ASR thread.
        liveFinishing = true
        val enqueuedAt = System.currentTimeMillis()
        return withContext(dispatcher) {
        val finishWaitMs = System.currentTimeMillis() - enqueuedAt
        val session = liveSession
        if (session == 0L) return@withContext null
        val packId = livePackId ?: return@withContext null
        val languages = liveLanguages
        try {
            val drainStarted = System.currentTimeMillis()
            while (drainPendingLive(fromFinish = true)) {
                // Drain until the pending buffer is empty; each call merges what queued.
                val empty = synchronized(pendingLock) { pendingChunks.isEmpty() }
                if (empty) break
            }
            val drainMs = System.currentTimeMillis() - drainStarted
            if (liveSession == 0L) return@withContext null
            val liveCharsBefore = livePreview.text.length
            val finishStarted = System.currentTimeMillis()
            val events = TinyAsrNative.nativeSessionFinish(session)
            val finishMs = System.currentTimeMillis() - finishStarted
            if (events != null) livePreview.apply(events)
            val text = livePreview.text
            val result = LiveFinalTranscript(
                text = text,
                packId = packId,
                languages = languages,
                audioMs = liveAudioSamples * 1000 / 16_000,
                finishMs = finishMs,
                liveCharsBeforeFinish = liveCharsBefore,
                committedWords = livePreview.nativeCommittedWordCount,
                logpSum = if (livePreview.tokenCount > 0) livePreview.logpSum else null,
                tokenCount = livePreview.tokenCount,
                wordCount = livePreview.wordCount,
            )
            LiveLog.add(
                "asr",
                "live-preview finish beam=$LIVE_BEAM " +
                    "finishWaitMs=$finishWaitMs drainMs=$drainMs finishMs=$finishMs audioMs=${result.audioMs} pushes=$livePushCount " +
                    "queuedPeak=${liveQueuedPeak.get()} queuedPeakMs=${liveQueuedPeakSamples.get() / 16} " +
                    "coalesced=$liveCoalescedChunks openTailWords=${livePreview.partialWordCount} " +
                    "liveCharsBeforeFinish=$liveCharsBefore finalChars=${text.length} " +
                    "committedWords=${result.committedWords}"
            )
            closeLiveLocked()
            result
        } catch (e: Throwable) {
            LiveLog.add("asr", "live-preview finish failed error=${e.javaClass.simpleName}")
            closeLiveLocked()
            null
        }
        }
    }

    /**
     * Drops the live session without flushing it (cancel / empty take / profile switch).
     * Safe to call when no session is running.
     */
    fun cancelLive() {
        resetSpeculative(null, emptySet())
        executor.execute {
            val packId = livePackId
            val languages = liveLanguages
            closeLiveLocked()
            if (packId != null) prepareStandbyLocked(packId, languages)
        }
    }

    /** Executor thread only. Frees the live session (if any) and forgets its callback. */
    private fun closeLiveLocked() {
        if (liveSession != 0L) {
            runCatching { TinyAsrNative.nativeSessionFree(liveSession) }
            liveSession = 0L
        }
        livePackId = null
        liveFinishing = false
        liveOnPreview = null
        liveOnHint = null
        livePreview.reset()
    }

    /**
     * Splits float PCM longer than [MAX_FINAL_SEGMENT_SAMPLES] at the quietest point near each
     * boundary (natural pause), keeping a small overlap on both sides. Short audio is one
     * segment, unchanged. Pure arithmetic on levels; no content leaves the device.
     */
    private fun segmentFloatsAtPauses(pcm: FloatArray): List<FloatArray> {
        if (pcm.size <= MAX_FINAL_SEGMENT_SAMPLES) return listOf(pcm)
        val overlap = 4_000 // 250 ms at 16 kHz
        val frame = 320 // 20 ms
        val segments = ArrayList<FloatArray>()
        var start = 0
        while (pcm.size - start > MAX_FINAL_SEGMENT_SAMPLES) {
            val windowEnd = start + MAX_FINAL_SEGMENT_SAMPLES
            val searchFrom = start + MAX_FINAL_SEGMENT_SAMPLES * 2 / 3
            var bestCut = windowEnd
            var bestEnergy = Double.MAX_VALUE
            var pos = searchFrom
            while (pos < windowEnd) {
                var sum = 0.0
                val end = minOf(pos + frame * 5, pcm.size)
                for (i in pos until end) sum += pcm[i].toDouble() * pcm[i]
                if (sum < bestEnergy) { bestEnergy = sum; bestCut = pos + (end - pos) / 2 }
                pos += frame
            }
            segments.add(pcm.copyOfRange(start, (bestCut + overlap).coerceAtMost(pcm.size)))
            start = (bestCut - overlap).coerceAtLeast(start + frame)
        }
        if (start < pcm.size) segments.add(pcm.copyOfRange(start, pcm.size))
        return segments.ifEmpty { listOf(pcm) }
    }

    // tinylid handle, loaded lazily on first detection. Guarded by handleLock;
    // detection itself runs on the ASR executor thread (see detect()).
    private var lidHandle = 0L

    override fun isPackInstalled(packId: String): Boolean =
        ModelPacks.find(packId)?.let { store.isInstalled(it) } ?: false

    override fun isDetectorInstalled(): Boolean = store.lidInstalled()

    override suspend fun detect(samples: ShortArray, candidates: List<String>): LidDetection? =
        withContext(dispatcher) {
            val floats = FloatArray(samples.size) { samples[it] / 32768f }
            detectFloats(floats, candidates)
        }

    /** Model code tinylid picks among [candidates] for this audio, or null. Executor thread. */
    private fun detectModelCode(pcm: FloatArray, candidates: List<String>): String? =
        detectFloats(pcm, candidates)?.language?.takeIf { it in candidates }

    private fun detectFloats(pcm: FloatArray, candidates: List<String>): LidDetection? {
        if (!TinyAsrNative.isAvailable || !store.lidInstalled()) return null
        return try {
            val handle = synchronized(handleLock) {
                if (lidHandle == 0L) {
                    lidHandle = TinyAsrNative.nativeLidLoad(store.lidFile.path, store.vadFile.path)
                }
                lidHandle
            }
            if (handle == 0L) return null
            val raw = TinyAsrNative.nativeLidDetect(handle, pcm, candidates.joinToString(",")) ?: return null
            val parts = raw.trim().split(" ")
            val lang = parts.getOrNull(0)?.takeIf { it.isNotEmpty() } ?: return null
            val p = parts.getOrNull(1)?.toFloatOrNull() ?: return null
            LidDetection(lang, p)
        } catch (e: Throwable) {
            LiveLog.add("lid", "detect failed error=${e.javaClass.simpleName}")
            null
        }
    }

    private fun handleFor(pack: ModelPack): Long = synchronized(handleLock) {
        loaded.remove(pack.id)?.let { loaded[pack.id] = it; return it }
        if (threads == 0) threads = TinyAsrNative.nativePinBigCores().coerceIn(1, threadCap)
        while (loaded.size >= maxLoaded) {
            // Never free the pack an open live session was created from; exceed the cap instead.
            val oldest = loaded.keys.firstOrNull { it != livePackId && it != standbyPackId } ?: break
            loaded.remove(oldest)?.let { TinyAsrNative.nativeFree(it) }
        }
        val handle = TinyAsrNative.nativeLoad(store.packFile(pack).path, store.vadFile.path, threads)
        loaded[pack.id] = handle
        handle
    }

    /** Frees every loaded pack (after a delete, or when memory is low), closing any live session first. */
    suspend fun release() = withContext(dispatcher) {
        resetSpeculative(null, emptySet())
        closeLiveLocked()
        freeStandbyLocked()
        loaded.values.forEach { TinyAsrNative.nativeFree(it) }
        loaded.clear()
        synchronized(handleLock) {
            if (lidHandle != 0L) { TinyAsrNative.nativeLidFree(lidHandle); lidHandle = 0L }
        }
    }

    companion object {
        /** Beam width of the final whole-recording pass (native default is 4; wider = more accurate). */
        const val FINAL_BEAM = 5

        /** Beam of sentence-end/finish re-decodes (native default 4); mid-sentence refreshes are greedy via low_cpu. */
        const val LIVE_BEAM = 4

        /** Pending live audio cap (0.1.33 measured policy, see LivePushPolicy). */
        const val MAX_PENDING_SAMPLES = LivePushPolicy.MAX_PENDING_SAMPLES

        /** Fixed 100 ms live pushes at every stage (measured optimum). */
        const val FIRST_LIVE_PUSH_SAMPLES = LivePushPolicy.PUSH_SAMPLES
        const val MIN_LIVE_PUSH_SAMPLES = LivePushPolicy.PUSH_SAMPLES
        const val MEDIUM_LIVE_PUSH_SAMPLES = LivePushPolicy.PUSH_SAMPLES
        const val MAX_LIVE_PUSH_SAMPLES = LivePushPolicy.PUSH_SAMPLES
        const val MAX_DRAIN_SAMPLES = LivePushPolicy.PUSH_SAMPLES

        /** Log aggregated partial latency every this many pushes. */
        const val LIVE_LOG_EVERY_PUSHES = 20

        /** Longest single final-pass decode: 10 s at 16 kHz; longer takes segment at pauses. */
        const val MAX_FINAL_SEGMENT_SAMPLES = 160_000
    }
}

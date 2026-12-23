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
import java.util.concurrent.TimeUnit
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
) : OnDeviceTranscriber {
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
    /** Adaptive batch target: grows when native pushes run slow, shrinks back when they are fast. */
    @Volatile private var liveBatchSamples = MIN_LIVE_PUSH_SAMPLES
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
    private var batchTimerScheduled = false

    /**
     * Batches live audio before each native push. Pushing every 50 ms recorder chunk made the
     * native re-decode run ~20x/s; as the open segment grew each push cost more, the queue
     * peaked at 13 chunks and 55 chunks coalesced (0.1.6 device log), and finish then had to
     * drain the backlog. Accumulating ~200 ms per push cuts re-decodes ~4x while the card
     * still updates 5x/s; the first push goes immediately so the first preview stays fast.
     */
    private val batchScheduler = Executors.newSingleThreadScheduledExecutor { r ->
        Thread(r, "tipvoice-asr-batch").apply { isDaemon = true }
    }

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
                val modelCodes = languages.mapNotNull { pack.modelCode(it) }.joinToString(",").ifEmpty { null }
                val pcm = AsrText.wavToFloats(wav)
                // Final pass: wider beam than the live preview for accuracy. Long takes are
                // decoded in pause-bounded segments instead of one huge block — the 0.1.4 log
                // showed a 24 s sentence costing decodeMs=3026 in a single pass.
                // (Native beam semantics, tinyasr.h: 0 = default width 4, 1 = greedy.)
                val decodeStarted = System.currentTimeMillis()
                // One whole decode of [audio] at [beam]; returns parsed aggregate.
                fun decodeWhole(audio: FloatArray, beam: Int): AsrText.Parsed {
                    var lang: String? = null
                    var logpSum = 0.0
                    var tokenCount = 0
                    var wordCount = 0
                    val parts = ArrayList<String>()
                    val segmentMs = ArrayList<Long>()
                    val segments = segmentFloatsAtPauses(audio)
                    // 0.1.32: decode segments two at a time (tinyasr models serve
                    // several file objects; each nativeTranscribe owns its file).
                    // Order preserved; 0.1.31 log: 3 segments 463+494+593 ms serial.
                    val raws: List<String>
                    if (segments.size > 1) {
                        val pool = java.util.concurrent.Executors.newFixedThreadPool(2)
                        try {
                            val futures = segments.map { segment ->
                                pool.submit(java.util.concurrent.Callable {
                                    val t0 = System.currentTimeMillis()
                                    val r = TinyAsrNative.nativeTranscribe(handle, segment, modelCodes, beam)
                                    (System.currentTimeMillis() - t0) to r
                                })
                            }
                            val done = futures.map { it.get() }
                            segmentMs.addAll(done.map { it.first })
                            raws = done.map { it.second }
                        } finally {
                            pool.shutdown()
                        }
                    } else {
                        val segmentStarted = System.currentTimeMillis()
                        raws = listOf(TinyAsrNative.nativeTranscribe(handle, segments[0], modelCodes, beam))
                        segmentMs.add(System.currentTimeMillis() - segmentStarted)
                    }
                    for (raw in raws) {
                        val parsed = AsrText.parseScored(raw)
                        if (lang == null) lang = parsed.lang
                        logpSum += parsed.logpSum
                        tokenCount += parsed.tokenCount
                        wordCount += parsed.wordCount
                        if (parsed.text.isNotBlank()) parts.add(parsed.text.trim())
                    }
                    LiveLog.add(
                        "asr",
                        "whole-decode beam=$beam " +
                            "segments=${segments.size} segmentMs=${segmentMs.joinToString(",")} " +
                            "audioMs=${audio.size * 1000 / 16_000} chars=${parts.joinToString(" ").length} " +
                            "logpSum=${"%.2f".format(logpSum)} tokens=$tokenCount words=$wordCount"
                    )
                    return AsrText.Parsed(lang, parts.joinToString(" "), logpSum, tokenCount, wordCount)
                }
                val parsed = decodeWhole(pcm, FINAL_BEAM)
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
                        "empty-decode pack=$packId codes=${modelCodes ?: "all"} " +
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
            val modelCodes = languages.mapNotNull { pack.modelCode(it) }
            val session = TinyAsrNative.nativeSessionNew(
                handle,
                modelCodes.joinToString(",").ifEmpty { null },
                modelCodes.firstOrNull(),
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
                    val modelCodes = languages.mapNotNull { pack.modelCode(it) }
                    // low_cpu as in the standby session: greedy mid-sentence refreshes,
                    // LIVE_BEAM at sentence end and finish.
                    TinyAsrNative.nativeSessionNew(
                        handle,
                        modelCodes.joinToString(",").ifEmpty { null },
                        modelCodes.firstOrNull(),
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
                liveBatchSamples = FIRST_LIVE_PUSH_SAMPLES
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
        var scheduleNow = false
        var scheduleBatch = false
        synchronized(pendingLock) {
            pendingChunks.addLast(pcm)
            pendingSamples += pcm.size
            // Hard bound: if recognition ever falls seconds behind, drop the oldest audio
            // rather than letting the preview lag further and further behind the voice.
            while (pendingSamples > MAX_PENDING_SAMPLES && pendingChunks.size > 1) {
                pendingSamples -= pendingChunks.removeFirst().size
            }
            liveQueuedPushes.set(pendingChunks.size)
            if (pendingChunks.size > liveQueuedPeak.get()) liveQueuedPeak.set(pendingChunks.size)
            if (pendingSamples > liveQueuedPeakSamples.get()) liveQueuedPeakSamples.set(pendingSamples)
            // First push immediately (fast first preview); afterwards one native push per
            // adaptive batch (~300 ms, more when pushes run slow) instead of one per chunk.
            val ready = (livePushCount == 0 && pendingSamples >= FIRST_LIVE_PUSH_SAMPLES) || pendingSamples >= liveBatchSamples
            if (ready && !drainScheduled) {
                drainScheduled = true
                scheduleNow = true
            } else if (!ready && !batchTimerScheduled) {
                batchTimerScheduled = true
                scheduleBatch = true
            }
        }
        if (scheduleNow) executor.execute { drainPendingLive() }
        if (scheduleBatch) {
            batchScheduler.schedule(
                {
                    synchronized(pendingLock) { batchTimerScheduled = false }
                    executor.execute { drainPendingLive() }
                },
                liveBatchSamples * 1000L / 16_000,
                TimeUnit.MILLISECONDS,
            )
        }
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
            // Cap one native push at 200 ms: merging a 900 ms backlog into a single push
            // made that push cost 867 ms and the queue snowball (0.1.8 log).
            val take = minOf(pendingSamples, MAX_DRAIN_SAMPLES)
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
            // Adapt the batch to push cost: a slow re-decode (open segment growing) gets
            // fewer, bigger pushes so the queue cannot run away (0.1.7: avgMs=64,
            // maxMs=594, queuedPeak=11); fast pushes return to the base cadence so the
            // card stays lively. First preview is unaffected (first push is immediate).
            // 0.1.31 backpressure: thresholds lowered (0.1.30 log avgMs=31,
            // maxMs=460, queuedPeak=9 chunks/450 ms while batch stayed 100 ms).
            // First ~2 s push at 50 ms cadence so the first preview lands sooner
            // (was 1263 ms); then settle to the adaptive batch.
            liveBatchSamples = when {
                pushMs > SLOW_PUSH_MS -> MAX_LIVE_PUSH_SAMPLES
                pushMs > MEDIUM_PUSH_MS -> MEDIUM_LIVE_PUSH_SAMPLES
                livePushCount <= EARLY_PUSHES -> FIRST_LIVE_PUSH_SAMPLES
                else -> MIN_LIVE_PUSH_SAMPLES
            }
            val before = livePreview.text
            val beforeStable = livePreview.stableCharCount
            val text = livePreview.apply(events)
            if (livePushCount % LIVE_LOG_EVERY_PUSHES == 0) {
                LiveLog.add(
                    "asr",
                    "live partial pushes=$livePushCount avgMs=${livePushTotalMs / livePushCount} " +
                        "maxMs=$livePushMaxMs queued=${liveQueuedPushes.get()} " +
                        "queuedPeak=${liveQueuedPeak.get()} queuedPeakMs=${liveQueuedPeakSamples.get() / 16} " +
                        "coalesced=$liveCoalescedChunks batchMs=${liveBatchSamples / 16} " +
                        "settledWords=${livePreview.shownSettledWordCount} " +
                        "nativeCommittedWords=${livePreview.nativeCommittedWordCount} " +
                        "stableWords=${livePreview.stableWordCount} " +
                        "partialWords=${livePreview.partialWordCount}"
                )
            }
            if (text != before || livePreview.stableCharCount != beforeStable) {
                liveOnPreview?.invoke(text, livePreview.stableCharCount)
            }
            // Adaptive endpoint hint after every push (EOU may arrive without text change).
            liveOnHint?.invoke(livePreview.endpointHint(System.currentTimeMillis()))
        } catch (e: Throwable) {
            closeLiveLocked()
        }
        // More audio may have arrived while this push ran; drain again immediately only
        // when a full batch is waiting, otherwise the batch timer (or finish) collects it.
        val more = synchronized(pendingLock) {
            if (pendingSamples >= liveBatchSamples && !drainScheduled) {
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

    private fun handleFor(pack: ModelPack): Long {
        loaded.remove(pack.id)?.let { loaded[pack.id] = it; return it }
        if (threads == 0) threads = TinyAsrNative.nativePinBigCores().coerceIn(1, threadCap)
        while (loaded.size >= maxLoaded) {
            // Never free the pack an open live session was created from; exceed the cap instead.
            val oldest = loaded.keys.firstOrNull { it != livePackId && it != standbyPackId } ?: break
            loaded.remove(oldest)?.let { TinyAsrNative.nativeFree(it) }
        }
        val handle = TinyAsrNative.nativeLoad(store.packFile(pack).path, store.vadFile.path, threads)
        loaded[pack.id] = handle
        return handle
    }

    /** Frees every loaded pack (after a delete, or when memory is low), closing any live session first. */
    suspend fun release() = withContext(dispatcher) {
        closeLiveLocked()
        freeStandbyLocked()
        loaded.values.forEach { TinyAsrNative.nativeFree(it) }
        loaded.clear()
    }

    companion object {
        /** Beam width of the final whole-recording pass (native default is 4; wider = more accurate). */
        const val FINAL_BEAM = 5

        /** Beam of sentence-end/finish re-decodes (native default 4); mid-sentence refreshes are greedy via low_cpu. */
        const val LIVE_BEAM = 4

        /** Pending live audio cap (0.5 s at 16 kHz, 0.1.31); older chunks drop instead of lagging behind the voice. */
        const val MAX_PENDING_SAMPLES = 6_000

        /** First push after only 50 ms so the first preview stays fast. */
        const val FIRST_LIVE_PUSH_SAMPLES = 800

        /** Base cadence 100 ms. Bigger batches made each native re-decode heavier and the
         * queue snowballed (0.1.8: batchMs=600, queuedPeak=18, avgMs=91, first preview 2059 ms);
         * 0.1.6 at ~50-100 ms cadence had first preview 847 ms and avgMs=21. */
        const val MIN_LIVE_PUSH_SAMPLES = 1_600

        /** Batch when pushes run medium-slow (150 ms) / slow (200 ms): fewer re-decodes, hard cap. */
        const val MEDIUM_LIVE_PUSH_SAMPLES = 2_400
        const val MAX_LIVE_PUSH_SAMPLES = 3_200
        const val MAX_DRAIN_SAMPLES = 3_200
        const val MEDIUM_PUSH_MS = 25L
        const val SLOW_PUSH_MS = 50L

        /** Pushes at 50 ms cadence at take start (~2 s) for a fast first preview. */
        const val EARLY_PUSHES = 12

        /** Log aggregated partial latency every this many pushes. */
        const val LIVE_LOG_EVERY_PUSHES = 20

        /** Longest single final-pass decode: 10 s at 16 kHz; longer takes segment at pauses. */
        const val MAX_FINAL_SEGMENT_SAMPLES = 160_000
    }
}

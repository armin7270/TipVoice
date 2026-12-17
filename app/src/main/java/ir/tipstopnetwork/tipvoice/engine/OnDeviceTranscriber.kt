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
data class AsrWord(val text: String, val start: Double = 0.0, val end: Double = 0.0, val join: Boolean = false)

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
        val nl = result.indexOf('\n')
        if (nl < 0) return null to ""
        val lang = result.substring(0, nl).trim().ifEmpty { null }
        return lang to join(result.substring(nl + 1))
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
) : OnDeviceTranscriber {
    private val executor = Executors.newSingleThreadExecutor { r -> Thread(r, "tipvoice-asr").apply { isDaemon = true } }
    private val dispatcher = executor.asCoroutineDispatcher()
    private val loaded = LinkedHashMap<String, Long>()
    private var threads = 0

    // Live-preview session state. Confined to the executor thread, like [loaded]; the session is never driven
    // from anywhere else, and its pack is never evicted (freed) while the session is open.
    private var liveSession = 0L
    private var livePackId: String? = null
    private var livePreview = LivePreview()
    private var liveOnPreview: ((String) -> Unit)? = null
    private val liveQueuedPushes = AtomicInteger(0)
    private val warmedPacks = HashSet<String>()

    // Partial-latency accounting for the live session (executor thread only); logged in aggregate so
    // the 100 ms push cadence does not flood the log. Counts and durations only, never text.
    private var livePushCount = 0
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
                // Final pass over the whole recording: wider beam than the live preview for accuracy.
                // (Native beam semantics, tinyasr.h: 0 = default width 4, 1 = greedy.)
                val decodeStarted = System.currentTimeMillis()
                val raw = TinyAsrNative.nativeTranscribe(handle, pcm, modelCodes, FINAL_BEAM)
                val decodeMs = System.currentTimeMillis() - decodeStarted
                val (lang, text) = AsrText.parse(raw)
                LiveLog.add(
                    "asr",
                    "final beam=$FINAL_BEAM audioMs=${pcm.size * 1000 / 16_000} " +
                        "decodeMs=$decodeMs chars=${text.length}"
                )
                val appCode = lang?.let { m -> pack.languages.firstOrNull { it.modelCode.equals(m, true) }?.code ?: m.substringBefore('-') }
                SttResult.Success(text = text, latencyMs = System.currentTimeMillis() - started, detectedLanguage = appCode)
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
        executor.execute {
            if (packId in warmedPacks || liveSession != 0L) return@execute
            try {
                val pack = ModelPacks.find(packId) ?: return@execute
                if (!TinyAsrNative.isAvailable || !store.isInstalled(pack)) return@execute
                val started = System.currentTimeMillis()
                val handle = handleFor(pack)
                val modelCodes = languages.mapNotNull { pack.modelCode(it) }
                val session = TinyAsrNative.nativeSessionNew(
                    handle,
                    modelCodes.joinToString(",").ifEmpty { null },
                    modelCodes.firstOrNull(),
                    LIVE_BEAM,
                    false,
                )
                if (session != 0L) TinyAsrNative.nativeSessionFree(session)
                warmedPacks.add(packId)
                LiveLog.add("asr", "warmUp pack=$packId warmMs=${System.currentTimeMillis() - started}")
            } catch (e: Throwable) {
                // Warm-up only; the real session start will surface any real failure.
            }
        }
    }

    /**
     * Starts a live-preview session for [packId] on the ASR thread; [onPreview] is called there with the full
     * preview text whenever it changes (post to the UI thread in the callback). Call before recording starts so
     * queued [pushLive] chunks land after the session exists. Any previous session is closed first.
     *
     * Preview only and best-effort: an unknown/uninstalled pack, a missing native library or any native failure
     * silently leaves the preview off — [transcribe] (the final, inserted text) is unaffected either way.
     */
    fun startLive(packId: String, languages: Set<String>, onPreview: (String) -> Unit) {
        executor.execute {
            closeLiveLocked()
            try {
                val pack = ModelPacks.find(packId) ?: return@execute
                if (!TinyAsrNative.isAvailable || !store.isInstalled(pack)) return@execute
                val handle = handleFor(pack)
                val modelCodes = languages.mapNotNull { pack.modelCode(it) }
                // Live preview: narrower beam than the final pass so partials stay close to real time;
                // the inserted text still comes from the wide-beam whole-recording pass.
                val session = TinyAsrNative.nativeSessionNew(
                    handle,
                    modelCodes.joinToString(",").ifEmpty { null },
                    modelCodes.firstOrNull(),
                    LIVE_BEAM,
                    false,
                )
                if (session == 0L) return@execute
                liveSession = session
                livePackId = pack.id
                livePreview = LivePreview()
                liveOnPreview = onPreview
                livePushCount = 0
                livePushTotalMs = 0
                livePushMaxMs = 0
                LiveLog.add("asr", "live session started beam=$LIVE_BEAM")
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
        if (liveQueuedPushes.incrementAndGet() > MAX_QUEUED_LIVE_PUSHES) {
            liveQueuedPushes.decrementAndGet()
            return
        }
        executor.execute {
            liveQueuedPushes.decrementAndGet()
            val session = liveSession
            if (session == 0L) return@execute
            try {
                val pushStarted = System.currentTimeMillis()
                val events = TinyAsrNative.nativeSessionPush(session, pcm) ?: return@execute
                val pushMs = System.currentTimeMillis() - pushStarted
                livePushCount++
                livePushTotalMs += pushMs
                if (pushMs > livePushMaxMs) livePushMaxMs = pushMs
                if (livePushCount % LIVE_LOG_EVERY_PUSHES == 0) {
                    LiveLog.add(
                        "asr",
                        "live partial pushes=$livePushCount avgMs=${livePushTotalMs / livePushCount} " +
                            "maxMs=$livePushMaxMs queued=${liveQueuedPushes.get()} " +
                            "committedWords=${livePreview.committedWordCount} " +
                            "partialWords=${livePreview.partialWordCount}"
                    )
                }
                val before = livePreview.text
                val text = livePreview.apply(events)
                if (text != before) liveOnPreview?.invoke(text)
            } catch (e: Throwable) {
                closeLiveLocked()
            }
        }
    }

    /**
     * Ends the live session (flush + free) on the ASR thread, delivering one last preview if the flush changed
     * it. Queue this before the final [transcribe] so the session is gone before the whole-recording pass runs.
     * Safe to call when no session is running.
     */
    fun finishLive() {
        executor.execute {
            val session = liveSession
            if (session != 0L) {
                try {
                    val finishStarted = System.currentTimeMillis()
                    val events = TinyAsrNative.nativeSessionFinish(session)
                    LiveLog.add(
                        "asr",
                        "live finish beam=$LIVE_BEAM durationMs=${System.currentTimeMillis() - finishStarted} " +
                            "pushes=$livePushCount"
                    )
                    if (events != null) {
                        val before = livePreview.text
                        val text = livePreview.apply(events)
                        if (text != before) liveOnPreview?.invoke(text)
                    }
                } catch (e: Throwable) {
                    // Preview only; closing below is all that matters.
                }
            }
            closeLiveLocked()
        }
    }

    /**
     * Drops the live session without flushing it. This is what stopping/cancelling dictation wants: the preview
     * card closes immediately and the final text comes from [transcribe], so a flush would only delay insertion.
     * Safe to call when no session is running.
     */
    fun cancelLive() {
        executor.execute { closeLiveLocked() }
    }

    /** Executor thread only. Frees the live session (if any) and forgets its callback. */
    private fun closeLiveLocked() {
        if (liveSession != 0L) {
            runCatching { TinyAsrNative.nativeSessionFree(liveSession) }
            liveSession = 0L
        }
        livePackId = null
        liveOnPreview = null
        livePreview.reset()
    }

    private fun handleFor(pack: ModelPack): Long {
        loaded.remove(pack.id)?.let { loaded[pack.id] = it; return it }
        if (threads == 0) threads = TinyAsrNative.nativePinBigCores().coerceIn(1, 4)
        while (loaded.size >= maxLoaded) {
            // Never free the pack an open live session was created from; exceed the cap instead.
            val oldest = loaded.keys.firstOrNull { it != livePackId } ?: break
            loaded.remove(oldest)?.let { TinyAsrNative.nativeFree(it) }
        }
        val handle = TinyAsrNative.nativeLoad(store.packFile(pack).path, store.vadFile.path, threads)
        loaded[pack.id] = handle
        return handle
    }

    /** Frees every loaded pack (after a delete, or when memory is low), closing any live session first. */
    suspend fun release() = withContext(dispatcher) {
        closeLiveLocked()
        loaded.values.forEach { TinyAsrNative.nativeFree(it) }
        loaded.clear()
        warmedPacks.clear()
    }

    companion object {
        /** Beam width of the final whole-recording pass (native default is 4; wider = more accurate). */
        const val FINAL_BEAM = 5

        /** Beam width of live-preview re-decodes (narrower = partials closer to real time). */
        const val LIVE_BEAM = 3

        /** ~6 s of 100 ms chunks; beyond this the preview drops audio instead of growing the queue. */
        const val MAX_QUEUED_LIVE_PUSHES = 60

        /** Log aggregated partial latency every this many pushes (~2 s of audio). */
        const val LIVE_LOG_EVERY_PUSHES = 20
    }
}

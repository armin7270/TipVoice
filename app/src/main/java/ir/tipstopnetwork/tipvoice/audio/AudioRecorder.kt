package ir.tipstopnetwork.tipvoice.audio

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.audiofx.AudioEffect
import android.media.audiofx.NoiseSuppressor
import ir.tipstopnetwork.tipvoice.data.LiveLog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Microphone capture for dictation: mono 16 kHz PCM, optional energy-VAD auto-stop, optional live tap.
 *
 * Only platform noise suppression is attached to the recorder's audio session when the device offers
 * it, and it is always released with the recorder, on every path (manual stop, auto-stop
 * followed by [stopAndGetPcm], start failure, read failure). A read failure mid-recording (microphone
 * taken away, HAL error) is reported through `onError` after cleanup, never swallowed silently, so the
 * caller can reset its UI instead of waiting on a dead recording.
 */
class AudioRecorder {

    private val isRecordingFlag = AtomicBoolean(false)
    private var audioRecord: AudioRecord? = null
    private var recordJob: Job? = null
    private var audioEffects: List<AudioEffect> = emptyList()
    private var vadDetector: EnergyVad.AutoStopDetector? = null
    private var vadTrailingSilenceMs: Int = EnergyVad.DEFAULT_TRAILING_SILENCE_MS
    private var vadStatsLogged = false
    private var pcmBuffer = ShortArray(16_000 * 8)
    private var pcmSize = 0
    private val bufferLock = Any()

    /** Smoothed-free input level 0..1 of the latest chunk, for the bubble's live animation only. */
    @Volatile
    var level: Float = 0f
        private set

    val isRecording: Boolean
        get() = isRecordingFlag.get()

    /** True once the VAD has confirmed real speech in the current recording. */
    val hasSpeechDetected: Boolean
        get() = vadDetector?.hasSpeech == true

    /** Adaptive endpoint hint from the live session (ASR thread); detector stays the decider. */
    fun updateEndpointHint(hint: AdaptiveEndpoint.Hint?) {
        vadDetector?.updateEndpointHint(hint)
    }

    /** Last take's speech-end to stop wait (ms), for the insert-latency estimate log. */
    @Volatile var lastSpeechToStopMs: Long = 0L
        private set

    @SuppressLint("MissingPermission")
    /**
     * @param onChunk optional live tap: called on the recording thread with each chunk after gain, as a fresh
     * mono 16 kHz float array in [-1, 1] (ownership passes to the callback). For the live preview only; the
     * recorded PCM returned by [stopAndGetPcm] is unchanged. A throwing callback never stops the recording.
     * @param trailingSilenceMs endpoint silence for the VAD auto-stop (see [EnergyVad.AutoStopDetector]).
     * @param onError called (on the recording thread for mid-recording failures) when the microphone
     * cannot be opened/started or a read fails; the recorder is already cleaned up by then.
     */
    fun start(
        scope: CoroutineScope,
        vadAutoStop: Boolean,
        tuning: AudioTuning = AudioTuning(),
        onAutoStop: () -> Unit,
        onError: (String) -> Unit,
        onChunk: ((FloatArray) -> Unit)? = null,
        trailingSilenceMs: Int = EnergyVad.DEFAULT_TRAILING_SILENCE_MS,
        adaptiveEndpointEnabled: Boolean = false,
        autoLanguageMode: Boolean = false,
        /** Speculative decode checkpoint (0.1.16): once per trailing-silence run, a
         *  snapshot copy of the buffered PCM so far. Recording continues untouched. */
        onSilenceCheckpoint: ((snapshot: ShortArray, silenceMs: Long, speechMs: Long) -> Unit)? = null,
        /** Confirmed speech resumed after a checkpoint: the snapshot is stale. */
        onSpeechResumed: (() -> Unit)? = null
    ): Boolean {
        if (!isRecordingFlag.compareAndSet(false, true)) return false

        val minBufBytes = AudioRecord.getMinBufferSize(
            WavEncoder.DEFAULT_SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        )
        if (minBufBytes == AudioRecord.ERROR || minBufBytes == AudioRecord.ERROR_BAD_VALUE) {
            isRecordingFlag.set(false)
            onError("Microphone initialization failed (unsupported audio configuration).")
            return false
        }

        val bufferSizeBytes = (minBufBytes * 2).coerceAtLeast(4096)
        val recorder = createRecorder(bufferSizeBytes)
        if (recorder == null || recorder.state != AudioRecord.STATE_INITIALIZED) {
            recorder?.release()
            isRecordingFlag.set(false)
            onError("Could not open microphone. Check microphone permission.")
            return false
        }

        synchronized(bufferLock) {
            pcmSize = 0
        }

        audioRecord = recorder
        audioEffects = attachAudioEffects(recorder.audioSessionId)
        val detector = if (vadAutoStop) {
            EnergyVad.AutoStopDetector(
                energyThreshold = tuning.energyThreshold,
                trailingSilenceMs = trailingSilenceMs,
                adaptiveEnabled = adaptiveEndpointEnabled,
                autoLanguageMode = autoLanguageMode
            )
        } else {
            null
        }
        vadDetector = detector
        vadTrailingSilenceMs = trailingSilenceMs
        vadStatsLogged = false

        try {
            recorder.startRecording()
        } catch (e: Exception) {
            releaseRecorderAndEffects()
            vadDetector = null
            isRecordingFlag.set(false)
            LiveLog.add("audio", "recorder start failed error=${e.javaClass.simpleName}")
            onError("Failed to start recording: ${e.message ?: "unknown error"}")
            return false
        }

        recordJob = scope.launch(Dispatchers.IO) {
            // 50 ms chunks: halves the live-preview feed latency versus 100 ms chunks.
            val chunk = ShortArray(800)
            var autoStopTriggered = false
            var checkpointFired = false
            var seenResumes = 0
            try {
                while (isActive && isRecordingFlag.get()) {
                    val readCount = recorder.read(chunk, 0, chunk.size)
                    when {
                        readCount > 0 -> {
                            tuning.applyGain(chunk, readCount)
                            level = chunkLevel(chunk, readCount)
                            synchronized(bufferLock) {
                                if (pcmSize + readCount > pcmBuffer.size) {
                                    pcmBuffer = pcmBuffer.copyOf(
                                        maxOf(pcmBuffer.size * 2, pcmSize + readCount)
                                    )
                                }
                                chunk.copyInto(pcmBuffer, pcmSize, 0, readCount)
                                pcmSize += readCount
                            }
                            if (onChunk != null) {
                                val floats = FloatArray(readCount) { chunk[it] / 32768f }
                                runCatching { onChunk(floats) }
                            }
                            if (detector != null && !autoStopTriggered) {
                                if (detector.processChunk(chunk, readCount)) {
                                    autoStopTriggered = true
                                    logVadStats(detector, endpoint = true)
                                    onAutoStop()
                                    break
                                }
                                // Speculative checkpoint (0.1.16): speech resumed =>
                                // invalidate; a fresh silence run may checkpoint again.
                                if (detector.speechResumeCount != seenResumes) {
                                    seenResumes = detector.speechResumeCount
                                    checkpointFired = false
                                    runCatching { onSpeechResumed?.invoke() }
                                }
                                if (onSilenceCheckpoint != null && !checkpointFired &&
                                    detector.hasSpeech &&
                                    detector.currentSilenceMs >= SPECULATIVE_CHECKPOINT_MS
                                ) {
                                    checkpointFired = true
                                    val snapshot = synchronized(bufferLock) {
                                        pcmBuffer.copyOf(pcmSize)
                                    }
                                    runCatching {
                                        onSilenceCheckpoint(
                                            snapshot,
                                            detector.currentSilenceMs,
                                            detector.speechMs,
                                        )
                                    }
                                }
                            }
                        }
                        readCount == 0 -> {
                            // Blocking reads should not spin; yield the thread briefly if one does.
                            Thread.sleep(5)
                        }
                        else -> {
                            // Negative: ERROR_INVALID_OPERATION / ERROR_BAD_VALUE / ERROR_DEAD_OBJECT…
                            // A manual stop flips the flag first, so only report a genuine failure.
                            if (isRecordingFlag.get()) {
                                failRecording(onError, "Microphone read failed (code $readCount). Recording stopped.")
                            }
                            break
                        }
                    }
                }
            } catch (e: Exception) {
                if (isRecordingFlag.get() && isActive) {
                    LiveLog.add("audio", "recorder read exception error=${e.javaClass.simpleName}")
                    failRecording(onError, "Microphone read failed: ${e.message ?: "unknown error"}")
                }
            }
        }
        return true
    }

    fun stopAndGetPcm(): ShortArray {
        if (!isRecordingFlag.compareAndSet(true, false)) return ShortArray(0)

        vadDetector?.let { logVadStats(it, endpoint = false) }
        vadDetector = null

        try {
            audioRecord?.stop()
        } catch (_: Exception) {
        }
        recordJob?.cancel()
        recordJob = null
        releaseRecorderAndEffects()

        level = 0f
        return synchronized(bufferLock) {
            val arr = pcmBuffer.copyOf(pcmSize)
            pcmSize = 0
            arr
        }
    }

    /**
     * Mid-recording failure: claim the stop (so a racing [stopAndGetPcm] does not double-release),
     * free the recorder/effects, then tell the caller. The buffered PCM is dropped with the failure;
     * the caller resets to idle from `onError`.
     */
    private fun failRecording(onError: (String) -> Unit, message: String) {
        if (!isRecordingFlag.compareAndSet(true, false)) return
        vadDetector?.let { logVadStats(it, endpoint = false) }
        vadDetector = null
        try {
            audioRecord?.stop()
        } catch (_: Exception) {
        }
        releaseRecorderAndEffects()
        level = 0f
        synchronized(bufferLock) { pcmSize = 0 }
        LiveLog.add("audio", "recording failed; microphone released")
        onError(message)
    }

    /** Releases effects before the recorder they are attached to; safe to call twice. */
    private fun releaseRecorderAndEffects() {
        val effects = audioEffects
        audioEffects = emptyList()
        for (effect in effects) {
            runCatching { effect.setEnabled(false) }
            runCatching { effect.release() }
        }
        try {
            audioRecord?.release()
        } catch (_: Exception) {
        }
        audioRecord = null
    }

    /**
     * Attaches the platform voice effects the device offers to [sessionId], enabling each one.
     * Anything unavailable, uncreatable or refusing to enable is skipped (and released), never fatal:
     * dictation must still work on devices without a DSP front-end. Logs effect names only.
     */
    private fun attachAudioEffects(sessionId: Int): List<AudioEffect> {
        val attached = ArrayList<AudioEffect>(3)
        val activeNames = ArrayList<String>(3)

        fun <T : AudioEffect> attach(name: String, isAvailable: () -> Boolean, create: () -> T?) {
            if (!runCatching { isAvailable() }.getOrDefault(false)) return
            val effect = runCatching { create() }.getOrNull() ?: return
            val enabled = runCatching {
                effect.setEnabled(true) == AudioEffect.SUCCESS && effect.enabled
            }.getOrDefault(false)
            if (enabled) {
                attached.add(effect)
                activeNames.add(name)
            } else {
                runCatching { effect.release() }
            }
        }

        // Noise suppression only. Automatic gain control is deliberately NOT attached: on the
        // 0.1.2 device log it pumped the room noise floor up (noiseFloor~117 against a 350
        // threshold), which both fights the adaptive VAD threshold and can push noise blips
        // over it, resetting the silence endpoint and making the user wait after the sentence.
        // Echo cancellation is for speakerphone playback, which dictation never does.
        // VOICE_RECOGNITION already gets the platform's recognition front-end, and the user's
        // own gain setting (AudioTuning) covers quiet speakers without pumping silence.
        attach("noiseSuppressor", NoiseSuppressor::isAvailable) { NoiseSuppressor.create(sessionId) }

        LiveLog.add(
            "audio",
            "effects=${if (activeNames.isEmpty()) "none" else activeNames.joinToString(",")}"
        )
        return attached
    }

    /** VAD counters/levels only — never any dictated content. Logged once per recording. */
    private fun logVadStats(detector: EnergyVad.AutoStopDetector, endpoint: Boolean) {
        if (vadStatsLogged) return
        vadStatsLogged = true
        val s = detector.stats
        lastSpeechToStopMs = s.lastSpeechToStopMs
        LiveLog.add(
            "vad",
            "endpoint=${s.endpointReason.name.lowercase()} autoStop=$endpoint " +
                "trailingSilenceMs=$vadTrailingSilenceMs " +
                "speechMs=${s.speechMs} silenceMs=${s.silenceMs} " +
                "trailingActualMs=${s.trailingSilenceActualMs} " +
                "lastSpeechToStopMs=${s.lastSpeechToStopMs} blipsIgnored=${s.blipsIgnored} " +
                "blipMs=${s.blipMs} blipPeakRms=${s.blipPeakRms.toInt()} speechResumes=${s.speechResumes} " +
                "softTailMs=${s.softTailMs} requiredSilenceMs=${s.requiredSilenceMs} " +
                "eouP=${"%.2f".format(s.eouP)} " +
                "initialRms=${s.initialRms.toInt()} firstSpeechAtMs=${s.firstSpeechAtMs} " +
                "noiseFloor=${s.noiseFloor.toInt()} noiseFloorStart=${s.noiseFloorStart.toInt()} " +
                "noiseFloorPeak=${s.noiseFloorPeak.toInt()} " +
                "threshold=${s.threshold.toInt()} thresholdPeak=${s.thresholdPeak.toInt()}"
        )
    }

    private fun chunkLevel(chunk: ShortArray, count: Int): Float {
        var sum = 0.0
        for (i in 0 until count) {
            val v = chunk[i].toDouble() / 32768.0
            sum += v * v
        }
        val rms = Math.sqrt(sum / count)
        return (rms * 7.0).toFloat().coerceIn(0f, 1f)
    }

    @SuppressLint("MissingPermission")
    private fun createRecorder(bufferSizeBytes: Int): AudioRecord? {
        val sources = listOf(
            MediaRecorder.AudioSource.VOICE_RECOGNITION,
            MediaRecorder.AudioSource.MIC
        )
        for (source in sources) {
            val candidate = runCatching {
                AudioRecord(
                    source,
                    WavEncoder.DEFAULT_SAMPLE_RATE,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    bufferSizeBytes
                )
            }.getOrNull()
            if (candidate != null && candidate.state == AudioRecord.STATE_INITIALIZED) {
                return candidate
            }
            candidate?.release()
        }
        return null
    }

    companion object {
        /** Trailing silence before the speculative-decode snapshot (0.1.16): early
         *  enough that a 400-650 ms decode finishes inside the endpoint wait. */
        const val SPECULATIVE_CHECKPOINT_MS = 600L
    }
}

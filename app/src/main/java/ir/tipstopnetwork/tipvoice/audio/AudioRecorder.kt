package ir.tipstopnetwork.tipvoice.audio

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.audiofx.AudioEffect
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
 * No platform audio effects are attached (0.1.37: the platform NoiseSuppressor on Armin's Xiaomi
 * crushed an already quiet voice — initialRms 12-13, take peak 0.215, blank decode — while
 * VOICE_RECOGNITION already carries the platform recognition front-end). A bounded adaptive
 * gain ([AudioNormalize.AdaptiveGain]) lifts quiet takes before VAD/live/buffer instead.
 * A read failure mid-recording (microphone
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

    /** Record-relative first confirmed speech of the current take (ms), -1 if none. */
    val firstSpeechAtMs: Long get() = vadDetector?.firstSpeechAtMsValue ?: -1L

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
        adaptiveEndpointEnabled: Boolean = false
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
        val adaptiveGain = AudioNormalize.AdaptiveGain()
        val detector = if (vadAutoStop) {
            EnergyVad.AutoStopDetector(
                energyThreshold = tuning.energyThreshold,
                trailingSilenceMs = trailingSilenceMs,
                adaptiveEnabled = adaptiveEndpointEnabled,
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
            try {
                while (isActive && isRecordingFlag.get()) {
                    val readCount = recorder.read(chunk, 0, chunk.size)
                    when {
                        readCount > 0 -> {
                            tuning.applyGain(chunk, readCount)
                            adaptiveGain.process(chunk, readCount)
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
                            if (detector != null && !autoStopTriggered &&
                                detector.processChunk(chunk, readCount)
                            ) {
                                autoStopTriggered = true
                                logVadStats(detector, endpoint = true)
                                onAutoStop()
                                break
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

        // Nothing attached (0.1.37). NoiseSuppressor crushed Armin's quiet voice on his Xiaomi
        // (0.1.36 log: effects=noiseSuppressor, initialRms 12-13, peak 0.215, blank-on-speech);
        // VOICE_RECOGNITION already gets the platform's recognition front-end. Automatic gain
        // control stays unattached too: on the 0.1.2 log it pumped the room floor up and fought
        // the adaptive VAD. Echo cancellation is for speakerphone playback, which dictation
        // never does. Quiet-voice rescue is the bounded software gain in AudioNormalize plus
        // the user's own gain setting (AudioTuning), neither of which pumps silence.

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
        // Two short lines (VadLog): the old single ~355-char line was cut
        // by the log cap even after the 0.1.32 raise to 340.
        VadLog.lines(s, vadTrailingSilenceMs, endpoint).forEach { LiveLog.add("vad", it) }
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

}

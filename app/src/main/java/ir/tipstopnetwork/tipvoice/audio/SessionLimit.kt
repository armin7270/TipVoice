package ir.tipstopnetwork.tipvoice.audio

/**
 * Length limit for one dictation session. Whisper-style servers get slow on long audio, so
 * TipVoice warns shortly before the limit, then stops and still transcribes what was recorded.
 */
object SessionLimit {
    const val DEFAULT_SECONDS = 300
    const val MIN_SECONDS = 60
    const val MAX_SECONDS = 600
    const val STEP_SECONDS = 30
    private const val WARN_BEFORE_SECONDS = 60

    private const val BASE_READ_TIMEOUT_MS = 45_000L
    private const val MAX_READ_TIMEOUT_MS = 240_000L
    private const val WAV_BYTES_PER_SECOND = 32_000L // 16 kHz mono 16-bit
    private const val WAV_HEADER_BYTES = 44L

    fun sanitize(seconds: Int): Int = seconds.coerceIn(MIN_SECONDS, MAX_SECONDS)

    /** Seconds into the recording at which the warning appears (one minute before the limit). */
    fun warnAtSeconds(limitSeconds: Int): Int {
        val limit = sanitize(limitSeconds)
        return if (limit >= 2 * WARN_BEFORE_SECONDS) limit - WARN_BEFORE_SECONDS else limit * 3 / 4
    }

    fun format(seconds: Int): String = "%d:%02d".format(seconds / 60, seconds % 60)

    enum class Phase { OK, WARN, STOP }

    fun phase(elapsedSeconds: Int, limitSeconds: Int): Phase {
        val limit = sanitize(limitSeconds)
        return when {
            elapsedSeconds >= limit -> Phase.STOP
            elapsedSeconds >= warnAtSeconds(limit) -> Phase.WARN
            else -> Phase.OK
        }
    }

    fun audioSeconds(wavBytes: Int): Double =
        ((wavBytes - WAV_HEADER_BYTES).coerceAtLeast(0L)) / WAV_BYTES_PER_SECOND.toDouble()

    /** Read timeout that grows with the audio length: 45 s plus 1.5 s per audio second, capped at 4 minutes. */
    fun readTimeoutMs(wavBytes: Int): Long =
        (BASE_READ_TIMEOUT_MS + (audioSeconds(wavBytes) * 1_500).toLong()).coerceIn(BASE_READ_TIMEOUT_MS, MAX_READ_TIMEOUT_MS)
}

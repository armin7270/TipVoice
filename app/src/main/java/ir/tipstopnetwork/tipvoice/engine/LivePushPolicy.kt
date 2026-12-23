// SPDX-License-Identifier: GPL-3.0-or-later
package ir.tipstopnetwork.tipvoice.engine

/**
 * Live-preview push sizing (0.1.33, measured on the host native library with
 * the real en-fa pack, JFK clip x2 = 22 s, beam 4 low_cpu, 2 native threads):
 *
 *  - 50 ms pushes (800 samples): 441 pushes, avg 19 ms, max spike 881 ms,
 *    total native time 8485 ms, first text at 1300 ms of audio.
 *  - 100 ms pushes (1600 samples): 221 pushes, avg 29 ms, max spike 396 ms,
 *    total native time 6594 ms, first text at 1300 ms of audio.
 *  - 200 ms pushes (3200 samples): 111 pushes, avg 77 ms, max spike 1503 ms,
 *    total native time 8565 ms, first text at 1400 ms of audio.
 *
 * So 100 ms is the measured optimum and the first preview is bounded by the
 * model itself (~980 ms of speech after onset on the host clip; Armin's
 * 0.1.32 log: firstSpeechAtMs=920, first preview 1832 ms = 912 ms of
 * speech), not by push cadence. The old adaptation made it worse: a slow
 * push grew the batch to 200 ms, whose re-decode spiked harder (537 ms on
 * the phone), and during that spike 50 ms recorder chunks queued to
 * queuedPeak=7. Fixed 100 ms pushes, one push capped at 100 ms of audio,
 * and stale pending audio dropped past 200 ms keep the preview current;
 * the inserted text never comes from the live session, so dropping stale
 * preview audio cannot lose dictated words.
 */
object LivePushPolicy {

    /** One native push: 100 ms at 16 kHz, the measured optimum above. */
    const val PUSH_SAMPLES = 1_600

    /** Pending preview audio cap: 200 ms. Older audio drops instead of lagging. */
    const val MAX_PENDING_SAMPLES = 3_200

    /** Recorder chunk: 50 ms, so the pending queue can never exceed 4 chunks. */
    const val RECORDER_CHUNK_SAMPLES = 800
    const val MAX_QUEUED_CHUNKS = MAX_PENDING_SAMPLES / RECORDER_CHUNK_SAMPLES

    enum class Action { DRAIN_NOW, WAIT_FOR_MORE }

    /**
     * A full push drains immediately (no batch timer delaying the first
     * preview); a partial push waits for the next recorder chunk, which
     * arrives 50 ms later while recording. If a drain is already running,
     * its completion re-checks the pending buffer, so no second drain is
     * queued behind it.
     */
    fun decide(pendingSamples: Int, drainScheduled: Boolean): Action =
        if (pendingSamples >= PUSH_SAMPLES && !drainScheduled) Action.DRAIN_NOW
        else Action.WAIT_FOR_MORE

    /** Samples to drop from the head so pending audio stays within the cap. */
    fun dropSamples(pendingSamples: Int): Int =
        (pendingSamples - MAX_PENDING_SAMPLES).coerceAtLeast(0)
}

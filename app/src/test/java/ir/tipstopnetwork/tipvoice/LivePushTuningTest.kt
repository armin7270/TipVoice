package ir.tipstopnetwork.tipvoice

import ir.tipstopnetwork.tipvoice.engine.LivePushPolicy
import ir.tipstopnetwork.tipvoice.engine.TinyAsrTranscriber
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LivePushTuningTest {
    @Test fun fixedMeasuredPushSizeNeverGrowsAfterSlowPush() {
        // 0.1.33 host benchmark (real pack, 22 s audio): 100 ms pushes had
        // the lowest total native time and spike (6594 ms / 396 ms) vs
        // 50 ms (8485 / 881) and 200 ms (8565 / 1503). The old adaptation
        // grew the batch after a slow push and snowballed the queue.
        assertEquals(1_600, LivePushPolicy.PUSH_SAMPLES)
        assertEquals(LivePushPolicy.PUSH_SAMPLES, TinyAsrTranscriber.FIRST_LIVE_PUSH_SAMPLES)
        assertEquals(LivePushPolicy.PUSH_SAMPLES, TinyAsrTranscriber.MAX_LIVE_PUSH_SAMPLES)
        assertEquals(LivePushPolicy.PUSH_SAMPLES, TinyAsrTranscriber.MAX_DRAIN_SAMPLES)
    }

    @Test fun pendingCapBoundsQueuedChunks() {
        // 0.1.32 phone log queuedPeak=7 behind a 537 ms spike; the 200 ms
        // pending cap bounds the queue at 4 recorder chunks.
        assertEquals(3_200, LivePushPolicy.MAX_PENDING_SAMPLES)
        assertEquals(4, LivePushPolicy.MAX_QUEUED_CHUNKS)
        assertEquals(0, LivePushPolicy.dropSamples(3_200))
        assertEquals(2_800, LivePushPolicy.dropSamples(6_000))
    }

    @Test fun fullPushDrainsImmediatelyPartialWaits() {
        assertEquals(
            LivePushPolicy.Action.DRAIN_NOW,
            LivePushPolicy.decide(pendingSamples = 1_600, drainScheduled = false),
        )
        assertEquals(
            LivePushPolicy.Action.WAIT_FOR_MORE,
            LivePushPolicy.decide(pendingSamples = 800, drainScheduled = false),
        )
        // A drain already running re-checks pending on completion; no
        // second drain queues behind it.
        assertEquals(
            LivePushPolicy.Action.WAIT_FOR_MORE,
            LivePushPolicy.decide(pendingSamples = 3_200, drainScheduled = true),
        )
    }

    @Test fun firstPreviewDrainsAt50msThen100msOptimum() {
        // 0.1.34: before the first preview one 50 ms chunk drains (host
        // bench: first text at same 1300 ms audio); afterwards 100 ms.
        assertEquals(
            LivePushPolicy.Action.DRAIN_NOW,
            LivePushPolicy.decide(800, drainScheduled = false, firstPreviewDone = false),
        )
        assertEquals(
            LivePushPolicy.Action.WAIT_FOR_MORE,
            LivePushPolicy.decide(800, drainScheduled = false, firstPreviewDone = true),
        )
        assertEquals(
            LivePushPolicy.Action.DRAIN_NOW,
            LivePushPolicy.decide(1_600, drainScheduled = false, firstPreviewDone = true),
        )
    }

    @Test fun speechRelativeFirstPreview() {
        // 0.1.33 dictation 2: firstSpeechAt 1290, preview 2298.
        assertEquals(1008L, LivePushPolicy.speechRelativeMs(2298, 1290))
        assertEquals(-1L, LivePushPolicy.speechRelativeMs(2298, -1))
    }

    @Test fun finalBeamUnchanged() {
        assertTrue(TinyAsrTranscriber.FINAL_BEAM == 5)
    }
}

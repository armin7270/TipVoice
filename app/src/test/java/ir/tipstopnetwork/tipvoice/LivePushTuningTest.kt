package ir.tipstopnetwork.tipvoice

import ir.tipstopnetwork.tipvoice.engine.TinyAsrTranscriber
import org.junit.Assert.assertTrue
import org.junit.Test

class LivePushTuningTest {
    @Test fun liveBatchNeverReturnsToSnowballSizes() {
        // 0.1.8 regression: batchMs=600, queuedPeak=18, avgMs=91, first preview 2059 ms.
        assertTrue(TinyAsrTranscriber.FIRST_LIVE_PUSH_SAMPLES <= 800)
        assertTrue(TinyAsrTranscriber.MIN_LIVE_PUSH_SAMPLES <= 1_600)
        assertTrue(TinyAsrTranscriber.MAX_LIVE_PUSH_SAMPLES <= 3_200)
        assertTrue(TinyAsrTranscriber.MAX_DRAIN_SAMPLES <= 3_200)
    }
}

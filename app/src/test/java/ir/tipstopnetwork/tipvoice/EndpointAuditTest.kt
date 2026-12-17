package ir.tipstopnetwork.tipvoice

import ir.tipstopnetwork.tipvoice.audio.EnergyVad
import ir.tipstopnetwork.tipvoice.text.FinalTextChoice
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 0.1.3 audit of Armin's 0.1.2 device log: the wait after the sentence stretched past the
 * configured 1.5 s trailing silence, and the final pass shaved the live tail (62 -> 61 chars).
 */
class EndpointAuditTest {

    private fun chunk(ms: Int, amplitude: Int): ShortArray =
        ShortArray(ms * 16) { amplitude.toShort() }

    private fun feed(detector: EnergyVad.AutoStopDetector, totalMs: Int, amplitude: Int): Boolean {
        var stopped = false
        var fed = 0
        while (fed < totalMs) {
            stopped = detector.processChunk(chunk(20, amplitude))
            fed += 20
        }
        return stopped
    }

    @Test fun oneSecondMidSentencePauseDoesNotEndDictation() {
        // Armin on 0.1.7: "I pause one second and it ends, way too soon."
        val detector = EnergyVad.AutoStopDetector(minSpeechMs = 300) // default 2.3 s endpoint
        assertFalse(feed(detector, 800, 2_500))   // speech
        assertFalse(feed(detector, 1_000, 0))     // 1 s thinking pause: no cut
        assertFalse(feed(detector, 800, 2_500))   // speech resumes, session continues
        assertFalse(feed(detector, 2_200, 0))     // not yet the full silence
        assertTrue(feed(detector, 200, 0))        // full 2.3 s: stop + insert
        assertEquals(2_300L, detector.stats.trailingSilenceActualMs)
    }

    @Test fun quietSentenceTailIsSpeechNotSilence() {
        val detector = EnergyVad.AutoStopDetector(minSpeechMs = 300)
        assertFalse(feed(detector, 800, 2_500))   // speech
        assertFalse(feed(detector, 1_200, 220))   // quiet tail below threshold: still speech
        assertTrue(detector.stats.softTailMs > 0)
        assertFalse(feed(detector, 1_000, 0))     // real silence, but under the endpoint
        assertFalse(feed(detector, 800, 2_500))   // resumes fine
    }

    @Test fun isolatedNoiseBlipsDoNotResetTrailingSilence() {
        val detector = EnergyVad.AutoStopDetector(trailingSilenceMs = 1_500, minSpeechMs = 300)
        assertFalse(feed(detector, 1_000, 2_500))
        // 1.4 s of silence with two isolated 40 ms loud blips inside it.
        assertFalse(feed(detector, 500, 0))
        assertFalse(feed(detector, 40, 2_500))
        assertFalse(feed(detector, 500, 0))
        assertFalse(feed(detector, 40, 2_500))
        assertFalse(feed(detector, 340, 0))
        // Total silence budget so far: 500+40+500+40+340 = 1420 ms; 80 ms more ends it.
        assertFalse(feed(detector, 60, 0))
        assertTrue(feed(detector, 20, 0))
        assertEquals(EnergyVad.EndpointReason.TRAILING_SILENCE, detector.endpointReason)
        assertEquals(2, detector.stats.blipsIgnored)
        // Real wait from last confirmed speech to stop is the configured endpoint, not more.
        assertEquals(1_500L, detector.stats.lastSpeechToStopMs)
        assertEquals(1_500L, detector.stats.trailingSilenceActualMs)
    }

    @Test fun sustainedResumedSpeechResetsTrailingSilence() {
        val detector = EnergyVad.AutoStopDetector(trailingSilenceMs = 1_500, minSpeechMs = 300)
        assertFalse(feed(detector, 1_000, 2_500))
        assertFalse(feed(detector, 1_000, 0))
        // A real resumed word (300 ms sustained) resets the silence run.
        assertFalse(feed(detector, 300, 2_500))
        assertEquals(0L, detector.currentSilenceMs)
        assertFalse(feed(detector, 1_480, 0))
        assertTrue(feed(detector, 20, 0))
        assertEquals(1_500L, detector.stats.lastSpeechToStopMs)
    }

    @Test fun shortMidSentencePauseStillDoesNotCut() {
        val detector = EnergyVad.AutoStopDetector(trailingSilenceMs = 1_500, minSpeechMs = 300)
        assertFalse(feed(detector, 800, 2_500))
        assertFalse(feed(detector, 700, 0))
        assertFalse(feed(detector, 800, 2_500))
        assertEquals(EnergyVad.EndpointReason.NONE, detector.endpointReason)
        assertFalse(feed(detector, 1_480, 0))
        assertTrue(feed(detector, 20, 0))
    }

    @Test fun blipsCountOnlyInFinalTrailingSilence() {
        val detector = EnergyVad.AutoStopDetector(trailingSilenceMs = 1_500, minSpeechMs = 300)
        assertFalse(feed(detector, 1_000, 2_500))
        // Mid-sentence pause with a blip, then real speech resumes.
        assertFalse(feed(detector, 500, 0))
        assertFalse(feed(detector, 40, 2_500))
        assertFalse(feed(detector, 300, 0))
        assertFalse(feed(detector, 600, 2_500))
        assertEquals(1, detector.stats.speechResumes)
        assertEquals(0, detector.stats.blipsIgnored)
        // Final trailing silence with one blip: only that one is reported.
        assertFalse(feed(detector, 700, 0))
        assertFalse(feed(detector, 40, 2_500))
        assertTrue(feed(detector, 760, 0))
        assertEquals(1, detector.stats.blipsIgnored)
        assertEquals(40L, detector.stats.blipMs)
        assertEquals(1_500L, detector.stats.trailingSilenceActualMs)
    }

    @Test fun shortEnergyDipsAreNotSpeechResumes() {
        // 0.1.6 device log: speechResumes=36 in one sentence — every inside-word dip counted.
        val detector = EnergyVad.AutoStopDetector(trailingSilenceMs = 1_500, minSpeechMs = 300)
        assertFalse(feed(detector, 1_000, 2_500))
        repeat(10) {
            assertFalse(feed(detector, 100, 0)) // short dip, inside the hangover
            assertFalse(feed(detector, 200, 2_500))
        }
        assertEquals(0, detector.stats.speechResumes)
        // A real pause longer than the hangover, then speech: exactly one resume.
        assertFalse(feed(detector, 800, 0))
        assertFalse(feed(detector, 600, 2_500))
        assertEquals(1, detector.stats.speechResumes)
        // Endpoint behaviour unchanged.
        assertFalse(feed(detector, 1_480, 0))
        assertTrue(feed(detector, 20, 0))
        assertEquals(1_500L, detector.stats.lastSpeechToStopMs)
    }

    @Test fun finalChoiceKeepsLiveTailWhenFinalShavesIt() {
        // 0.1.2 log shape: live 62 chars, final 61 — the tail must not be dropped.
        val live = "سوفیا، الان دارم با نسخه جدید تایپ می‌کنم. به نظرت مشکل داره؟"
        val final = live.dropLast(1)
        assertEquals(live, FinalTextChoice.choose(final, live))
    }

    @Test fun finalChoicePrefersFinalWhenItDiffers() {
        assertEquals("متن نهایی درست است.", FinalTextChoice.choose("متن نهایی درست است.", "متن زنده اشتباه است؟"))
        assertEquals("سلام دنیا", FinalTextChoice.choose("سلام دنیا", ""))
        assertEquals("سلام دنیا؟", FinalTextChoice.choose("", "سلام دنیا؟"))
        assertEquals("سلام دنیا؟ چطوری؟", FinalTextChoice.choose("سلام", "سلام دنیا؟ چطوری؟"))
    }
}

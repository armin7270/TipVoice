package ir.tipstopnetwork.tipvoice

import ir.tipstopnetwork.tipvoice.audio.EnergyVad
import ir.tipstopnetwork.tipvoice.text.InsertionTarget
import ir.tipstopnetwork.tipvoice.text.TargetCandidate
import ir.tipstopnetwork.tipvoice.text.TargetSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 0.1.2 insertion-target selection: the device log showed `findFocus(FOCUS_INPUT) returned null`
 * at insert time, so the captured field and the window tree must carry the insert, clipboard stays
 * the last resort, and failed text is kept pending instead of lost.
 */
class InsertionTargetTest {

    private fun candidate(
        id: String,
        source: TargetSource,
        packageName: String? = "org.telegram.messenger",
        className: String? = "android.widget.EditText",
        viewId: String? = "org.telegram.messenger:id/chat_input",
        isEditable: Boolean = true,
        isFocused: Boolean = false,
        isSelected: Boolean = false,
        isSensitive: Boolean = false,
        windowType: Int = 1,
        boundsArea: Long = 100_000L,
        capturedAgeMs: Long = 0L,
    ) = TargetCandidate(
        id = id, source = source, packageName = packageName, className = className,
        viewId = viewId, isEditable = isEditable, isFocused = isFocused, isSelected = isSelected,
        isSensitive = isSensitive, windowType = windowType, boundsArea = boundsArea,
        capturedAgeMs = capturedAgeMs
    )

    @Test fun cachedTargetUsedWhenFocusIsNull() {
        val ranked = InsertionTarget.rank(
            listOf(candidate("cached", TargetSource.CACHED, capturedAgeMs = 5_000)),
            ownPackage = "ir.tipstopnetwork.tipvoice"
        )
        assertEquals(listOf("cached"), ranked.map { it.id })
    }

    @Test fun focusBeatsCachedBeatsTree() {
        val ranked = InsertionTarget.rank(
            listOf(
                candidate("tree", TargetSource.TREE, viewId = "id/other"),
                candidate("cached", TargetSource.CACHED, viewId = "id/cached"),
                candidate("focus", TargetSource.FOCUS, isFocused = true, viewId = "id/focus"),
            ),
            ownPackage = "ir.tipstopnetwork.tipvoice"
        )
        assertEquals(listOf("focus", "cached", "tree"), ranked.map { it.id })
    }

    @Test fun sameFieldFoundTwiceAttemptedOnceBestRouteFirst() {
        val ranked = InsertionTarget.rank(
            listOf(
                candidate("tree", TargetSource.TREE),
                candidate("cached", TargetSource.CACHED),
            ),
            ownPackage = "ir.tipstopnetwork.tipvoice"
        )
        assertEquals(listOf("cached"), ranked.map { it.id })
    }

    @Test fun sensitiveOwnAndImeWindowsExcluded() {
        val ranked = InsertionTarget.rank(
            listOf(
                candidate("sensitive", TargetSource.FOCUS, isFocused = true, isSensitive = true),
                candidate(
                    "own", TargetSource.CACHED,
                    packageName = "ir.tipstopnetwork.tipvoice", viewId = "id/own"
                ),
                candidate("ime", TargetSource.TREE, windowType = 2, viewId = "id/ime"),
                candidate("tree", TargetSource.TREE, viewId = "id/chat"),
            ),
            ownPackage = "ir.tipstopnetwork.tipvoice"
        )
        assertEquals(listOf("tree"), ranked.map { it.id })
    }

    @Test fun staleCachedTargetExcluded_freshTreeStillUsed() {
        val ranked = InsertionTarget.rank(
            listOf(
                candidate(
                    "cached", TargetSource.CACHED,
                    capturedAgeMs = InsertionTarget.MAX_CACHED_AGE_MS + 1
                ),
                candidate("tree", TargetSource.TREE, viewId = "id/chat"),
            ),
            ownPackage = "ir.tipstopnetwork.tipvoice"
        )
        assertEquals(listOf("tree"), ranked.map { it.id })
    }

    @Test fun nonEditableKeptOnlyWhenLiveFocused_webField() {
        val ranked = InsertionTarget.rank(
            listOf(
                candidate("tree", TargetSource.TREE, isEditable = false, viewId = "id/web"),
                candidate(
                    "focus", TargetSource.FOCUS,
                    isEditable = false, isFocused = true, viewId = "id/webfocus"
                ),
            ),
            ownPackage = "ir.tipstopnetwork.tipvoice"
        )
        assertEquals(listOf("focus"), ranked.map { it.id })
    }

    @Test fun failedInsertKeepsTextPending_successOrBlankDoesNot() {
        assertTrue(InsertionTarget.shouldKeepPending(inserted = false, text = "سلام دنیا"))
        assertFalse(InsertionTarget.shouldKeepPending(inserted = true, text = "سلام دنیا"))
        assertFalse(InsertionTarget.shouldKeepPending(inserted = false, text = "  "))
    }

    @Test fun pendingAutoRetryIsImmediateThenBacksOff() {
        val delays = InsertionTarget.PENDING_AUTO_RETRY_DELAYS_MS
        assertTrue(delays.first() <= 300L)
        assertTrue(delays.toList() == delays.sorted())
        assertTrue(delays.sum() < 4_000L) // never the ~4 s manual wait of the 0.1.7 log
    }

    /** Silence auto-stop (which auto-inserts) fires at the balanced 1.5 s default endpoint. */
    @Test fun defaultSilenceEndpointAutoStopsAt3000ms_notBefore() {
        assertEquals(3_000, EnergyVad.DEFAULT_TRAILING_SILENCE_MS)
        val detector = EnergyVad.AutoStopDetector(minSpeechMs = 300)
        fun feed(ms: Int, amplitude: Int): Boolean {
            var stopped = false
            var fed = 0
            while (fed < ms) {
                stopped = detector.processChunk(ShortArray(100 * 16) { amplitude.toShort() })
                fed += 100
            }
            return stopped
        }
        assertFalse(feed(600, 2_500))          // speech
        assertFalse(feed(600, 0))              // short mid-sentence pause: no cut
        assertFalse(feed(600, 2_500))          // speech resumes
        assertFalse(feed(1_000, 0))            // 1 s thinking pause: must NOT end dictation
        assertFalse(feed(600, 2_500))          // speech resumes, text kept
        assertFalse(feed(2_900, 0))            // not yet the full endpoint
        assertTrue(feed(100, 0))               // 3.0 s silence: stop + auto-insert
        assertEquals(EnergyVad.EndpointReason.TRAILING_SILENCE, detector.endpointReason)
    }

    @Test fun launcherAndSystemUiCandidatesExcluded() {
        val ranked = InsertionTarget.rank(
            listOf(
                candidate("home", TargetSource.FOCUS, packageName = "com.miui.home", isFocused = true),
                candidate("sysui", TargetSource.TREE, packageName = "com.android.systemui", viewId = "id/sys"),
                candidate("cached", TargetSource.CACHED, capturedAgeMs = 5_000),
            ),
            ownPackage = "ir.tipstopnetwork.tipvoice"
        )
        assertEquals(listOf("cached"), ranked.map { it.id })
    }
}

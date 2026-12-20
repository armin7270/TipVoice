// SPDX-License-Identifier: GPL-3.0-or-later
package ir.tipstopnetwork.tipvoice

import ir.tipstopnetwork.tipvoice.text.PendingInsertPolicy
import ir.tipstopnetwork.tipvoice.text.PendingSkipLogGate
import ir.tipstopnetwork.tipvoice.text.PendingInsertState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PendingInsertTest {

    private val own = "ir.tipstopnetwork.tipvoice"
    private val messages = "com.google.android.apps.messaging"

    private fun state(
        target: String? = messages,
        createdAtMs: Long = 1_000L,
        attempts: Int = 0,
        lastAttemptAtMs: Long = 0L,
    ) = PendingInsertState("متن دیکته", target, createdAtMs, attempts, lastAttemptAtMs)

    private fun decide(
        s: PendingInsertState,
        focused: String? = messages,
        editable: Boolean = true,
        sensitive: Boolean = false,
        now: Long = 60_000L,
        connected: Boolean = true,
    ) = PendingInsertPolicy.decide(s, focused, editable, sensitive, own, now, connected)

    @Test fun focusReturnToTargetPackageRetries() {
        // The 0.1.15 witness: user came back to Messages, nothing retried.
        assertEquals(PendingInsertPolicy.Decision.RETRY, decide(state()))
    }

    @Test fun launcherAndSystemUiNeverReceivePendingText() {
        assertEquals(
            PendingInsertPolicy.Decision.BLOCKED_PACKAGE,
            decide(state(), focused = "com.miui.home"),
        )
        assertEquals(
            PendingInsertPolicy.Decision.BLOCKED_PACKAGE,
            decide(state(), focused = "com.android.systemui"),
        )
        assertEquals(
            PendingInsertPolicy.Decision.BLOCKED_PACKAGE,
            decide(state(), focused = "com.google.android.apps.nexuslauncher"),
        )
        assertTrue(PendingInsertPolicy.isBlockedPackage(own, own))
        assertTrue(PendingInsertPolicy.isBlockedPackage(null, own))
    }

    @Test fun differentAppWaitsForManualConfirmation() {
        assertEquals(
            PendingInsertPolicy.Decision.WAIT_TARGET_PACKAGE,
            decide(state(), focused = "org.telegram.messenger"),
        )
        // Unknown target also waits: never guess an app for the user's text.
        assertEquals(
            PendingInsertPolicy.Decision.WAIT_TARGET_PACKAGE,
            decide(state(target = null)),
        )
    }

    @Test fun sensitiveAndNonEditableWait() {
        assertEquals(
            PendingInsertPolicy.Decision.BLOCKED_SENSITIVE,
            decide(state(), sensitive = true),
        )
        assertEquals(
            PendingInsertPolicy.Decision.WAIT_EDITABLE,
            decide(state(), editable = false),
        )
    }

    @Test fun attemptIntervalCapAndExpiryBoundAutoRetry() {
        assertEquals(
            PendingInsertPolicy.Decision.WAIT_INTERVAL,
            decide(state(attempts = 1, lastAttemptAtMs = 59_500L), now = 60_000L),
        )
        assertEquals(
            PendingInsertPolicy.Decision.EXHAUSTED,
            decide(state(attempts = PendingInsertPolicy.MAX_AUTO_ATTEMPTS)),
        )
        assertEquals(
            PendingInsertPolicy.Decision.EXPIRED,
            decide(state(), now = 1_000L + PendingInsertPolicy.AUTO_WINDOW_MS + 1),
        )
    }

    @Test fun disconnectedServiceWaitsWithoutBlockedPackageOrAttempt() {
        // 0.1.25 witness: focusedPackage=null because the service was dead,
        // and every round logged blocked_package. Now it waits explicitly.
        val s = state().copy(awaitingAccessibilityReconnect = true)
        assertEquals(
            PendingInsertPolicy.Decision.WAIT_ACCESSIBILITY,
            decide(s, focused = null, editable = false, connected = false),
        )
        // Even past the auto window, disconnected waiting never expires.
        assertEquals(
            PendingInsertPolicy.Decision.WAIT_ACCESSIBILITY,
            decide(
                s, focused = null, editable = false, connected = false,
                now = 1_000L + PendingInsertPolicy.AUTO_WINDOW_MS + 60_000L,
            ),
        )
        assertEquals(0, s.autoAttempts)
        assertEquals(PendingInsertState.Status.ACTIVE, s.status)
    }

    @Test fun reconnectRetriesIntoSameTargetEvenAfterLongToggle() {
        val s = state().copy(awaitingAccessibilityReconnect = true)
        assertEquals(
            PendingInsertPolicy.Decision.RETRY,
            decide(s, now = 1_000L + PendingInsertPolicy.AUTO_WINDOW_MS + 60_000L),
        )
        // Safety blocks still win after reconnect.
        assertEquals(
            PendingInsertPolicy.Decision.BLOCKED_PACKAGE,
            decide(s, focused = "com.miui.home"),
        )
        assertEquals(
            PendingInsertPolicy.Decision.BLOCKED_SENSITIVE,
            decide(s, sensitive = true),
        )
        // Unknown target still waits for the manual card tap after reconnect.
        assertEquals(
            PendingInsertPolicy.Decision.WAIT_TARGET_PACKAGE,
            decide(state(target = null).copy(awaitingAccessibilityReconnect = true)),
        )
    }

    @Test fun skipLogGateDedupesConsecutiveSpam() {
        val gate = PendingSkipLogGate()
        assertTrue(gate.shouldLog("immediate:WAIT_ACCESSIBILITY:1:0"))
        assertFalse(gate.shouldLog("immediate:WAIT_ACCESSIBILITY:1:0"))
        assertFalse(gate.shouldLog("immediate:WAIT_ACCESSIBILITY:1:0"))
        assertTrue(gate.shouldLog("a11y-reconnected:WAIT_EDITABLE:1:0"))
        gate.reset()
        assertTrue(gate.shouldLog("a11y-reconnected:WAIT_EDITABLE:1:0"))
    }

    @Test fun stateTransitions() {
        val s = state()
        val failed = PendingInsertPolicy.onAutoAttempt(s, inserted = false, nowMs = 2_000L)
        assertEquals(1, failed.autoAttempts)
        assertEquals(PendingInsertState.Status.ACTIVE, failed.status)
        val done = PendingInsertPolicy.onAutoAttempt(failed, inserted = true, nowMs = 3_000L)
        assertEquals(PendingInsertState.Status.DONE, done.status)
        assertEquals(PendingInsertPolicy.Decision.CLOSED, decide(done))
        val dismissed = PendingInsertPolicy.onDismiss(s)
        assertEquals(PendingInsertState.Status.DISMISSED, dismissed.status)
        assertEquals(PendingInsertPolicy.Decision.CLOSED, decide(dismissed))
        // Manual failure keeps the card; manual success closes it.
        assertEquals(
            PendingInsertState.Status.ACTIVE,
            PendingInsertPolicy.onManualResult(s, inserted = false).status,
        )
        assertEquals(
            PendingInsertState.Status.DONE,
            PendingInsertPolicy.onManualResult(s, inserted = true).status,
        )
    }
}

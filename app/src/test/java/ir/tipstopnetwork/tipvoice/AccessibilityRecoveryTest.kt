// SPDX-License-Identifier: GPL-3.0-or-later
package ir.tipstopnetwork.tipvoice

import ir.tipstopnetwork.tipvoice.service.AccessibilityRecovery
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 0.1.29: Armin's 0.1.28 witness — accessibility enabled in settings but
 * the service not connected, three dictations produced and none inserted.
 * Detection must happen before recording, with a plain repair route.
 */
class AccessibilityRecoveryTest {

    @Test fun witnessStateIsEnabledNotConnected() {
        assertEquals(
            AccessibilityRecovery.Health.ENABLED_NOT_CONNECTED,
            AccessibilityRecovery.health(enabledInSettings = true, serviceConnected = false)
        )
        assertEquals(
            "enabled-not-connected",
            AccessibilityRecovery.logState(AccessibilityRecovery.Health.ENABLED_NOT_CONNECTED)
        )
    }

    @Test fun connectedAndDisabledStates() {
        assertEquals(
            AccessibilityRecovery.Health.CONNECTED,
            AccessibilityRecovery.health(enabledInSettings = true, serviceConnected = true)
        )
        // A live binding wins even if the settings list lags behind.
        assertEquals(
            AccessibilityRecovery.Health.CONNECTED,
            AccessibilityRecovery.health(enabledInSettings = false, serviceConnected = true)
        )
        assertEquals(
            AccessibilityRecovery.Health.DISABLED,
            AccessibilityRecovery.health(enabledInSettings = false, serviceConnected = false)
        )
    }

    @Test fun recordingBlockedUnlessConnected() {
        assertTrue(
            AccessibilityRecovery.shouldBlockRecording(
                AccessibilityRecovery.Health.ENABLED_NOT_CONNECTED
            )
        )
        assertTrue(
            AccessibilityRecovery.shouldBlockRecording(AccessibilityRecovery.Health.DISABLED)
        )
        assertFalse(
            AccessibilityRecovery.shouldBlockRecording(AccessibilityRecovery.Health.CONNECTED)
        )
    }

    @Test fun reconnectEdgeOnlyOnFalseToTrue() {
        assertTrue(AccessibilityRecovery.isReconnect(false, true))
        assertFalse(AccessibilityRecovery.isReconnect(true, true))
        assertFalse(AccessibilityRecovery.isReconnect(true, false))
        assertFalse(AccessibilityRecovery.isReconnect(false, false))
    }

    @Test fun repairStepsArePlainPersianWithToggleStep() {
        val steps = AccessibilityRecovery.repairStepsFa(
            AccessibilityRecovery.Health.ENABLED_NOT_CONNECTED
        )
        assertTrue(steps.contains("روشن است ولی وصل نیست"))
        assertTrue(steps.contains("خاموش و دوباره روشن کن"))
        assertTrue(steps.contains("درستش کن"))
        val disabled = AccessibilityRecovery.repairStepsFa(AccessibilityRecovery.Health.DISABLED)
        assertTrue(disabled.contains("خاموش است"))
        assertEquals("", AccessibilityRecovery.repairStepsFa(AccessibilityRecovery.Health.CONNECTED))
    }

    @Test fun connectGraceIsShortAndBounded() {
        assertTrue(AccessibilityRecovery.CONNECT_GRACE_MS in 500L..3_000L)
        assertTrue(AccessibilityRecovery.CONNECT_POLL_MS in 50L..500L)
    }
}

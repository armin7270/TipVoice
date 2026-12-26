// SPDX-License-Identifier: GPL-3.0-or-later
package ir.tipstopnetwork.tipvoice

import ir.tipstopnetwork.tipvoice.service.AccessibilityRecovery
import ir.tipstopnetwork.tipvoice.service.BubbleVisibility
import ir.tipstopnetwork.tipvoice.service.HealthWatchdogPolicy
import ir.tipstopnetwork.tipvoice.service.KeepAliveIntents
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 0.1.36 hardening: watchdog policy + bubble fallback + Xiaomi detection. */
class AccessibilityHealthTest {

    private val broken = AccessibilityRecovery.Health.ENABLED_NOT_CONNECTED
    private val connected = AccessibilityRecovery.Health.CONNECTED
    private val disabled = AccessibilityRecovery.Health.DISABLED

    @Test
    fun `no notification during grace period`() {
        val now = 1_000_000L
        assertEquals(
            HealthWatchdogPolicy.Action.NONE,
            HealthWatchdogPolicy.decide(broken, now, brokenSinceMs = now - 1_000, lastNotifiedAtMs = 0, notificationShowing = false),
        )
    }

    @Test
    fun `notify once broken beyond grace`() {
        val now = 1_000_000L
        assertEquals(
            HealthWatchdogPolicy.Action.NOTIFY,
            HealthWatchdogPolicy.decide(
                broken, now,
                brokenSinceMs = now - HealthWatchdogPolicy.NOTIFY_GRACE_MS - 1,
                lastNotifiedAtMs = 0,
                notificationShowing = false,
            ),
        )
    }

    @Test
    fun `no spam while still broken`() {
        val now = 10_000_000L
        assertEquals(
            HealthWatchdogPolicy.Action.NONE,
            HealthWatchdogPolicy.decide(
                broken, now,
                brokenSinceMs = now - HealthWatchdogPolicy.NOTIFY_GRACE_MS - 1,
                lastNotifiedAtMs = now - 60_000,
                notificationShowing = true,
            ),
        )
    }

    @Test
    fun `renotify after quiet window`() {
        val now = 100_000_000L
        assertEquals(
            HealthWatchdogPolicy.Action.NOTIFY,
            HealthWatchdogPolicy.decide(
                broken, now,
                brokenSinceMs = now - HealthWatchdogPolicy.RENOTIFY_MS,
                lastNotifiedAtMs = now - HealthWatchdogPolicy.RENOTIFY_MS - 1,
                notificationShowing = false,
            ),
        )
    }

    @Test
    fun `clear notification on reconnect only when showing`() {
        assertEquals(
            HealthWatchdogPolicy.Action.CLEAR,
            HealthWatchdogPolicy.decide(connected, 1L, 0L, 0L, notificationShowing = true),
        )
        assertEquals(
            HealthWatchdogPolicy.Action.NONE,
            HealthWatchdogPolicy.decide(connected, 1L, 0L, 0L, notificationShowing = false),
        )
    }

    @Test
    fun `disabled in settings never notifies`() {
        assertEquals(
            HealthWatchdogPolicy.Action.NONE,
            HealthWatchdogPolicy.decide(disabled, Long.MAX_VALUE / 2, 1L, 0L, notificationShowing = false),
        )
    }

    @Test
    fun `bubble stays visible when accessibility disconnected`() {
        assertTrue(
            BubbleVisibility.shouldShow(
                keyboardVisible = false,
                accessibilityConnected = false,
                autoHide = true,
                sensitiveFocused = false,
                protectSensitive = true,
                isIdle = true,
                editableFocused = false,
            )
        )
    }

    @Test
    fun `xiaomi family detection`() {
        assertTrue(KeepAliveIntents.isXiaomiFamily("Xiaomi"))
        assertTrue(KeepAliveIntents.isXiaomiFamily("Redmi"))
        assertTrue(KeepAliveIntents.isXiaomiFamily("POCO"))
        assertFalse(KeepAliveIntents.isXiaomiFamily("samsung"))
        assertFalse(KeepAliveIntents.isXiaomiFamily(""))
    }
}

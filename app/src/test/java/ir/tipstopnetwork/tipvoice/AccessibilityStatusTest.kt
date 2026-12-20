package ir.tipstopnetwork.tipvoice

import android.content.ComponentName
import android.provider.Settings
import androidx.test.core.app.ApplicationProvider
import ir.tipstopnetwork.tipvoice.service.AccessibilityConnectionPolicy
import ir.tipstopnetwork.tipvoice.service.AccessibilityConnectionState
import ir.tipstopnetwork.tipvoice.service.AccessibilityStatus
import ir.tipstopnetwork.tipvoice.service.TipVoiceAccessibilityService
import ir.tipstopnetwork.tipvoice.ui.checkPermissionStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AccessibilityStatusTest {

    private val context get() = ApplicationProvider.getApplicationContext<android.content.Context>()

    private fun want(): String =
        ComponentName(context, TipVoiceAccessibilityService::class.java).flattenToString()

    private fun setEnabled(raw: String?) {
        Settings.Secure.putString(
            context.contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
            raw
        )
    }

    @Test
    fun disabledWhenSecureListIsEmpty() {
        setEnabled(null)
        assertFalse(AccessibilityStatus.isEnabled(context))
        val status = checkPermissionStatus(context, a11yConnected = false)
        assertFalse(status.accessibilityEnabled)
        assertFalse(status.accessibilityConnected)
        assertEquals(AccessibilityConnectionState.DISABLED, status.accessibilityState)
    }

    @Test
    fun enabledWhenListedInSecureSettings() {
        setEnabled(want())
        assertTrue(AccessibilityStatus.isEnabled(context))
        assertTrue(checkPermissionStatus(context, a11yConnected = false).accessibilityEnabled)
    }

    @Test
    fun enabledButNotConnectedIsNotReady() {
        // 0.1.25 device witness 2026-12-20 23:29 Tehran: setting enabled,
        // service never re-bound after update, header claimed true and
        // dictation recorded then failed to insert.
        setEnabled(want())
        val status = checkPermissionStatus(context, a11yConnected = false)
        assertTrue(status.accessibilityEnabled)
        assertFalse(status.accessibilityConnected)
        assertEquals(
            AccessibilityConnectionState.ENABLED_NOT_CONNECTED,
            status.accessibilityState,
        )
        assertFalse(AccessibilityConnectionPolicy.canStartDictation(status.accessibilityState))
        assertTrue(AccessibilityConnectionPolicy.needsRecovery(status.accessibilityState))
    }

    @Test
    fun connectedIsTheOnlyStateThatMayStartDictation() {
        assertEquals(
            AccessibilityConnectionState.CONNECTED,
            AccessibilityConnectionPolicy.state(enabledInSettings = true, serviceConnected = true),
        )
        assertTrue(
            AccessibilityConnectionPolicy.canStartDictation(AccessibilityConnectionState.CONNECTED)
        )
        assertFalse(
            AccessibilityConnectionPolicy.canStartDictation(AccessibilityConnectionState.DISABLED)
        )
        assertFalse(
            AccessibilityConnectionPolicy.canStartDictation(
                AccessibilityConnectionState.ENABLED_NOT_CONNECTED
            )
        )
    }

    @Test
    fun enabledWhenListedAmongOtherServices() {
        setEnabled("com.example/.Other:" + want() + ":com.example/.Else")
        assertTrue(AccessibilityStatus.isEnabled(context))
    }

    @Test
    fun ignoresUnrelatedServices() {
        setEnabled("com.example/.OtherService")
        assertFalse(AccessibilityStatus.isEnabled(context))
    }

    @Test
    fun connectedFlagIsLiveTruthWhenSystemListLags() {
        setEnabled(null)
        val status = checkPermissionStatus(context, a11yConnected = true)
        assertFalse(status.accessibilityEnabled)
        assertTrue(status.accessibilityConnected)
        assertEquals(AccessibilityConnectionState.CONNECTED, status.accessibilityState)
    }
}

package ir.tipstopnetwork.tipvoice

import android.content.ComponentName
import android.provider.Settings
import androidx.test.core.app.ApplicationProvider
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
        assertFalse(checkPermissionStatus(context, a11yConnected = false).accessibilityGranted)
    }

    @Test
    fun enabledWhenListedInSecureSettings() {
        setEnabled(want())
        assertTrue(AccessibilityStatus.isEnabled(context))
        // 0.1.29 witness: enabled-but-not-connected is NOT granted — the
        // green tick hid three failed inserts. Health names the state.
        val status = checkPermissionStatus(context, a11yConnected = false)
        assertFalse(status.accessibilityGranted)
        assertEquals(
            ir.tipstopnetwork.tipvoice.service.AccessibilityRecovery.Health.ENABLED_NOT_CONNECTED,
            status.accessibilityHealth
        )
        assertTrue(checkPermissionStatus(context, a11yConnected = true).accessibilityGranted)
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
    fun connectedFlagIsOnlyAHintWhenSystemSaysNo() {
        setEnabled(null)
        // If the process flag is already true, still treat as granted (live session).
        assertTrue(checkPermissionStatus(context, a11yConnected = true).accessibilityGranted)
    }
}

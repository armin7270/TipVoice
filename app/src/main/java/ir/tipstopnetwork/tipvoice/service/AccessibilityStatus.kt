package ir.tipstopnetwork.tipvoice.service

import android.accessibilityservice.AccessibilityServiceInfo
import android.content.ComponentName
import android.content.Context
import android.provider.Settings
import android.view.accessibility.AccessibilityManager

/**
 * The three real states of TipVoice text insertion. "Enabled" (the system
 * setting lists TipVoice) is NOT "connected" (Android has actually bound the
 * service in this process and insertion can run). Device witness 0.1.25,
 * 2026-12-20 23:29 Tehran: after the update the setting stayed enabled while
 * the service was never re-bound (`AccessibilityService instance is null`),
 * yet the header said accessibility=true and dictation ran, then failed to
 * insert. Every status surface and the record-start gate must use this
 * distinction; only [CONNECTED] may start dictation.
 */
enum class AccessibilityConnectionState {
    /** Not enabled in system settings at all. */
    DISABLED,
    /** Enabled in settings but Android has not bound the service: insertion is dead until toggled off/on. */
    ENABLED_NOT_CONNECTED,
    /** Service bound in this process: insertion can actually run. */
    CONNECTED,
}

object AccessibilityConnectionPolicy {
    fun state(enabledInSettings: Boolean, serviceConnected: Boolean): AccessibilityConnectionState = when {
        serviceConnected -> AccessibilityConnectionState.CONNECTED
        enabledInSettings -> AccessibilityConnectionState.ENABLED_NOT_CONNECTED
        else -> AccessibilityConnectionState.DISABLED
    }

    /** Dictation may start only when insertion is really connected. */
    fun canStartDictation(state: AccessibilityConnectionState): Boolean =
        state == AccessibilityConnectionState.CONNECTED

    /** True when the user must (re)enable / toggle TipVoice in accessibility settings. */
    fun needsRecovery(state: AccessibilityConnectionState): Boolean =
        state != AccessibilityConnectionState.CONNECTED
}

object AccessibilityStatus {

    /** Full truth: system setting + live bind state of this process. */
    fun state(context: Context): AccessibilityConnectionState =
        AccessibilityConnectionPolicy.state(
            enabledInSettings = isEnabled(context),
            serviceConnected = TipVoiceAccessibilityService.isServiceConnected(),
        )

    fun isEnabled(context: Context): Boolean {
        val want = ComponentName(context, TipVoiceAccessibilityService::class.java)
        if (enabledByManager(context, want)) return true
        return enabledBySecureSettings(context, want)
    }

    private fun enabledByManager(context: Context, want: ComponentName): Boolean {
        val manager = context.getSystemService(Context.ACCESSIBILITY_SERVICE) as? AccessibilityManager
            ?: return false
        val list = runCatching {
            manager.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK)
        }.getOrNull() ?: return false
        return list.any { info ->
            val service = info.resolveInfo?.serviceInfo ?: return@any false
            ComponentName(service.packageName, service.name) == want
        }
    }

    private fun enabledBySecureSettings(context: Context, want: ComponentName): Boolean {
        val raw = Settings.Secure.getString(
            context.contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ) ?: return false
        return raw.split(':').any { token ->
            val name = ComponentName.unflattenFromString(token.trim()) ?: return@any false
            name == want
        }
    }
}

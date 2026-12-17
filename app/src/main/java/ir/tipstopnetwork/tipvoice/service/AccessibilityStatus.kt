package ir.tipstopnetwork.tipvoice.service

import android.accessibilityservice.AccessibilityServiceInfo
import android.content.ComponentName
import android.content.Context
import android.provider.Settings
import android.view.accessibility.AccessibilityManager

/**
 * Whether TipVoice's accessibility service is turned on, according to the system.
 * This is the source of truth for Settings and onboarding: an in-process "connected"
 * flag can lag behind after a process start or a missed bind event.
 */
object AccessibilityStatus {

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

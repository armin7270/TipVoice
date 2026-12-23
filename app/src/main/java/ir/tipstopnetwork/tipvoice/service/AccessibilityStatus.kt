package ir.tipstopnetwork.tipvoice.service

import android.accessibilityservice.AccessibilityServiceInfo
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import android.view.accessibility.AccessibilityManager
import ir.tipstopnetwork.tipvoice.data.LiveLog

/**
 * Whether TipVoice's accessibility service is turned on, according to the system.
 * This is the source of truth for Settings and onboarding: an in-process "connected"
 * flag can lag behind after a process start or a missed bind event.
 */
object AccessibilityStatus {

    /** Current health: connected, enabled-but-not-connected, or disabled. */
    fun health(context: Context): AccessibilityRecovery.Health =
        AccessibilityRecovery.health(
            enabledInSettings = isEnabled(context),
            serviceConnected = TipVoiceAccessibilityService.isConnected.value,
        )

    /**
     * Opens system accessibility settings, straight to TipVoice's own page
     * where the platform supports it (Android 14+ details screen), else the
     * general list. Android never lets the app toggle the service itself;
     * this is the closest one-tap repair route. Returns which route opened.
     */
    @Volatile private var lastOpenAtMs = 0L

    fun openSettings(context: Context): String {
        // 0.1.31: Armin's log opened repair settings twice in 14 s — a second
        // tap while settings is already opening must not stack another intent.
        val now = android.os.SystemClock.elapsedRealtime()
        if (now - lastOpenAtMs < OPEN_DEBOUNCE_MS) {
            LiveLog.add("a11y", "repair settings open debounced")
            return "debounced"
        }
        lastOpenAtMs = now
        val component = ComponentName(context, TipVoiceAccessibilityService::class.java)
        if (Build.VERSION.SDK_INT >= 34) {
            val details = Intent("android.settings.ACCESSIBILITY_DETAILS_SETTINGS").apply {
                putExtra("android.intent.extra.COMPONENT_NAME", component)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (runCatching { context.startActivity(details) }.isSuccess) {
                LiveLog.add("a11y", "repair settings opened route=details")
                return "details"
            }
        }
        // Fragment-args route: lands on TipVoice's own toggle on OEM skins
        // (MIUI) where the details intent is rejected (0.1.30 log: route=list).
        val fragment = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).apply {
            putExtra(":settings:fragment_args_key", component.flattenToString())
            putExtra(":settings:show_fragment_args", android.os.Bundle().apply {
                putString(":settings:fragment_args_key", component.flattenToString())
            })
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        if (runCatching { context.startActivity(fragment) }.isSuccess) {
            LiveLog.add("a11y", "repair settings opened route=fragment")
            return "fragment"
        }
        val list = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val opened = runCatching { context.startActivity(list) }.isSuccess
        LiveLog.add("a11y", "repair settings opened route=${if (opened) "list" else "failed"}")
        return if (opened) "list" else "failed"
    }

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
    private const val OPEN_DEBOUNCE_MS = 3_000L
}

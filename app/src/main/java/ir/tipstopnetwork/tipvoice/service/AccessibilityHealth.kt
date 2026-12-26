// SPDX-License-Identifier: GPL-3.0-or-later
package ir.tipstopnetwork.tipvoice.service

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.app.NotificationCompat
import ir.tipstopnetwork.tipvoice.MainActivity
import ir.tipstopnetwork.tipvoice.R
import ir.tipstopnetwork.tipvoice.data.LiveLog

/**
 * Accessibility health watchdog + persisted history (0.1.36).
 *
 * Witness (Armin, Xiaomi Android 15, 2026-12-27): the accessibility binding
 * drops again and again (MIUI/HyperOS kills the process; settings still show
 * the service enabled, the system does not rebind), and then the bubble
 * never appears on the keyboard because keyboard/focus detection lives in
 * that service. Android forbids an app from enabling or restarting its own
 * accessibility service, so the honest hardening is:
 *  - keep the bubble visible while disconnected (BubbleVisibility rule),
 *  - detect enabled-but-not-connected and tell the user with ONE Persian
 *    notification whose tap opens accessibility settings,
 *  - persist connect/disconnect counts + last health across process death
 *    so the next diagnostic report shows the history, not just this process.
 *
 * Metadata only: counts, states, timestamps. Never user text.
 */
object AccessibilityHealthStore {
    private const val PREFS = "a11y_health"
    private const val KEY_CONNECTS = "connects"
    private const val KEY_DISCONNECTS = "disconnects"
    private const val KEY_LAST_HEALTH = "last_health"
    private const val KEY_LAST_CHANGE_AT = "last_change_at"
    private const val KEY_BROKEN_SINCE = "broken_since"
    private const val KEY_LAST_NOTIFIED_AT = "last_notified_at"
    private const val KEY_BUBBLE_ENABLED = "bubble_enabled_mirror"

    data class Snapshot(
        val connects: Int,
        val disconnects: Int,
        val lastHealth: String,
        val lastChangeAtMs: Long,
        val brokenSinceMs: Long,
        val lastNotifiedAtMs: Long,
        val bubbleEnabledMirror: Boolean,
    )

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun snapshot(context: Context): Snapshot {
        val p = prefs(context)
        return Snapshot(
            connects = p.getInt(KEY_CONNECTS, 0),
            disconnects = p.getInt(KEY_DISCONNECTS, 0),
            lastHealth = p.getString(KEY_LAST_HEALTH, "unknown") ?: "unknown",
            lastChangeAtMs = p.getLong(KEY_LAST_CHANGE_AT, 0L),
            brokenSinceMs = p.getLong(KEY_BROKEN_SINCE, 0L),
            lastNotifiedAtMs = p.getLong(KEY_LAST_NOTIFIED_AT, 0L),
            bubbleEnabledMirror = p.getBoolean(KEY_BUBBLE_ENABLED, false),
        )
    }

    fun recordConnect(context: Context, nowMs: Long = System.currentTimeMillis()) {
        val p = prefs(context)
        p.edit()
            .putInt(KEY_CONNECTS, p.getInt(KEY_CONNECTS, 0) + 1)
            .putString(KEY_LAST_HEALTH, AccessibilityRecovery.logState(AccessibilityRecovery.Health.CONNECTED))
            .putLong(KEY_LAST_CHANGE_AT, nowMs)
            .putLong(KEY_BROKEN_SINCE, 0L)
            .apply()
    }

    fun recordDisconnect(context: Context, nowMs: Long = System.currentTimeMillis()) {
        val p = prefs(context)
        p.edit()
            .putInt(KEY_DISCONNECTS, p.getInt(KEY_DISCONNECTS, 0) + 1)
            .putLong(KEY_LAST_CHANGE_AT, nowMs)
            .apply()
    }

    /**
     * Records an observed health state; returns true when it changed.
     * [AccessibilityRecovery.Health.ENABLED_NOT_CONNECTED] starts the
     * broken-since clock (once); CONNECTED clears it.
     */
    fun recordHealth(
        context: Context,
        health: AccessibilityRecovery.Health,
        nowMs: Long = System.currentTimeMillis(),
    ): Boolean {
        val p = prefs(context)
        val state = AccessibilityRecovery.logState(health)
        val previous = p.getString(KEY_LAST_HEALTH, "unknown")
        val edit = p.edit()
        if (health == AccessibilityRecovery.Health.ENABLED_NOT_CONNECTED &&
            p.getLong(KEY_BROKEN_SINCE, 0L) == 0L
        ) {
            edit.putLong(KEY_BROKEN_SINCE, nowMs)
        }
        if (health == AccessibilityRecovery.Health.CONNECTED) {
            edit.putLong(KEY_BROKEN_SINCE, 0L)
        }
        if (previous != state) {
            edit.putString(KEY_LAST_HEALTH, state).putLong(KEY_LAST_CHANGE_AT, nowMs)
        }
        edit.apply()
        return previous != state
    }

    fun recordNotified(context: Context, nowMs: Long = System.currentTimeMillis()) {
        prefs(context).edit().putLong(KEY_LAST_NOTIFIED_AT, nowMs).apply()
    }

    /** Mirror so boot/task-removed paths can decide without DataStore. */
    fun setBubbleEnabledMirror(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_BUBBLE_ENABLED, enabled).apply()
    }
}

/** Pure watchdog decisions, unit-tested without Android. */
object HealthWatchdogPolicy {
    /** Broken this long before we bother the user (bind may still land). */
    const val NOTIFY_GRACE_MS = 90_000L

    /** At most one repair notification per this window while still broken. */
    const val RENOTIFY_MS = 6L * 60 * 60 * 1000

    enum class Action { NONE, NOTIFY, CLEAR }

    fun decide(
        health: AccessibilityRecovery.Health,
        nowMs: Long,
        brokenSinceMs: Long,
        lastNotifiedAtMs: Long,
        notificationShowing: Boolean,
    ): Action = when (health) {
        AccessibilityRecovery.Health.CONNECTED ->
            if (notificationShowing) Action.CLEAR else Action.NONE
        // Disabled in settings is a user choice; the in-app card covers it.
        AccessibilityRecovery.Health.DISABLED -> Action.NONE
        AccessibilityRecovery.Health.ENABLED_NOT_CONNECTED -> {
            val brokenLongEnough = brokenSinceMs > 0L && nowMs - brokenSinceMs >= NOTIFY_GRACE_MS
            val quietLongEnough = lastNotifiedAtMs == 0L || nowMs - lastNotifiedAtMs >= RENOTIFY_MS
            if (brokenLongEnough && quietLongEnough) Action.NOTIFY else Action.NONE
        }
    }
}

/** One Persian repair notification; tap opens accessibility settings. */
object AccessibilityHealthNotifier {
    const val CHANNEL_ID = "tipvoice_health"
    const val NOTIFICATION_ID = 1002
    const val ACTION_OPEN_A11Y_SETTINGS = "ir.tipstopnetwork.tipvoice.action.OPEN_A11Y_SETTINGS"
    const val ACTION_START_BUBBLE = "ir.tipstopnetwork.tipvoice.action.START_BUBBLE_FROM_NOTIFICATION"
    const val START_NOTIFICATION_ID = 1003

    @Volatile var showing: Boolean = false
        private set

    private fun manager(context: Context): NotificationManager? =
        context.getSystemService(NotificationManager::class.java)

    private fun ensureChannel(context: Context) {
        val manager = manager(context) ?: return
        if (manager.getNotificationChannel(CHANNEL_ID) != null) return
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID,
                "سلامت TipVoice",
                NotificationManager.IMPORTANCE_DEFAULT,
            ).apply {
                description = "هشدار وقتی درج متن TipVoice قطع شده است"
                setShowBadge(false)
            }
        )
    }

    fun notifyBroken(context: Context) {
        ensureChannel(context)
        val tap = PendingIntent.getBroadcast(
            context,
            10,
            Intent(context, HealthActionReceiver::class.java).setAction(ACTION_OPEN_A11Y_SETTINGS),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_mic)
            .setContentTitle("درج متن TipVoice قطع شده")
            .setContentText("دسترسی‌پذیری روشن است ولی وصل نیست؛ بزن و «درج متن TipVoice» را یک بار خاموش و روشن کن.")
            .setStyle(
                NotificationCompat.BigTextStyle().bigText(
                    "دسترسی‌پذیری TipVoice روشن است ولی وصل نیست؛ برای همین حباب روی کیبورد نمی‌آید و متن درج نمی‌شود. " +
                        "روی این اعلان بزن و «درج متن TipVoice» را یک بار خاموش و دوباره روشن کن."
                )
            )
            .setContentIntent(tap)
            .setAutoCancel(true)
            .build()
        runCatching { manager(context)?.notify(NOTIFICATION_ID, notification) }
            .onSuccess {
                showing = true
                AccessibilityHealthStore.recordNotified(context)
                LiveLog.add("a11y", "health notification posted")
            }
            .onFailure { LiveLog.add("a11y", "health notification failed ${it.javaClass.simpleName}") }
    }

    fun clear(context: Context) {
        if (!showing) return
        runCatching { manager(context)?.cancel(NOTIFICATION_ID) }
        showing = false
        LiveLog.add("a11y", "health notification cleared (reconnected)")
    }

    /** FGS start was blocked from boot/background: one tap starts the bubble. */
    fun notifyTapToStartBubble(context: Context, reason: String) {
        ensureChannel(context)
        val tap = PendingIntent.getActivity(
            context,
            11,
            Intent(context, MainActivity::class.java)
                .setAction(ACTION_START_BUBBLE)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_mic)
            .setContentTitle("حباب TipVoice آماده است")
            .setContentText("برای شروع حباب دیکته روی این اعلان بزن.")
            .setContentIntent(tap)
            .setAutoCancel(true)
            .build()
        runCatching { manager(context)?.notify(START_NOTIFICATION_ID, notification) }
            .onSuccess { LiveLog.add("bubble", "tap-to-start notification posted ($reason)") }
    }

    fun clearTapToStart(context: Context) {
        runCatching { manager(context)?.cancel(START_NOTIFICATION_ID) }
    }
}

/**
 * One watchdog tick: observe health, persist transitions, notify/clear.
 * Called from the bubble service loop and the boot receiver.
 */
object AccessibilityHealthWatchdog {
    fun tick(context: Context, source: String): AccessibilityRecovery.Health {
        val health = AccessibilityStatus.health(context)
        val changed = AccessibilityHealthStore.recordHealth(context, health)
        if (changed) {
            LiveLog.add("a11y", "health=${AccessibilityRecovery.logState(health)} source=$source")
        }
        val snap = AccessibilityHealthStore.snapshot(context)
        when (
            HealthWatchdogPolicy.decide(
                health = health,
                nowMs = System.currentTimeMillis(),
                brokenSinceMs = snap.brokenSinceMs,
                lastNotifiedAtMs = snap.lastNotifiedAtMs,
                notificationShowing = AccessibilityHealthNotifier.showing,
            )
        ) {
            HealthWatchdogPolicy.Action.NOTIFY -> AccessibilityHealthNotifier.notifyBroken(context)
            HealthWatchdogPolicy.Action.CLEAR -> AccessibilityHealthNotifier.clear(context)
            HealthWatchdogPolicy.Action.NONE -> Unit
        }
        return health
    }
}

/** Deep links for the Xiaomi/HyperOS keep-alive guidance card. */
object KeepAliveIntents {
    fun isXiaomiFamily(manufacturer: String = Build.MANUFACTURER ?: ""): Boolean =
        manufacturer.lowercase() in setOf("xiaomi", "redmi", "poco")

    /** MIUI autostart list; null when the component is absent. */
    fun autostartIntent(context: Context): Intent? {
        val candidates = listOf(
            ComponentName(
                "com.miui.securitycenter",
                "com.miui.permcenter.autostart.AutoStartManagementActivity",
            ),
            ComponentName(
                "com.miui.securitycenter",
                "com.miui.permcenter.permissions.PermissionsEditorActivity",
            ),
        )
        for (component in candidates) {
            val intent = Intent().setComponent(component)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (context.packageManager.resolveActivity(intent, 0) != null) return intent
        }
        return null
    }

    fun appSettingsIntent(context: Context): Intent =
        Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.fromParts("package", context.packageName, null),
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    /** Opens autostart when present, else this app's system settings page. */
    fun openAutostartOrAppSettings(context: Context): String {
        val autostart = autostartIntent(context)
        if (autostart != null && runCatching { context.startActivity(autostart) }.isSuccess) {
            return "autostart"
        }
        runCatching { context.startActivity(appSettingsIntent(context)) }
        return "app-settings"
    }

    fun openBatterySettings(context: Context): String {
        val list = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (runCatching { context.startActivity(list) }.isSuccess) return "battery-list"
        runCatching { context.startActivity(appSettingsIntent(context)) }
        return "app-settings"
    }
}

// SPDX-License-Identifier: GPL-3.0-or-later
package ir.tipstopnetwork.tipvoice.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import ir.tipstopnetwork.tipvoice.data.LiveLog

/**
 * After reboot or an app update (0.1.36): if the bubble was on, bring it
 * back; always run one accessibility-health tick so an enabled-but-not-
 * connected service is noticed (and, after the grace, notified) instead of
 * silently never showing the bubble.
 *
 * Android 12+ blocks most foreground-service starts from the background,
 * and a microphone FGS has extra while-in-use limits; when the start is
 * refused we post a tap-to-start notification instead of crashing.
 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action != Intent.ACTION_BOOT_COMPLETED &&
            action != Intent.ACTION_MY_PACKAGE_REPLACED &&
            action != ACTION_QUICKBOOT_POWERON
        ) return
        LiveLog.add("bubble", "boot receiver action=$action")
        AccessibilityHealthWatchdog.tick(context, source = "boot")
        val bubbleOn = AccessibilityHealthStore.snapshot(context).bubbleEnabledMirror
        if (!bubbleOn) {
            LiveLog.add("bubble", "boot: bubble was off, not starting")
            return
        }
        val started = FloatingBubbleService.startIfReady(context, "boot")
        if (!started && !FloatingBubbleService.isRunning.value) {
            AccessibilityHealthNotifier.notifyTapToStartBubble(context, "boot")
        }
    }

    companion object {
        const val ACTION_QUICKBOOT_POWERON = "android.intent.action.QUICKBOOT_POWERON"
    }
}

/** Tap target of the repair notification: open accessibility settings. */
class HealthActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action == AccessibilityHealthNotifier.ACTION_OPEN_A11Y_SETTINGS) {
            AccessibilityStatus.openSettings(context)
        }
    }
}

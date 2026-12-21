// SPDX-License-Identifier: GPL-3.0-or-later
package ir.tipstopnetwork.tipvoice.service

/**
 * Accessibility health + recovery decisions (0.1.29).
 *
 * Device witness (Armin, 2026-12-21 17:54, 0.1.28): the system still listed
 * TipVoice accessibility as enabled, but the service was not connected
 * (`accessibilityEnabled=true accessibilityServiceConnected=false`,
 * `AccessibilityService instance is null`). Three whole-decode takes then
 * failed to insert and sat pending with no target package. Nothing warned
 * him before recording, and onboarding/settings even reported the
 * permission as granted from the enabled list alone.
 *
 * Android does not let an app enable or restart its own accessibility
 * service — only the user can toggle it in system settings (MIUI in
 * particular drops the binding after process death / app updates and does
 * not always rebind). So the honest fix is detection + guidance:
 * catch enabled-but-not-connected BEFORE recording, show a plain Persian
 * repair card with a direct button into accessibility settings, and when
 * the service reconnects, close the card and retry pending text under the
 * existing guards.
 *
 * Pure logic, metadata only — no user text anywhere here.
 */
object AccessibilityRecovery {

    enum class Health {
        /** Service bound and answering: dictation can insert. */
        CONNECTED,

        /** Turned on in system settings but not bound (the witness state). */
        ENABLED_NOT_CONNECTED,

        /** Turned off in system settings. */
        DISABLED,
    }

    fun health(enabledInSettings: Boolean, serviceConnected: Boolean): Health = when {
        serviceConnected -> Health.CONNECTED
        enabledInSettings -> Health.ENABLED_NOT_CONNECTED
        else -> Health.DISABLED
    }

    /** Recording must not start unless insertion can actually happen. */
    fun shouldBlockRecording(health: Health): Boolean = health != Health.CONNECTED

    /**
     * A just-started process may briefly see enabled-but-not-connected while
     * the system is still binding; wait this long for a connect before
     * showing the repair card, so a healthy start never flashes a warning.
     */
    const val CONNECT_GRACE_MS = 1_500L

    /** Poll cadence while waiting out [CONNECT_GRACE_MS]. */
    const val CONNECT_POLL_MS = 150L

    /** True on a false→true connect edge (service came back). */
    fun isReconnect(previousConnected: Boolean, connected: Boolean): Boolean =
        !previousConnected && connected

    /** Short machine-readable state for logs/diagnostics (no user text). */
    fun logState(health: Health): String = when (health) {
        Health.CONNECTED -> "connected"
        Health.ENABLED_NOT_CONNECTED -> "enabled-not-connected"
        Health.DISABLED -> "disabled"
    }

    /** Plain Persian repair steps shown on the bubble card / in settings. */
    fun repairStepsFa(health: Health): String = when (health) {
        Health.ENABLED_NOT_CONNECTED ->
            "دسترسی‌پذیری TipVoice روشن است ولی وصل نیست؛ برای همین متن درج نمی‌شود.\n" +
                "۱. روی «درستش کن» بزن.\n" +
                "۲. «درج متن TipVoice» را یک بار خاموش و دوباره روشن کن.\n" +
                "۳. برگرد همین‌جا؛ خودم تشخیص می‌دهم و ادامه می‌دهم."
        Health.DISABLED ->
            "دسترسی‌پذیری TipVoice خاموش است؛ بدون آن متن درج نمی‌شود.\n" +
                "۱. روی «درستش کن» بزن.\n" +
                "۲. «درج متن TipVoice» را روشن کن.\n" +
                "۳. برگرد همین‌جا؛ خودم تشخیص می‌دهم و ادامه می‌دهم."
        Health.CONNECTED -> ""
    }
}

// SPDX-License-Identifier: GPL-3.0-or-later
package ir.tipstopnetwork.tipvoice.text

/**
 * Pending-insert state machine (0.1.17). Device witness (0.1.15, 2026-12-19
 * 14:26 Tehran): a 16 s automatic take took ~5 s to process, the keyboard
 * closed meanwhile, focus moved to the MIUI launcher, every insert round
 * failed, the text went to the clipboard + pending card — and when the user
 * returned to Google Messages nothing retried automatically. The card just
 * waited for a manual tap.
 *
 * Now the pending text is a real state: it stays until a successful insert
 * or the user's explicit dismiss, and it auto-retries when focus/keyboard
 * returns to the SAME package the dictation started in (never into a
 * launcher, system UI, a sensitive field, or a different app the user did
 * not dictate into — a different app needs the card's manual «درج دوباره»
 * tap, which is the user's confirmation). Auto-retry is bounded in time
 * and attempts so a permanently broken field cannot loop forever; after
 * the auto window the card still stays for manual retry/copy.
 *
 * Pure logic, metadata only — the text itself never enters a log.
 */
data class PendingInsertState(
    val text: String,
    /** Package the dictation started in; null when it could not be captured. */
    val targetPackage: String?,
    val createdAtMs: Long,
    val autoAttempts: Int = 0,
    val lastAutoAttemptAtMs: Long = 0L,
    val status: Status = Status.ACTIVE,
) {
    enum class Status { ACTIVE, DONE, DISMISSED }
}

object PendingInsertPolicy {

    /** Auto-retry window after the failed insert; the card outlives it. */
    const val AUTO_WINDOW_MS = 5 * 60_000L

    /** Hard cap on automatic attempts (immediate rounds + focus returns). */
    const val MAX_AUTO_ATTEMPTS = 10

    /** Focus events fire in bursts; never auto-attempt more often than this. */
    const val MIN_AUTO_INTERVAL_MS = 800L

    enum class Decision {
        RETRY,
        /** Focus is in a launcher / system UI / our own window: never insert there. */
        BLOCKED_PACKAGE,
        /** Sensitive field focused: never insert there. */
        BLOCKED_SENSITIVE,
        /** A different app than the dictation target: manual card tap only. */
        WAIT_TARGET_PACKAGE,
        /** No editable field focused yet. */
        WAIT_EDITABLE,
        /** Too soon after the previous automatic attempt. */
        WAIT_INTERVAL,
        /** Auto window passed; card remains for manual retry. */
        EXPIRED,
        /** Attempt cap reached; card remains for manual retry. */
        EXHAUSTED,
        /** Accessibility service not connected: wait for reconnect, never loop. */
        WAIT_ACCESSIBILITY,
        /** Already inserted or dismissed by the user. */
        CLOSED,
    }

    /** Packages dictated text must never be auto-inserted into. */
    fun isBlockedPackage(packageName: String?, ownPackage: String): Boolean {
        if (packageName.isNullOrBlank()) return true
        if (packageName == ownPackage) return true
        if (packageName == "com.android.systemui") return true
        if (packageName.endsWith(".home") && packageName.contains("miui")) return true
        if (packageName.contains("launcher", ignoreCase = true)) return true
        if (packageName == "com.google.android.apps.nexuslauncher") return true
        if (packageName == "com.sec.android.app.launcher") return true
        if (packageName == "com.huawei.android.launcher") return true
        if (packageName == "com.oppo.launcher" || packageName == "com.oneplus.launcher") return true
        return false
    }

    fun decide(
        state: PendingInsertState,
        focusedPackage: String?,
        editableFocused: Boolean,
        sensitiveFocused: Boolean,
        ownPackage: String,
        nowMs: Long,
        accessibilityConnected: Boolean = true,
    ): Decision {
        if (state.status != PendingInsertState.Status.ACTIVE || state.text.isBlank()) {
            return Decision.CLOSED
        }
        // 0.1.29 witness: enabled-but-not-connected left pending text
        // looping on blocked_package with a null target. Name the real
        // blocker so the card can show the repair route instead.
        if (!accessibilityConnected) return Decision.WAIT_ACCESSIBILITY
        if (nowMs - state.createdAtMs > AUTO_WINDOW_MS) return Decision.EXPIRED
        if (state.autoAttempts >= MAX_AUTO_ATTEMPTS) return Decision.EXHAUSTED
        if (sensitiveFocused) return Decision.BLOCKED_SENSITIVE
        if (isBlockedPackage(focusedPackage, ownPackage)) return Decision.BLOCKED_PACKAGE
        // Same-package rule: auto-insert only where the dictation started.
        // Unknown target (capture failed) also waits for the manual tap —
        // guessing an app for the user's text is worse than waiting.
        if (state.targetPackage == null || focusedPackage != state.targetPackage) {
            return Decision.WAIT_TARGET_PACKAGE
        }
        if (!editableFocused) return Decision.WAIT_EDITABLE
        if (state.lastAutoAttemptAtMs > 0 &&
            nowMs - state.lastAutoAttemptAtMs < MIN_AUTO_INTERVAL_MS
        ) {
            return Decision.WAIT_INTERVAL
        }
        return Decision.RETRY
    }

    /** Records one automatic attempt; success closes the state. */
    fun onAutoAttempt(state: PendingInsertState, inserted: Boolean, nowMs: Long): PendingInsertState =
        state.copy(
            autoAttempts = state.autoAttempts + 1,
            lastAutoAttemptAtMs = nowMs,
            status = if (inserted) PendingInsertState.Status.DONE else state.status,
        )

    fun onManualResult(state: PendingInsertState, inserted: Boolean): PendingInsertState =
        if (inserted) state.copy(status = PendingInsertState.Status.DONE) else state

    fun onDismiss(state: PendingInsertState): PendingInsertState =
        state.copy(status = PendingInsertState.Status.DISMISSED)
}

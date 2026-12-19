package ir.tipstopnetwork.tipvoice.text

/**
 * Which editable field dictated text should go into, decided from metadata only.
 *
 * Device log (0.1.1): live preview and silence auto-stop worked, but every insert failed with
 * `findFocus(FOCUS_INPUT) returned null` — by the time the final pass finished, Android no longer
 * reported an input-focused node (the IME window / overlay shuffle drops it on some devices).
 * So the target is captured while the keyboard is up and before recording starts, and insertion
 * tries, in order: the currently focused node, the captured node, then an editable node found in
 * the active window tree. Clipboard is only the last resort, and if even that cannot insert, the
 * text stays on a pending card instead of being lost.
 *
 * Descriptors carry no field text: package/class/view-id/flags/bounds only.
 */
enum class TargetSource { FOCUS, CACHED, TREE }

data class TargetCandidate(
    val id: String,
    val source: TargetSource,
    val packageName: String?,
    val className: String?,
    val viewId: String?,
    val isEditable: Boolean,
    val isFocused: Boolean,
    val isSelected: Boolean,
    val isSensitive: Boolean,
    /** AccessibilityWindowInfo type: 1 = application, 2 = input method, 3 = system. */
    val windowType: Int,
    val boundsArea: Long = 0L,
    val boundsLeft: Int = 0,
    val boundsTop: Int = 0,
    /** Age of a CACHED capture; ignored for live FOCUS/TREE candidates. */
    val capturedAgeMs: Long = 0L,
)

object InsertionTarget {

    /** A captured field older than this is not trusted as an insertion target. */
    const val MAX_CACHED_AGE_MS = 180_000L

    /** At most this many distinct fields are attempted before the clipboard fallback. */
    const val MAX_ATTEMPTS = 3

    private const val WINDOW_TYPE_APPLICATION = 1

    fun score(candidate: TargetCandidate): Int {
        var score = when (candidate.source) {
            TargetSource.FOCUS -> 300
            TargetSource.CACHED -> 200
            TargetSource.TREE -> 100
        }
        if (candidate.isFocused) score += 50
        if (candidate.isSelected) score += 20
        if (candidate.isEditable) score += 30
        if (candidate.windowType == WINDOW_TYPE_APPLICATION) score += 10
        // A fresher capture beats an older one; a huge field (chat composer) beats a tiny one.
        if (candidate.source == TargetSource.CACHED) {
            score -= (candidate.capturedAgeMs / 10_000L).toInt().coerceAtMost(30)
        }
        if (candidate.boundsArea > 0) score += 5
        return score
    }

    /**
     * Ranked, de-duplicated insertion attempts. Sensitive fields, TipVoice's own windows, IME/system
     * windows and stale captures are excluded; a non-editable node is kept only when it is the live
     * focused node (web contenteditable boxes often are not marked editable).
     */
    fun rank(candidates: List<TargetCandidate>, ownPackage: String): List<TargetCandidate> {
        val eligible = candidates.filter { c ->
            !c.isSensitive &&
                c.packageName != ownPackage &&
                // Launcher / system-UI fields are never dictation targets
                // (0.1.15 witness: insert rounds burned on com.miui.home).
                !PendingInsertPolicy.isBlockedPackage(c.packageName, ownPackage) &&
                c.windowType == WINDOW_TYPE_APPLICATION &&
                (c.isEditable || (c.source == TargetSource.FOCUS && c.isFocused)) &&
                (c.source != TargetSource.CACHED || c.capturedAgeMs <= MAX_CACHED_AGE_MS)
        }
        val seen = HashSet<String>()
        return eligible
            .sortedByDescending(::score)
            .filter { c ->
                // Same physical field found via several routes is attempted once, best route first.
                val key = listOf(
                    c.packageName, c.className, c.viewId,
                    c.boundsArea.toString(), c.boundsLeft.toString(), c.boundsTop.toString()
                )
                    .joinToString("|")
                seen.add(key)
            }
            .take(MAX_ATTEMPTS)
    }

    /**
     * Immediate automatic pending-retry delays (ms) after a failed insert. The 0.1.7 log
     * waited ~4 s for a manual retry while the keyboard reopened; the field usually comes
     * back within a few hundred ms once focus settles, so retry fast, then back off.
     */
    val PENDING_AUTO_RETRY_DELAYS_MS = longArrayOf(300L, 900L, 2_000L)

    /** True when a failed insert must keep the text on the pending card instead of dropping it. */
    fun shouldKeepPending(inserted: Boolean, text: String): Boolean =
        !inserted && text.isNotBlank()
}

package ir.tipstopnetwork.tipvoice.service

import android.accessibilityservice.AccessibilityService
import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import ir.tipstopnetwork.tipvoice.data.FocusedNodeDebugInfo
import ir.tipstopnetwork.tipvoice.data.LiveLog
import ir.tipstopnetwork.tipvoice.text.InsertionFallback
import ir.tipstopnetwork.tipvoice.text.InsertionStep
import ir.tipstopnetwork.tipvoice.text.InsertionStrategy
import ir.tipstopnetwork.tipvoice.text.InsertionTarget
import ir.tipstopnetwork.tipvoice.text.SensitiveFieldPolicy
import ir.tipstopnetwork.tipvoice.text.TargetCandidate
import ir.tipstopnetwork.tipvoice.text.TargetSource
import ir.tipstopnetwork.tipvoice.text.TextInsertionLogic
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class InsertionOutcome(
    val inserted: Boolean,
    val copiedToClipboard: Boolean,
    val failureReason: String? = null,
    val nodeInfo: FocusedNodeDebugInfo? = null
)

private data class SavedTextClip(
    val label: CharSequence,
    val text: CharSequence
)

/**
 * Text insertion only (plus reading the current selection for commands). Never reads, stores or
 * sends other screen content: target capture and tree search look at field metadata
 * (package/class/view-id/flags/bounds), and field text is read only on the node being inserted into,
 * to compute the new text and verify the insert.
 *
 * 0.1.2: the insertion target is captured while the keyboard is up / before recording, because on
 * the device log `findFocus(FOCUS_INPUT)` returned null by insert time and every insert failed.
 * Insertion now tries the focused node, then the captured node, then an editable node from the
 * active window tree; clipboard is the last resort and is logged as such.
 */
class TipVoiceAccessibilityService : AccessibilityService() {

    // Recreated on connect if a previous destroy cancelled it: a rebind of
    // this instance must never launch into a dead scope (0.1.29).
    private var serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val keyboardDebounce = KeyboardVisibilityDebounce()
    private var applyKeyboardRunnable: Runnable? = null
    private var keyboardWatchdog: Runnable? = null
    private var lastImeSummary: String = "none"
    private val focusGrace = EditableFocusGrace()
    private var focusRecheck: Runnable? = null

    // Last known editable target (metadata + node handle only, never its text).
    @Volatile private var cachedNode: AccessibilityNodeInfo? = null
    @Volatile private var cachedAtMs: Long = 0L

    // Target pinned at record-start: held until insertion completes, even if focus and
    // window events churn during dictation (0.1.7 log 01:17:02: focus=null, cached
    // refresh=false, tree empty -> insert failed and the clipboard was overwritten).
    @Volatile private var pinnedNode: AccessibilityNodeInfo? = null
    @Volatile private var pinnedAtMs: Long = 0L

    // Clipboard taken over by the last-resort fallback, restored after a later successful insert.
    private var clipboardBackup: SavedTextClip? = null
    private var clipboardFallbackText: String? = null

    override fun onCreate() {
        super.onCreate()
        LiveLog.add(
            "a11y",
            "service created enabled=${AccessibilityStatus.isEnabled(this)} connects=$connectCount"
        )
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        if (!serviceScope.isActive) {
            serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        }
        val reconnect = connectCount > 0
        connectCount++
        AccessibilityHealthStore.recordConnect(this)
        AccessibilityHealthNotifier.clear(this)
        instance = this
        _isConnected.value = true
        LiveLog.add(
            "a11y",
            "accessibility connected connects=$connectCount reconnect=$reconnect " +
                "enabled=${AccessibilityStatus.isEnabled(this)}"
        )
        // Bubble auto-start as soon as insertion is enabled (if user has not turned it off).
        serviceScope.launch {
            val settings = (application as ir.tipstopnetwork.tipvoice.TipVoiceApp)
                .settingsRepository.getSettings()
            if (settings.bubbleEnabled) {
                FloatingBubbleService.startIfReady(this@TipVoiceAccessibilityService, "a11y-connected")
            } else {
                LiveLog.add("bubble", "auto-start skipped (a11y-connected): bubble turned off")
            }
        }
        updateSensitiveFocusedState()
        scheduleKeyboardUpdate()
        startKeyboardWatchdog()
    }

    /**
     * The IME close animation does not always deliver a final windows-changed event once the
     * window is actually gone, which left keyboardVisible stuck true (bubble never collected)
     * on the 0.1.4 device log. While the keyboard is believed visible — or a change is pending
     * — re-observe on a slow tick so a close is always noticed. Reading the window list is
     * cheap and this only runs while the keyboard is up.
     */
    private fun startKeyboardWatchdog() {
        stopKeyboardWatchdog()
        val tick = object : Runnable {
            override fun run() {
                if (_isKeyboardVisible.value || keyboardDebounce.hasPending) {
                    scheduleKeyboardUpdate()
                    updateSensitiveFocusedState()
                }
                mainHandler.postDelayed(this, KEYBOARD_WATCHDOG_MS)
            }
        }
        keyboardWatchdog = tick
        mainHandler.postDelayed(tick, KEYBOARD_WATCHDOG_MS)
    }

    private fun stopKeyboardWatchdog() {
        keyboardWatchdog?.let { mainHandler.removeCallbacks(it) }
        keyboardWatchdog = null
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        // A crash here can make the system drop the binding and (on MIUI)
        // not rebind until the user toggles the service — the exact
        // enabled-but-not-connected state from the 0.1.28 witness. Never
        // let a stale node/window throw out of the event callback.
        runCatching { handleAccessibilityEvent(event) }
            .onFailure {
                LiveLog.add("a11y", "event handler failed type=${event.eventType} error=${it.javaClass.simpleName}")
            }
    }

    private fun handleAccessibilityEvent(event: AccessibilityEvent) {
        when (event.eventType) {
            AccessibilityEvent.TYPE_WINDOWS_CHANGED,
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED -> {
                updateSensitiveFocusedState()
                scheduleKeyboardUpdate()
            }
            AccessibilityEvent.TYPE_VIEW_FOCUSED,
            AccessibilityEvent.TYPE_VIEW_CLICKED,
            AccessibilityEvent.TYPE_VIEW_TEXT_SELECTION_CHANGED -> {
                // Remember the field the user is typing in while focus is still reported.
                runCatching { event.source }.getOrNull()?.let { cacheTarget(it, "event") }
                updateSensitiveFocusedState()
            }
        }
    }

    override fun onInterrupt() {
        LiveLog.add("a11y", "accessibility interrupt connects=$connectCount")
    }

    override fun onUnbind(intent: Intent?): Boolean {
        stopKeyboardWatchdog()
        clearKeyboardCallbacks()
        focusRecheck?.let { mainHandler.removeCallbacks(it) }
        focusRecheck = null
        focusGrace.reset()
        cachedNode = null
        pinnedNode = null
        if (instance === this) instance = null
        _isConnected.value = false
        _isKeyboardVisible.value = false
        _isSensitiveFocused.value = false
        _isEditableFocused.value = false
        _focusedPackage.value = null
        disconnectCount++
        AccessibilityHealthStore.recordDisconnect(this)
        LiveLog.add(
            "a11y",
            "accessibility unbind disconnects=$disconnectCount " +
                "enabled=${AccessibilityStatus.isEnabled(this)}"
        )
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        stopKeyboardWatchdog()
        clearKeyboardCallbacks()
        focusRecheck?.let { mainHandler.removeCallbacks(it) }
        focusRecheck = null
        focusGrace.reset()
        cachedNode = null
        pinnedNode = null
        if (instance === this) instance = null
        _isConnected.value = false
        _isKeyboardVisible.value = false
        _isSensitiveFocused.value = false
        _isEditableFocused.value = false
        _focusedPackage.value = null
        LiveLog.add(
            "a11y",
            "service destroyed connects=$connectCount disconnects=$disconnectCount " +
                "enabled=${AccessibilityStatus.isEnabled(this)}"
        )
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun updateSensitiveFocusedState() {
        // Same crash guard as the event callback (watchdog/focus recheck
        // call this off-event): a stale node must never kill the binding.
        runCatching { updateSensitiveFocusedStateInner() }
            .onFailure {
                LiveLog.add("a11y", "focus update failed error=${it.javaClass.simpleName}")
            }
    }

    private fun updateSensitiveFocusedStateInner() {
        val focused = runCatching { findFocus(AccessibilityNodeInfo.FOCUS_INPUT) }.getOrNull()
        _isSensitiveFocused.value = focused?.let(::isSensitive) == true
        // Current-focus truth for bubble visibility: an editable field in another app right
        // now. A stale cached target never counts — app switches clear this at once, while a
        // momentary same-app focus gap (Chrome/web fields, window rebuilds; 0.1.5 log) is
        // held for a short grace and re-confirmed instead of flickering the bubble away.
        val observedEditable = focused != null && focused.isEditable &&
            focused.packageName?.toString() != packageName
        val wasPending = focusGrace.hasPendingLoss
        val editable = focusGrace.observe(
            editableFocused = observedEditable,
            observedPackage = focused?.packageName?.toString(),
            keyboardVisible = _isKeyboardVisible.value,
            nowMs = SystemClock.elapsedRealtime(),
        )
        if (focusGrace.hasPendingLoss && !wasPending) {
            LiveLog.add(
                "focus",
                "focus-grace hold package=${focusGrace.focusedPackage} " +
                    "keyboard=${_isKeyboardVisible.value}"
            )
            scheduleFocusRecheck()
        }
        if (_isEditableFocused.value != editable) {
            LiveLog.add(
                "focus",
                "editableFocused=$editable package=${focused?.packageName} " +
                    "keyboard=${_isKeyboardVisible.value}"
            )
        }
        _isEditableFocused.value = editable
        _focusedPackage.value = if (editable) {
            focused?.packageName?.toString() ?: focusGrace.focusedPackage
        } else {
            null
        }
        if (focused != null) cacheTarget(focused, "focus")
    }

    /** Re-observes focus after the grace window so a real loss still collects the bubble. */
    private fun scheduleFocusRecheck() {
        focusRecheck?.let { mainHandler.removeCallbacks(it) }
        val r = Runnable {
            focusRecheck = null
            updateSensitiveFocusedState()
        }
        focusRecheck = r
        mainHandler.postDelayed(r, BubbleVisibility.FOCUS_LOSS_GRACE_MS + 50L)
    }

    /** Keeps [node] as the insertion target when it is a usable, non-sensitive editable field. */
    private fun cacheTarget(node: AccessibilityNodeInfo, origin: String) {
        if (!node.isEditable) return
        if (node.packageName?.toString() == packageName) return
        if (isSensitive(node)) {
            cachedNode = null
            return
        }
        val changed = cachedNode?.let {
            it.packageName != node.packageName || it.viewIdResourceName != node.viewIdResourceName ||
                it.className != node.className
        } ?: true
        cachedNode = node
        cachedAtMs = SystemClock.elapsedRealtime()
        if (changed) {
            LiveLog.add(
                "insert",
                "target cached origin=$origin package=${node.packageName} editable=true sensitive=false"
            )
        }
    }

    /**
     * Captures the insertion target before recording starts, while the keyboard is up and focus is
     * still reported. Falls back to the best editable node in the active window tree.
     */
    fun captureTarget(reason: String) {
        val focused = runCatching { findFocus(AccessibilityNodeInfo.FOCUS_INPUT) }.getOrNull()
        if (focused != null && focused.isEditable) {
            cacheTarget(focused, reason)
            pinTarget(focused)
            LiveLog.add("insert", "target capture ($reason) source=focus package=${focused.packageName}")
            return
        }
        val tree = collectTreeEditables().firstOrNull()
        if (tree != null) {
            cacheTarget(tree, reason)
            pinTarget(tree)
            LiveLog.add("insert", "target capture ($reason) source=tree package=${tree.packageName}")
            return
        }
        LiveLog.add(
            "insert",
            "target capture ($reason) source=none cached=${cachedNode != null} " +
                "cachedAgeMs=${if (cachedAtMs == 0L) -1 else SystemClock.elapsedRealtime() - cachedAtMs}"
        )
    }

    /** Pins [node] as this dictation's insertion target until the insert lands. */
    private fun pinTarget(node: AccessibilityNodeInfo) {
        if (node.packageName?.toString() == packageName || isSensitive(node)) return
        pinnedNode = node
        pinnedAtMs = SystemClock.elapsedRealtime()
    }

    private fun scheduleKeyboardUpdate() {
        val now = SystemClock.uptimeMillis()
        val observed = observeKeyboardVisible()
        val applyAt = keyboardDebounce.observe(observed, now)
        applyKeyboardRunnable?.let { mainHandler.removeCallbacks(it) }
        val delay = (applyAt - now).coerceAtLeast(0L)
        val r = Runnable {
            if (keyboardDebounce.applyDue(SystemClock.uptimeMillis())) {
                if (_isKeyboardVisible.value != keyboardDebounce.visible) {
                    // Reason, counts and geometry only — never screen content.
                    LiveLog.add(
                        "ime",
                        "keyboardVisible=${keyboardDebounce.visible} ime=$lastImeSummary"
                    )
                }
                _isKeyboardVisible.value = keyboardDebounce.visible
            }
        }
        applyKeyboardRunnable = r
        mainHandler.postDelayed(r, delay)
    }

    private fun clearKeyboardCallbacks() {
        applyKeyboardRunnable?.let { mainHandler.removeCallbacks(it) }
        applyKeyboardRunnable = null
    }

    /**
     * Show only when a real IME window is in [getWindows]. System and dialog
     * overlays are ignored. The shrunken-app-window fallback is used only when
     * the windows list is unavailable and an input-focused node exists.
     */
    private fun observeKeyboardVisible(): Boolean {
        val snapshots = runCatching {
            windows?.map { window ->
                val bounds = Rect()
                window.getBoundsInScreen(bounds)
                val displayId = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    window.displayId
                } else {
                    null
                }
                BubbleVisibility.WindowSnapshot(
                    type = window.type,
                    width = bounds.width(),
                    height = bounds.height(),
                    displayId = displayId,
                    top = bounds.top,
                )
            }
        }.getOrNull()
        val inputFocused = runCatching { findFocus(AccessibilityNodeInfo.FOCUS_INPUT) }.getOrNull() != null
        val currentDisplayId = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            // An accessibility service is not a visual Context: Context.getDisplay() throws there on Android 11+.
            runCatching { display?.displayId }.getOrNull()
        } else {
            null
        }
        val appHeight = runCatching {
            val root = rootInActiveWindow ?: return@runCatching null
            val bounds = Rect()
            root.getBoundsInScreen(bounds)
            bounds.height()
        }.getOrNull()
        val screenHeight = resources.displayMetrics.heightPixels
        val ime = snapshots?.firstOrNull { it.type == BubbleVisibility.TYPE_INPUT_METHOD }
        lastImeSummary = if (ime == null) {
            "absent windows=${snapshots?.size ?: -1}"
        } else {
            "h=${ime.height} top=${ime.top} screenH=$screenHeight windows=${snapshots.size}"
        }
        return BubbleVisibility.resolvedKeyboardVisible(
            windows = snapshots,
            currentDisplayId = currentDisplayId,
            inputFocused = inputFocused,
            screenHeight = screenHeight,
            appWindowHeight = appHeight,
        )
    }

    /** Classification only; never reads the field's text. */
    private fun isSensitive(node: AccessibilityNodeInfo): Boolean = SensitiveFieldPolicy.isSensitive(
        SensitiveFieldPolicy.Field(
            isPassword = node.isPassword,
            inputType = node.inputType,
            hintText = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) node.hintText?.toString() else null,
            viewId = node.viewIdResourceName,
            contentDescription = node.contentDescription?.toString()
        )
    )

    private fun descriptor(
        id: String,
        source: TargetSource,
        node: AccessibilityNodeInfo,
        windowType: Int = AccessibilityWindowInfo.TYPE_APPLICATION,
        capturedAgeMs: Long = 0L,
    ): TargetCandidate {
        val bounds = Rect()
        runCatching { node.getBoundsInScreen(bounds) }
        return TargetCandidate(
            id = id,
            source = source,
            packageName = runCatching { node.packageName?.toString() }.getOrNull(),
            className = runCatching { node.className?.toString() }.getOrNull(),
            viewId = runCatching { node.viewIdResourceName }.getOrNull(),
            isEditable = runCatching { node.isEditable }.getOrDefault(false),
            isFocused = runCatching { node.isFocused }.getOrDefault(false),
            isSelected = runCatching { node.isSelected }.getOrDefault(false),
            isSensitive = isSensitive(node),
            windowType = windowType,
            boundsArea = bounds.width().toLong() * bounds.height().toLong(),
            boundsLeft = bounds.left,
            boundsTop = bounds.top,
            capturedAgeMs = capturedAgeMs,
        )
    }

    /**
     * Editable nodes in application windows (active window first). Metadata only: this walks the
     * tree to find a field to insert into, it does not read any node's text.
     */
    private fun collectTreeEditables(): List<AccessibilityNodeInfo> {
        val roots = ArrayList<AccessibilityNodeInfo>()
        runCatching { rootInActiveWindow }.getOrNull()?.let { roots.add(it) }
        runCatching { windows }.getOrNull()
            ?.filter { it.type == AccessibilityWindowInfo.TYPE_APPLICATION }
            ?.forEach { window -> runCatching { window.root }.getOrNull()?.let { roots.add(it) } }

        val found = ArrayList<AccessibilityNodeInfo>()
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.addAll(roots)
        var visited = 0
        while (queue.isNotEmpty() && visited < MAX_TREE_NODES && found.size < MAX_TREE_CANDIDATES) {
            val node = queue.removeFirst()
            visited++
            if (node.isEditable && node.packageName?.toString() != packageName) found.add(node)
            for (i in 0 until node.childCount) {
                runCatching { node.getChild(i) }.getOrNull()?.let { queue.add(it) }
            }
        }
        return found
    }

    private fun readFocusedSelection(): String? {
        val node = runCatching { findFocus(AccessibilityNodeInfo.FOCUS_INPUT) }.getOrNull()
            ?: cachedNode?.takeIf { runCatching { it.refresh() }.getOrDefault(false) }
            ?: return null
        if (!node.isEditable) return null
        if (protectSensitive && isSensitive(node)) return null
        val hintText = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) node.hintText?.toString() else null
        val isShowingHint = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) node.isShowingHintText else false

        return TextInsertionLogic.extractSelectedText(
            text = node.text?.toString(),
            hintText = hintText,
            isShowingHintText = isShowingHint,
            contentDescription = node.contentDescription?.toString(),
            selectionStart = node.textSelectionStart,
            selectionEnd = node.textSelectionEnd
        )
    }

    private suspend fun insertIntoFocusedNode(textToInsert: String): InsertionOutcome {
        val focused = runCatching { findFocus(AccessibilityNodeInfo.FOCUS_INPUT) }.getOrNull()
        if (focused != null && protectSensitive && isSensitive(focused)) {
            // Checked before any text is read from the node. Nothing is inserted or copied.
            LiveLog.add("insert", "refused: sensitive focused field")
            return InsertionOutcome(
                inserted = false,
                copiedToClipboard = false,
                failureReason = InsertionFallback.SENSITIVE_REASON,
                nodeInfo = FocusedNodeDebugInfo(
                    insertionPath = PATH_FAILED,
                    failureReason = "sensitive field refused"
                )
            )
        }

        // Fast path first: the focused field is the target in the normal case, so try it
        // before paying for a cached-node refresh and a whole-tree walk (0.1.5 log:
        // insertMs=321 with the tree searched even though focus insertion succeeded).
        // Cached/tree candidates are gathered lazily, only when focus insertion fails.
        val insertStartedAt = SystemClock.elapsedRealtime()
        var lastOutcome: InsertionOutcome? = null
        if (focused != null && (focused.isEditable || focused.isFocused) &&
            focused.packageName?.toString() != packageName &&
            // Launcher / system-UI fields are never dictation targets (0.1.17).
            !ir.tipstopnetwork.tipvoice.text.PendingInsertPolicy
                .isBlockedPackage(focused.packageName?.toString(), packageName)
        ) {
            LiveLog.add("insert", "candidates focus=true total=1 attempts=focus:${focused.packageName} lazy=true")
            val outcome = tryInsertIntoNode(focused, textToInsert)
            if (outcome.inserted) {
                cacheTarget(focused, "inserted")
                restoreClipboardAfterFallback()
                LiveLog.add(
                    "insert",
                    "inserted source=focus path=${outcome.nodeInfo?.insertionPath} " +
                        "targetMs=${SystemClock.elapsedRealtime() - insertStartedAt} " +
                        "replacedSelectionChars=${outcome.nodeInfo?.let {
                            val a = it.textSelectionStart ?: 0
                            val b = it.textSelectionEnd ?: 0
                            kotlin.math.abs(b - a)
                        } ?: 0}"
                )
                return outcome
            }
            lastOutcome = outcome
            LiveLog.add(
                "insert",
                "attempt failed source=focus path=${outcome.nodeInfo?.insertionPath} " +
                    "reason=${outcome.nodeInfo?.failureReason}"
            )
        }

        // Safe routes before any clipboard use, retried in fast rounds: focus can return
        // a few hundred ms after the endpoint shuffle, and the pinned record-start target
        // is tried even when refresh() fails (ACTION_FOCUS often revives it). The 0.1.7
        // failure gave up after one round with total=0 candidates.
        for ((round, waitMs) in INSERT_RETRY_WAITS_MS.withIndex()) {
            if (waitMs > 0) delay(waitMs)
            val nodesById = HashMap<String, AccessibilityNodeInfo>()
            val candidates = ArrayList<TargetCandidate>()
            val pinned = pinnedNode
            if (pinned != null) {
                val refreshed = runCatching { pinned.refresh() }.getOrDefault(false)
                val age = SystemClock.elapsedRealtime() - pinnedAtMs
                if (round == 0) {
                    LiveLog.add(
                        "insert",
                        "pinned target refreshed=$refreshed ageMs=$age " +
                            "package=${runCatching { pinned.packageName }.getOrNull()}"
                    )
                }
                nodesById["pinned"] = pinned
                candidates.add(
                    descriptor("pinned", TargetSource.CACHED, pinned, capturedAgeMs = age)
                        .copy(isEditable = true)
                )
            }
            cachedNode?.takeIf { it !== pinned }?.let { cached ->
                val refreshed = runCatching { cached.refresh() }.getOrDefault(false)
                val age = SystemClock.elapsedRealtime() - cachedAtMs
                if (round == 0) {
                    LiveLog.add("insert", "cached target refreshed=$refreshed ageMs=$age package=${cached.packageName}")
                }
                nodesById["cached"] = cached
                candidates.add(
                    descriptor("cached", TargetSource.CACHED, cached, capturedAgeMs = age)
                        .copy(isEditable = true)
                )
            }
            collectTreeEditables().forEachIndexed { index, node ->
                val id = "tree$index"
                nodesById[id] = node
                candidates.add(descriptor(id, TargetSource.TREE, node))
            }
            // A live focused node may also have (re)appeared since the fast path.
            runCatching { findFocus(AccessibilityNodeInfo.FOCUS_INPUT) }.getOrNull()
                ?.takeIf { it.packageName?.toString() != packageName }
                ?.let { live ->
                    nodesById["livefocus"] = live
                    candidates.add(descriptor("livefocus", TargetSource.FOCUS, live))
                }

            val ranked = InsertionTarget.rank(candidates, ownPackage = packageName)
            LiveLog.add(
                "insert",
                "candidates round=$round focus=${focused != null} total=${candidates.size} attempts=" +
                    ranked.joinToString(",") { "${it.source.name.lowercase()}:${it.packageName}" } +
                    " targetMs=${SystemClock.elapsedRealtime() - insertStartedAt}"
            )

            for (candidate in ranked) {
                val node = nodesById[candidate.id] ?: continue
                if (candidate.source != TargetSource.FOCUS) {
                    val refocused = runCatching { node.performAction(AccessibilityNodeInfo.ACTION_FOCUS) }
                        .getOrDefault(false)
                    LiveLog.add("insert", "refocus source=${candidate.source.name.lowercase()} ok=$refocused")
                    if (refocused) delay(REFOCUS_DELAY_MS)
                    runCatching { node.refresh() }
                }
                val outcome = tryInsertIntoNode(node, textToInsert)
                if (outcome.inserted) {
                    cacheTarget(node, "inserted")
                    pinnedNode = null
                    restoreClipboardAfterFallback()
                    LiveLog.add(
                        "insert",
                        "inserted source=${candidate.source.name.lowercase()} round=$round " +
                            "path=${outcome.nodeInfo?.insertionPath}"
                    )
                    return outcome
                }
                lastOutcome = outcome
                LiveLog.add(
                    "insert",
                    "attempt failed source=${candidate.source.name.lowercase()} round=$round " +
                        "path=${outcome.nodeInfo?.insertionPath} reason=${outcome.nodeInfo?.failureReason}"
                )
            }
        }

        // Last resort only: clipboard, clearly logged — and only when the user's current
        // clip is empty or was saved for restore. A non-text/unreadable clip is never
        // overwritten (0.1.7: previousClipSaved=false and the clip was lost). The pending
        // card keeps the text and auto-retries insertion immediately.
        if (clipboardFallbackText == null) clipboardBackup = snapshotTextClipboard()
        val clipState = clipboardState(clipboardBackup)
        val copied = if (TextInsertionLogic.mayTakeOverClipboard(clipState)) {
            copyToClipboard(textToInsert)
        } else {
            LiveLog.add("insert", "clipboard fallback skipped reason=previous-clip-not-saved")
            false
        }
        if (copied) clipboardFallbackText = textToInsert
        LiveLog.add(
            "insert",
            "clipboard fallback (last resort) copied=$copied previousClipSaved=${clipboardBackup != null} " +
                "clipState=$clipState"
        )
        return InsertionOutcome(
            inserted = false,
            copiedToClipboard = copied,
            failureReason = "درج نشد؛ متن روی کارت ماند و خودش دوباره تلاش می‌کند.",
            nodeInfo = (lastOutcome?.nodeInfo ?: FocusedNodeDebugInfo()).copy(
                insertionPath = PATH_FAILED,
                failureReason = "all safe insertion rounds failed"
            )
        )
    }

    /** One SET_TEXT → verified PASTE attempt against [node]. */
    private suspend fun tryInsertIntoNode(
        node: AccessibilityNodeInfo,
        textToInsert: String
    ): InsertionOutcome {
        if (protectSensitive && isSensitive(node)) {
            return InsertionOutcome(
                inserted = false,
                copiedToClipboard = false,
                failureReason = InsertionFallback.SENSITIVE_REASON,
                nodeInfo = FocusedNodeDebugInfo(
                    insertionPath = PATH_FAILED,
                    failureReason = "sensitive field refused"
                )
            )
        }

        val hintText = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) node.hintText?.toString() else null
        val isShowingHint = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) node.isShowingHintText else false
        val rawTextBefore = node.text?.toString()
        val contentDesc = node.contentDescription?.toString()
        val selStart = node.textSelectionStart
        val selEnd = node.textSelectionEnd

        val baseDebug = FocusedNodeDebugInfo(
            packageName = node.packageName?.toString(),
            className = node.className?.toString(),
            isEditable = node.isEditable,
            textChars = rawTextBefore?.length,
            hintChars = hintText?.length,
            isShowingHintText = isShowingHint,
            textSelectionStart = selStart,
            textSelectionEnd = selEnd
        )

        // Web fields (contenteditable, WebView, Chrome inputs) often have a
        // focused node that is not marked editable. Still try SET_TEXT / PASTE.
        // 0.1.33: decide from the caret and the actions the node actually
        // advertises, and log the reason. The 0.1.32 log (sel=-1..-1 in
        // com.facebook.aura) wasted two paste attempts + 200 ms of delays on
        // a field with no caret for a paste to land at, then SET_TEXT worked.
        val actionIds = runCatching { node.actionList.map { it.id } }.getOrDefault(emptyList())
        val pasteSupported = AccessibilityNodeInfo.ACTION_PASTE in actionIds
        val setTextSupported = AccessibilityNodeInfo.ACTION_SET_TEXT in actionIds || node.isEditable
        val decision = TextInsertionLogic.decide(
            text = rawTextBefore,
            hintText = hintText,
            isShowingHintText = isShowingHint,
            contentDescription = contentDesc,
            selectionStart = selStart,
            selectionEnd = selEnd,
            pasteSupported = pasteSupported,
            setTextSupported = setTextSupported,
            isEditable = node.isEditable,
        )
        LiveLog.add(
            "insert",
            "decision path=${decision.strategy.name.lowercase()} reason=${decision.reason} " +
                "sel=$selStart..$selEnd editable=${node.isEditable} " +
                "pasteSupported=$pasteSupported setTextSupported=$setTextSupported " +
                "focused=${runCatching { node.isFocused }.getOrDefault(false)} " +
                "textChars=${rawTextBefore?.length ?: -1}"
        )
        val steps = InsertionFallback.steps(
            hasFocusedNode = true,
            isSensitive = false,
            // Always try SET_TEXT once even when not advertised (web fields
            // often accept it without listing the action); it is verified.
            canSetText = true,
            preferPaste = decision.strategy == InsertionStrategy.PASTE,
            allowPaste = decision.pastePlausible,
        )

        // 0.1.31: run the steps in order (paste first when the caret is known,
        // verified SET_TEXT as fallback, and vice versa). Each step is verified
        // against the field before the next one is tried.
        var lastOutcome: InsertionOutcome? = null
        for (step in steps) {
            if (step == InsertionStep.CLIPBOARD) break
            val outcome = when (step) {
                InsertionStep.PASTE -> performVerifiedPaste(
                    node = node,
                    textToInsert = TextInsertionLogic.pastePayload(
                        text = rawTextBefore,
                        hintText = hintText,
                        isShowingHintText = isShowingHint,
                        contentDescription = contentDesc,
                        selectionStart = selStart,
                        selectionEnd = selEnd,
                        textToInsert = textToInsert
                    ),
                    baseDebug = baseDebug,
                    setTextResult = null,
                    textAfterSetText = null
                )
                InsertionStep.SET_TEXT -> performVerifiedSetText(
                    node = node,
                    textToInsert = textToInsert,
                    rawTextBefore = rawTextBefore,
                    hintText = hintText,
                    isShowingHintText = isShowingHint,
                    contentDesc = contentDesc,
                    selStart = selStart,
                    selEnd = selEnd,
                    baseDebug = baseDebug
                )
                InsertionStep.CLIPBOARD -> null
            } ?: continue
            if (outcome.inserted) return outcome
            lastOutcome = outcome
            LiveLog.add(
                "insert",
                "step failed step=${step.name.lowercase()} reason=${outcome.nodeInfo?.failureReason}"
            )
            runCatching { node.refresh() }
        }
        return lastOutcome ?: InsertionOutcome(
            inserted = false,
            copiedToClipboard = false,
            failureReason = InsertionFallback.COPIED_TOAST,
            nodeInfo = baseDebug.copy(
                insertionPath = PATH_FAILED,
                failureReason = "no insertion step available"
            )
        )
    }

    /** One verified SET_TEXT attempt against [node] (fallback since 0.1.31). */
    private suspend fun performVerifiedSetText(
        node: AccessibilityNodeInfo,
        textToInsert: String,
        rawTextBefore: String?,
        hintText: String?,
        isShowingHintText: Boolean,
        contentDesc: String?,
        selStart: Int,
        selEnd: Int,
        baseDebug: FocusedNodeDebugInfo
    ): InsertionOutcome {
        val plan = TextInsertionLogic.computeInsertion(
            currentRawText = rawTextBefore,
            hintText = hintText,
            isShowingHintText = isShowingHintText,
            contentDescription = contentDesc,
            selectionStart = selStart,
            selectionEnd = selEnd,
            textToInsert = textToInsert
        )
        val setTextArgs = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, plan.newText)
        }
        val setTextOk = node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, setTextArgs)
        var textAfterSetText: String? = null
        if (setTextOk) {
            val selectionArgs = Bundle().apply {
                putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT, plan.newCursorPos)
                putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT, plan.newCursorPos)
            }
            node.performAction(AccessibilityNodeInfo.ACTION_SET_SELECTION, selectionArgs)
            for (waitMs in VERIFY_WAITS_MS) {
                if (waitMs > 0) delay(waitMs)
                textAfterSetText = rereadNodeText(node)
                if (TextInsertionLogic.didTextChangeAfterSetText(
                        beforeRawText = rawTextBefore,
                        treatedFieldAsEmpty = plan.treatedFieldAsEmpty,
                        afterRawText = textAfterSetText,
                        expectedNewText = plan.newText
                    )
                ) {
                    return InsertionOutcome(
                        inserted = true,
                        copiedToClipboard = false,
                        nodeInfo = baseDebug.copy(
                            insertionPath = PATH_SET_TEXT,
                            setTextResult = true,
                            textAfterSetTextChars = textAfterSetText?.length,
                            pasteResult = null
                        )
                    )
                }
            }
        }
        return InsertionOutcome(
            inserted = false,
            copiedToClipboard = false,
            failureReason = InsertionFallback.COPIED_TOAST,
            nodeInfo = baseDebug.copy(
                insertionPath = PATH_FAILED,
                setTextResult = setTextOk,
                textAfterSetTextChars = textAfterSetText?.length,
                failureReason = "set_text did not change the field"
            )
        )
    }

    private suspend fun performVerifiedPaste(
        node: AccessibilityNodeInfo,
        textToInsert: String,
        baseDebug: FocusedNodeDebugInfo,
        setTextResult: Boolean?,
        textAfterSetText: String?
    ): InsertionOutcome {
        val previousClip = snapshotTextClipboard()
        // Never overwrite a clip we could not save (image/uri/unreadable): paste is
        // skipped and the caller keeps trying safe routes / the pending card.
        if (!TextInsertionLogic.mayTakeOverClipboard(clipboardState(previousClip))) {
            LiveLog.add("insert", "paste skipped reason=previous-clip-not-saved")
            return InsertionOutcome(
                inserted = false,
                copiedToClipboard = false,
                failureReason = InsertionFallback.COPIED_TOAST,
                nodeInfo = baseDebug.copy(
                    insertionPath = PATH_FAILED,
                    setTextResult = setTextResult,
                    textAfterSetTextChars = textAfterSetText?.length,
                    pasteResult = false,
                    failureReason = "paste skipped: previous clipboard not savable"
                )
            )
        }
        val copied = copyToClipboard(textToInsert)
        // 0.1.33: one paste attempt on a fresh focused node of the same
        // package, no pre-delay and no blind retry. The 0.1.32 refresh /
        // re-focus / 80 ms clipboard wait / second attempt after 120 ms did
        // not land a single paste on the phone (sel=-1..-1: no caret to
        // paste at) and only added ~200 ms before the SET_TEXT fallback.
        // Paste is only attempted at all when the decision says it can land.
        var pasteActionOk = false
        if (copied) {
            val target = runCatching { findFocus(AccessibilityNodeInfo.FOCUS_INPUT) }.getOrNull()
                ?.takeIf { it.packageName == node.packageName } ?: node
            runCatching { target.refresh() }
            if (!target.isFocused) {
                runCatching { target.performAction(AccessibilityNodeInfo.ACTION_FOCUS) }
            }
            val selStart = target.textSelectionStart
            val selEnd = target.textSelectionEnd
            pasteActionOk = runCatching {
                target.performAction(AccessibilityNodeInfo.ACTION_PASTE)
            }.getOrDefault(false)
            LiveLog.add(
                "insert",
                "paste attempt=1 actionOk=$pasteActionOk " +
                    "focused=${runCatching { target.isFocused }.getOrDefault(false)} " +
                    "sel=$selStart..$selEnd"
            )
        }

        var textAfterPaste: String? = null
        var pasteVerified = false
        if (pasteActionOk) {
            for (waitMs in VERIFY_WAITS_MS) {
                if (waitMs > 0) delay(waitMs)
                textAfterPaste = rereadNodeText(node)
                if (TextInsertionLogic.didPasteSucceed(
                        pasteActionResult = true,
                        afterRawText = textAfterPaste,
                        insertedText = textToInsert
                    )
                ) {
                    pasteVerified = true
                    break
                }
            }
        }

        if (pasteVerified) {
            scheduleClipboardRestore(previousClip, textToInsert)
            return InsertionOutcome(
                inserted = true,
                copiedToClipboard = false,
                nodeInfo = baseDebug.copy(
                    insertionPath = PATH_PASTE,
                    setTextResult = setTextResult,
                    textAfterSetTextChars = textAfterSetText?.length,
                    pasteResult = true,
                    textAfterPasteChars = textAfterPaste?.length
                )
            )
        }

        // Paste did not land: put the user's previous clip back right away; the caller decides
        // whether the dictated text goes to the clipboard as the explicit last resort.
        if (copied && previousClip != null) {
            val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            clipboard?.setPrimaryClip(ClipData.newPlainText(previousClip.label, previousClip.text))
        }

        return InsertionOutcome(
            inserted = false,
            copiedToClipboard = false,
            failureReason = InsertionFallback.COPIED_TOAST,
            nodeInfo = baseDebug.copy(
                insertionPath = PATH_FAILED,
                setTextResult = setTextResult,
                textAfterSetTextChars = textAfterSetText?.length,
                pasteResult = pasteActionOk,
                textAfterPasteChars = textAfterPaste?.length,
                failureReason = "set_text and paste did not change the field"
            )
        )
    }

    private fun rereadNodeText(node: AccessibilityNodeInfo): String? {
        // Firefox applies SET_TEXT asynchronously and the captured node can keep serving
        // the stale pre-insert text (0.1.9 log: insertMs=231, targetMs=228 — the verify
        // loop burned its full waits on stale reads). A fresh focused node from the same
        // package sees the new text sooner; fall back to refreshing the captured node.
        val fresh = runCatching { findFocus(AccessibilityNodeInfo.FOCUS_INPUT) }.getOrNull()
        if (fresh != null && fresh.packageName == node.packageName) {
            runCatching { fresh.text?.toString() }.getOrNull()?.let { return it }
        }
        return runCatching {
            node.refresh()
            node.text?.toString()
        }.getOrNull()
    }

    /** EMPTY when nothing is on the clipboard; SAVED_TEXT when [saved] holds it; else UNSAVED. */
    private fun clipboardState(saved: SavedTextClip?): TextInsertionLogic.ClipboardState {
        if (saved != null) return TextInsertionLogic.ClipboardState.SAVED_TEXT
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            ?: return TextInsertionLogic.ClipboardState.UNSAVED_CONTENT
        val clip = runCatching { clipboard.primaryClip }.getOrNull()
            ?: return TextInsertionLogic.ClipboardState.EMPTY
        return if (clip.itemCount <= 0) {
            TextInsertionLogic.ClipboardState.EMPTY
        } else {
            TextInsertionLogic.ClipboardState.UNSAVED_CONTENT
        }
    }

    private fun snapshotTextClipboard(): SavedTextClip? {
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return null
        val clip = runCatching { clipboard.primaryClip }.getOrNull() ?: return null
        if (clip.itemCount <= 0) return null
        val desc = clip.description ?: return null
        val isTextMime = desc.hasMimeType(ClipDescription.MIMETYPE_TEXT_PLAIN) ||
            desc.hasMimeType(ClipDescription.MIMETYPE_TEXT_HTML)
        if (!isTextMime) return null
        val item = clip.getItemAt(0) ?: return null
        if (item.uri != null || item.intent != null) return null
        val text = item.text ?: return null
        return SavedTextClip(
            label = desc.label ?: "text",
            text = text
        )
    }

    private fun scheduleClipboardRestore(previousClip: SavedTextClip?, pastedText: String) {
        if (previousClip == null) return
        serviceScope.launch {
            delay(CLIPBOARD_RESTORE_DELAY_MS)
            val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return@launch
            val currentText = runCatching {
                clipboard.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.text?.toString()
            }.getOrNull()
            if (TextInsertionLogic.shouldRestoreClipboard(currentText, pastedText)) {
                clipboard.setPrimaryClip(ClipData.newPlainText(previousClip.label, previousClip.text))
            }
        }
    }

    /** After a retry finally inserts, give the user their pre-fallback clipboard back. */
    private fun restoreClipboardAfterFallback() {
        val backup = clipboardBackup ?: return
        val fallbackText = clipboardFallbackText ?: return
        clipboardBackup = null
        clipboardFallbackText = null
        scheduleClipboardRestore(backup, fallbackText)
        LiveLog.add("insert", "previous clipboard restore scheduled after successful retry")
    }

    private fun copyToClipboard(text: String): Boolean {
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return false
        clipboard.setPrimaryClip(ClipData.newPlainText("TipVoice dictation", text))
        return true
    }

    companion object {
        // Verify now, then after short waits; most apps apply SET_TEXT synchronously.
        private val VERIFY_WAITS_MS = longArrayOf(0L, 40L, 80L)
        private const val REFOCUS_DELAY_MS = 80L
        // Fast safe-insert retry rounds before any clipboard use (focus often returns
        // within a few hundred ms of the endpoint/window shuffle).
        private val INSERT_RETRY_WAITS_MS = longArrayOf(0L, 150L, 400L)
        private const val CLIPBOARD_RESTORE_DELAY_MS = 500L
        private const val MAX_TREE_NODES = 500
        private const val KEYBOARD_WATCHDOG_MS = 700L
        private const val MAX_TREE_CANDIDATES = 8
        const val PATH_SET_TEXT = "set_text"
        const val PATH_PASTE = "paste"
        const val PATH_FAILED = "failed"

        @Volatile
        private var instance: TipVoiceAccessibilityService? = null

        // Lifecycle counters for diagnostics: a report after a disconnect
        // shows whether the system ever rebound the service (0.1.29).
        @Volatile var connectCount: Int = 0
            private set
        @Volatile var disconnectCount: Int = 0
            private set

        private val _isConnected = MutableStateFlow(false)
        val isConnected: StateFlow<Boolean> = _isConnected.asStateFlow()

        private val _isKeyboardVisible = MutableStateFlow(false)
        /** True after a debounced observation that the soft keyboard (IME) is on screen. */
        val isKeyboardVisible: StateFlow<Boolean> = _isKeyboardVisible.asStateFlow()

        private val _isSensitiveFocused = MutableStateFlow(false)
        /** True while the focused field is a password, card, PIN or code field. */
        val isSensitiveFocused: StateFlow<Boolean> = _isSensitiveFocused.asStateFlow()

        private val _isEditableFocused = MutableStateFlow(false)
        /** True only while an editable field in another app currently holds input focus. */
        val isEditableFocused: StateFlow<Boolean> = _isEditableFocused.asStateFlow()

        private val _focusedPackage = MutableStateFlow<String?>(null)
        /** Package of the currently focused editable field, for diagnostics only. */
        val focusedPackage: StateFlow<String?> = _focusedPackage.asStateFlow()

        @Volatile
        var protectSensitive: Boolean = true

        suspend fun insertText(text: String): InsertionOutcome {
            val service = instance ?: return InsertionOutcome(
                inserted = false,
                copiedToClipboard = false,
                failureReason = "Accessibility service not connected; enable TipVoice Text Insertion.",
                nodeInfo = FocusedNodeDebugInfo(
                    insertionPath = PATH_FAILED,
                    failureReason = "AccessibilityService instance is null"
                )
            )
            return service.insertIntoFocusedNode(text)
        }

        /** Captures the current editable field as the insertion target (call before recording). */
        fun captureTarget(reason: String) {
            val service = instance
            if (service == null) {
                LiveLog.add("insert", "target capture ($reason) skipped: accessibility not connected")
                return
            }
            service.captureTarget(reason)
        }

        /** Package name of the app holding the target field, or null. Never reads field text. */
        fun getFocusedPackage(): String? = instance?.let { svc ->
            runCatching { svc.findFocus(AccessibilityNodeInfo.FOCUS_INPUT) }.getOrNull()?.packageName?.toString()
                ?: svc.cachedNode?.packageName?.toString()
        }

        fun getSelectedText(): String? {
            return instance?.readFocusedSelection()
        }
    }
}

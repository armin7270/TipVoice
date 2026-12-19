package ir.tipstopnetwork.tipvoice.service

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import ir.tipstopnetwork.tipvoice.TipVoiceApp
import ir.tipstopnetwork.tipvoice.data.BubbleAppearance
import ir.tipstopnetwork.tipvoice.data.DictationLanguageMode
import ir.tipstopnetwork.tipvoice.data.DictationStart
import ir.tipstopnetwork.tipvoice.data.HoldGesture
import ir.tipstopnetwork.tipvoice.MainActivity
import ir.tipstopnetwork.tipvoice.R
import ir.tipstopnetwork.tipvoice.audio.AudioRecorder
import ir.tipstopnetwork.tipvoice.audio.SessionLimit
import ir.tipstopnetwork.tipvoice.engine.TinyAsrTranscriber
import ir.tipstopnetwork.tipvoice.data.LastDictationDebug
import ir.tipstopnetwork.tipvoice.data.LastDictationDebugStore
import ir.tipstopnetwork.tipvoice.data.LiveLog
import ir.tipstopnetwork.tipvoice.data.ProfileRouting
import ir.tipstopnetwork.tipvoice.data.ServerProfile
import ir.tipstopnetwork.tipvoice.text.DictationPipeline
import ir.tipstopnetwork.tipvoice.text.PipelineResult
import ir.tipstopnetwork.tipvoice.ui.theme.HdColors
import androidx.compose.ui.graphics.toArgb
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlin.math.abs

enum class BubbleState {
    IDLE,
    RECORDING,
    PROCESSING
}

class FloatingBubbleService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val audioRecorder = AudioRecorder()
    private val pipeline by lazy { DictationPipeline(onDevice = (application as ir.tipstopnetwork.tipvoice.TipVoiceApp).onDeviceEngine) }

    private var windowManager: WindowManager? = null
    private var bubbleView: BubbleView? = null
    private var layoutParams: WindowManager.LayoutParams? = null
    private var profilePickerView: View? = null
    private var visibilityJob: Job? = null
    @Volatile private var holdToTalk = false
    @Volatile private var bubbleControls = false
    private var controlsView: View? = null
    private var enabledProfileCount = 0

    // Live preview (on-device profiles only): partial text in a small card above the bubble while recording.
    // Display only — partials are never inserted; the final text still comes from pipeline.processPcm.
    private var livePreviewView: TextView? = null
    private var livePreviewParams: WindowManager.LayoutParams? = null
    private var liveEngine: TinyAsrTranscriber? = null
    @Volatile private var livePreviewActive = false
    private var liveGeneration = 0
    @Volatile private var lastLiveText: String = ""
    /** Snapshot at record start: Azerbaijani takes show/insert Perso-Arabic script, never Latin. */
    @Volatile private var recordingAzerbaijani: Boolean = false
    @Volatile private var recordStartedAtMs: Long = 0L
    @Volatile private var firstPreviewAtMs: Long = 0L

    // Speculative segment decodes of BOTH packs (0.1.16 silence checkpoint,
    // 0.1.17 periodic checkpoints, 0.1.18 prior pack too — the live-final text
    // was fast but misspelled; auto fa/az only). Segments cover past audio, so
    // speech resuming never invalidates them — at the stop only the tail since
    // the last checkpoint is decoded (both packs) and everything merges.
    private val speculativeSegments =
        java.util.concurrent.CopyOnWriteArrayList<
            kotlinx.coroutines.Deferred<List<ir.tipstopnetwork.tipvoice.engine.SpeculativeAttempt>>>()
    @Volatile private var speculativeInFlight = false
    @Volatile private var speculativeStartedAtMs = 0L
    /** Record-start snapshot for the checkpoint callback (recording thread). */
    @Volatile private var recordingAutoFaAz = false
    @Volatile private var recordingPrior = "fa"
    @Volatile private var recordingEnergyThreshold = 0.0
    /** Package the current dictation started in (pending-insert target). */
    @Volatile private var recordingTargetPackage: String? = null

    // Dictated text whose insert failed: kept on a card with retry/copy so it is
    // never lost, and auto-retried when focus returns to the target package.
    private var pendingCardView: View? = null
    @Volatile private var pendingText: String = ""
    @Volatile private var pendingState: ir.tipstopnetwork.tipvoice.text.PendingInsertState? = null
    @Volatile private var pendingRetryInFlight = false
    private var pendingRetryJob: kotlinx.coroutines.Job? = null

    // Temporary hide for this keyboard session only (drag onto the ✕); never the permanent setting.
    private val sessionHide = BubbleSessionHide()

    // Optional auto-start gate (setting defaults OFF: tap-to-start is Armin's decision).
    private val autoGate = AutoDictationGate()
    private var prevKeyboardVisible = false
    @Volatile private var recentActivityUntilMs = 0L
    private var dismissTargetView: DismissTargetView? = null

    private var currentState: BubbleState = BubbleState.IDLE
    private val bubbleStateFlow = MutableStateFlow(BubbleState.IDLE)
    private var capturedSelectionForCommand: String? = null
    private var activeProfileName: String = ""
    private var notificationHeading: String = ""

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            LiveLog.add("bubble", "stop requested")
            serviceScope.launch { (application as TipVoiceApp).settingsRepository.setBubbleEnabled(false) }
            stopSelf()
            return START_NOT_STICKY
        }
        if (intent?.action == ACTION_NEXT_PROFILE) {
            serviceScope.launch {
                val repo = (application as TipVoiceApp).settingsRepository
                val settings = repo.getSettings()
                if (settings.enabledProfiles.size >= 2) {
                    showToast("Profile: ${repo.cycleActiveProfile()?.name.orEmpty()}")
                }
            }
            return START_STICKY
        }

        if (!Settings.canDrawOverlays(this)) {
            LiveLog.add("bubble", "start blocked: overlay permission missing")
            showToast("مجوز نمایش حباب روی برنامه‌ها داده نشده است.")
            stopSelf()
            return START_NOT_STICKY
        }

        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
            != PackageManager.PERMISSION_GRANTED
        ) {
            LiveLog.add("bubble", "start blocked: microphone permission missing")
            showToast("مجوز میکروفون داده نشده است.")
            stopSelf()
            return START_NOT_STICKY
        }

        startForegroundCompat(buildNotification(getString(R.string.notification_text)))
        _isRunning.value = true
        LiveLog.add("bubble", "service running")

        if (bubbleView == null) {
            createBubbleOverlay()
            observeSettingsAndFocus()
        }

        return START_STICKY
    }

    override fun onDestroy() {
        _isRunning.value = false
        visibilityJob?.cancel()
        stopSessionTimer()
        stopLivePreview()
        if (audioRecorder.isRecording) {
            audioRecorder.stopAndGetPcm()
        }
        dismissProfilePicker()
        dismissPendingCard()
        removeBubbleOverlay()
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun startForegroundCompat(notification: Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun createNotificationChannel() {
        val manager = getSystemService(NotificationManager::class.java) ?: return
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.notification_channel_name),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = getString(R.string.notification_channel_description)
            setShowBadge(false)
        }
        manager.createNotificationChannel(channel)
    }

    private fun buildNotification(statusText: String): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val stopIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, FloatingBubbleService::class.java).apply { action = ACTION_STOP },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val title = when {
            notificationHeading.isNotEmpty() -> notificationHeading
            activeProfileName.isNotEmpty() -> "${getString(R.string.app_name)} · $activeProfileName"
            else -> getString(R.string.notification_title)
        }

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_mic)
            .setContentTitle(title)
            .setContentText(statusText)
            .setOngoing(true)
            .setContentIntent(openIntent)
            .apply {
                // The way to switch profiles when Hold to talk takes the long-press.
                if (enabledProfileCount >= 2) {
                    val nextIntent = PendingIntent.getService(
                        this@FloatingBubbleService,
                        2,
                        Intent(this@FloatingBubbleService, FloatingBubbleService::class.java).apply { action = ACTION_NEXT_PROFILE },
                        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
                    )
                    addAction(0, "Switch profile", nextIntent)
                }
            }
            .addAction(0, "Stop", stopIntent)
            .build()
    }

    private fun updateNotification(statusText: String) {
        val manager = getSystemService(NotificationManager::class.java) ?: return
        manager.notify(NOTIFICATION_ID, buildNotification(statusText))
    }

    private fun createBubbleOverlay() {
        val wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        windowManager = wm

        val density = resources.displayMetrics.density
        val widthPx = (BubbleView.WINDOW_W_DP * density).toInt()
        val heightPx = (BubbleView.WINDOW_H_DP * density).toInt()
        // The window is slightly larger than 56dp (droplet plus ripple room): shift so it keeps its old spot.
        val insetXPx = ((BubbleView.WINDOW_W_DP - 56f) / 2f * density).toInt()
        val insetYPx = ((BubbleView.WINDOW_H_DP - 56f) / 2f * density).toInt()

        val container = BubbleView(this).apply {
            levelProvider = { audioRecorder.level }
        }

        val params = WindowManager.LayoutParams(
            widthPx,
            heightPx,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = (24 * density).toInt() - insetXPx
            y = (220 * density).toInt() - insetYPx
        }

        layoutParams = params
        bubbleView = container

        val touchSlop = ViewConfiguration.get(this).scaledTouchSlop
        var initialX = 0
        var initialY = 0
        var initialTouchX = 0f
        var initialTouchY = 0f
        var isDragging = false
        var longPressTriggered = false

        var holdStarted = false
        val longPressRunnable = Runnable {
            if (!isDragging && currentState == BubbleState.IDLE) {
                longPressTriggered = true
                if (HoldGesture.onHeld(holdToTalk, HoldGesture.HOLD_MS) == HoldGesture.Press.HOLD_START) {
                    holdStarted = true
                    startRecording()
                } else {
                    showProfilePickerOverlay()
                }
            }
        }

        container.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    container.wake()
                    initialX = params.x
                    initialY = params.y
                    initialTouchX = event.rawX
                    initialTouchY = event.rawY
                    isDragging = false
                    longPressTriggered = false
                    if (currentState == BubbleState.IDLE) {
                        mainHandler.postDelayed(longPressRunnable, if (holdToTalk) HoldGesture.HOLD_MS else LONG_PRESS_MS)
                    }
                    true
                }

                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - initialTouchX).toInt()
                    val dy = (event.rawY - initialTouchY).toInt()
                    // Dragging works while idle or recording (dropping on the ✕ hides the
                    // bubble and ends the recording safely); a plain tap still stops it.
                    // Processing is never disturbed.
                    if (currentState != BubbleState.PROCESSING &&
                        !isDragging && (abs(dx) > touchSlop || abs(dy) > touchSlop)
                    ) {
                        isDragging = true
                        mainHandler.removeCallbacks(longPressRunnable)
                        LiveLog.add("bubble", "drag-start")
                        showDismissTarget()
                    }
                    if (isDragging) {
                        params.x = initialX + dx
                        params.y = initialY + dy
                        runCatching { wm.updateViewLayout(container, params) }
                        positionLivePreview()
                        updateDismissHighlight(params)
                    }
                    true
                }

                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    mainHandler.removeCallbacks(longPressRunnable)
                    if (isDragging) {
                        val droppedOnDismiss = event.actionMasked == MotionEvent.ACTION_UP &&
                            isOverDismissTarget(params)
                        hideDismissTarget()
                        if (droppedOnDismiss) {
                            // Hide only for this keyboard session; the permanent
                            // bubbleEnabled setting is untouched and the bubble
                            // returns when the keyboard closes and opens again.
                            sessionHide.hide()
                            endRecordingForHide("hide-session")
                            params.x = initialX
                            params.y = initialY
                            runCatching { wm.updateViewLayout(container, params) }
                            container.visibility = View.GONE
                            LiveLog.add("bubble", "hide-session")
                            holdStarted = false
                            longPressTriggered = false
                            isDragging = false
                            return@setOnTouchListener true
                        }
                        if (event.actionMasked == MotionEvent.ACTION_CANCEL) {
                            params.x = initialX
                            params.y = initialY
                            runCatching { wm.updateViewLayout(container, params) }
                        }
                    }
                    when (HoldGesture.onRelease(holdStarted, isDragging, longPressTriggered)) {
                        HoldGesture.Press.HOLD_RELEASE_STOP ->
                            if (currentState == BubbleState.RECORDING) stopRecordingAndTranscribe("hold-release")
                        HoldGesture.Press.TAP_TOGGLE -> onBubbleTapped()
                        else -> Unit
                    }
                    holdStarted = false
                    longPressTriggered = false
                    true
                }

                else -> false
            }
        }

        wm.addView(container, params)
    }

    /** ✕ drop target shown at the bottom centre while the bubble is dragged. */
    private fun showDismissTarget() {
        if (dismissTargetView != null) return
        val wm = windowManager ?: return
        val density = resources.displayMetrics.density
        val size = (DISMISS_TARGET_DP * density).toInt()
        val view = DismissTargetView(this)
        val params = WindowManager.LayoutParams(
            size,
            size,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            y = (DISMISS_BOTTOM_MARGIN_DP * density).toInt()
        }
        dismissTargetView = view
        runCatching { wm.addView(view, params) }.onFailure { dismissTargetView = null }
    }

    private fun hideDismissTarget() {
        val view = dismissTargetView ?: return
        runCatching { windowManager?.removeView(view) }
        dismissTargetView = null
    }

    private fun dismissTargetCenter(): Pair<Float, Float> {
        val dm = resources.displayMetrics
        val density = dm.density
        val size = DISMISS_TARGET_DP * density
        val centerX = dm.widthPixels / 2f
        val centerY = dm.heightPixels - DISMISS_BOTTOM_MARGIN_DP * density - size / 2f
        return centerX to centerY
    }

    private fun isOverDismissTarget(params: WindowManager.LayoutParams): Boolean {
        val (targetX, targetY) = dismissTargetCenter()
        val radius = DISMISS_DROP_RADIUS_DP * resources.displayMetrics.density
        return BubbleDismissTarget.isOver(
            bubbleCenterX = params.x + params.width / 2f,
            bubbleCenterY = params.y + params.height / 2f,
            targetCenterX = targetX,
            targetCenterY = targetY,
            radiusPx = radius,
        )
    }

    private fun updateDismissHighlight(params: WindowManager.LayoutParams) {
        dismissTargetView?.highlighted = isOverDismissTarget(params)
    }

    private fun showProfilePickerOverlay() {
        dismissProfilePicker()
        val wm = windowManager ?: return
        val repo = (application as TipVoiceApp).settingsRepository

        serviceScope.launch {
            val settings = repo.getSettings()
            val profiles = settings.enabledProfiles
            if (profiles.isEmpty()) {
                showToast(DictationStart.DOWNLOAD_A_LANGUAGE)
                openLanguagePacks()
                return@launch
            }

            val density = resources.displayMetrics.density
            val pad = (14 * density).toInt()
            val night = (resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
                android.content.res.Configuration.UI_MODE_NIGHT_YES
            val hd = if (night) HdColors.Dark else HdColors.Light
            val cardBg = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 22 * density
                setColor(hd.chrome.toArgb())
                setStroke((1 * density).toInt(), hd.glassBorderTop.toArgb())
            }

            val listLayout = LinearLayout(this@FloatingBubbleService).apply {
                orientation = LinearLayout.VERTICAL
                background = cardBg
                elevation = 12 * density
                setPadding(pad, pad, pad, pad)
            }

            val titleView = TextView(this@FloatingBubbleService).apply {
                text = "زبان دیکته"
                setTextColor(hd.textSecondary.toArgb())
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                setPadding((8 * density).toInt(), 0, 0, (8 * density).toInt())
            }
            listLayout.addView(titleView)

            // Quick dictation-language switch on the bubble card: Persian (default)
            // or Azerbaijani Turkish in Perso-Arabic script. Switching is refused
            // mid-recording so a take is never corrupted.
            val currentLang = ir.tipstopnetwork.tipvoice.data.DictationLanguageSwitch
                .currentCode(settings.profiles, settings.activeProfileId)
            listOf(
                "fa" to "فارسی",
                "az" to "ترکی آذربایجانی (خط فارسی)",
                "auto" to "خودکار فارسی/آذربایجانی",
            ).forEach { (code, label) ->
                val selected = if (code == "auto") {
                    settings.dictationLanguageMode == DictationLanguageMode.AUTO_FA_AZ
                } else {
                    settings.dictationLanguageMode != DictationLanguageMode.AUTO_FA_AZ && code == currentLang
                }
                val row = TextView(this@FloatingBubbleService).apply {
                    text = if (selected) "✓ $label" else "   $label"
                    setTextColor(if (selected) hd.textPrimary.toArgb() else hd.textSecondary.toArgb())
                    if (selected) typeface = android.graphics.Typeface.DEFAULT_BOLD
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
                    setPadding((8 * density).toInt(), (10 * density).toInt(), (16 * density).toInt(), (10 * density).toInt())
                    setOnClickListener {
                        dismissProfilePicker()
                        if (currentState == BubbleState.RECORDING) {
                            showToast("وسط ضبط زبان عوض نمی‌شود؛ اول ضبط را تمام کن.")
                            return@setOnClickListener
                        }
                        serviceScope.launch {
                            val store = (application as TipVoiceApp).packStore
                            fun installed(packId: String) = store.statusOf(packId) is
                                ir.tipstopnetwork.tipvoice.engine.PackStatus.Installed
                            if (code == "auto") {
                                // Automatic needs both packs; say so instead of silently guessing.
                                val faOk = installed(ir.tipstopnetwork.tipvoice.data.DictationLanguageSwitch.PERSIAN_PACK_ID)
                                val azOk = installed(ir.tipstopnetwork.tipvoice.data.DictationLanguageSwitch.AZERBAIJANI_PACK_ID)
                                if (!faOk || !azOk) {
                                    showToast("حالت خودکار هر دو پک فارسی و آذربایجانی را می‌خواهد؛ اول پکِ نیست را دانلود کن.")
                                    openLanguagePacks()
                                } else {
                                    repo.setDictationLanguageMode(DictationLanguageMode.AUTO_FA_AZ)
                                    showToast("زبان دیکته: $label")
                                }
                                return@launch
                            }
                            val profile = repo.setDictationLanguage(code)
                            val packId = ir.tipstopnetwork.tipvoice.data.DictationLanguageSwitch.packFor(code)
                            if (profile != null && !installed(packId)) {
                                showToast("زبان انتخاب شد؛ اول پکش را دانلود کن.")
                                openLanguagePacks()
                            } else {
                                showToast("زبان دیکته: $label")
                            }
                        }
                    }
                }
                listLayout.addView(row)
            }

            profiles.filter { it.enabled }.forEach { profile: ServerProfile ->
                val isSelected = profile.id == settings.activeProfile?.id
                val itemView = TextView(this@FloatingBubbleService).apply {
                    val lang = ir.tipstopnetwork.tipvoice.data.Languages.summary(profile.languageCodes)
                    text = if (isSelected) "✓ ${profile.name}  ·  $lang" else "   ${profile.name}  ·  $lang"
                    setTextColor(if (isSelected) hd.textPrimary.toArgb() else hd.textSecondary.toArgb())
                    if (isSelected) typeface = android.graphics.Typeface.DEFAULT_BOLD
                    setOnTouchListener { v, ev ->
                        when (ev.actionMasked) {
                            MotionEvent.ACTION_DOWN -> v.animate().scaleX(0.96f).scaleY(0.96f).setDuration(80).start()
                            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> v.animate().scaleX(1f).scaleY(1f).setDuration(160).start()
                        }
                        false
                    }
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
                    setPadding((8 * density).toInt(), (10 * density).toInt(), (16 * density).toInt(), (10 * density).toInt())
                    setOnClickListener {
                        dismissProfilePicker()
                        serviceScope.launch {
                            repo.setActiveProfile(profile.id)
                            showToast("Profile: ${profile.name}")
                        }
                    }
                }
                listLayout.addView(itemView)
            }

            val cancelView = TextView(this@FloatingBubbleService).apply {
                text = "Cancel"
                setTextColor(hd.textTertiary.toArgb())
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                setPadding((8 * density).toInt(), (10 * density).toInt(), (8 * density).toInt(), (4 * density).toInt())
                setOnClickListener { dismissProfilePicker() }
            }
            listLayout.addView(cancelView)

            val pickerParams = WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.CENTER
            }

            listLayout.setOnTouchListener { _, event ->
                if (event.actionMasked == MotionEvent.ACTION_OUTSIDE) {
                    dismissProfilePicker()
                    true
                } else {
                    false
                }
            }

            profilePickerView = listLayout
            listLayout.alpha = 0f
            listLayout.scaleX = 0.92f
            listLayout.scaleY = 0.92f
            runCatching { wm.addView(listLayout, pickerParams) }
            listLayout.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(220)
                .setInterpolator(android.view.animation.OvershootInterpolator(1.4f)).start()
        }
    }

    private fun dismissProfilePicker() {
        val view = profilePickerView ?: return
        runCatching { windowManager?.removeView(view) }
        profilePickerView = null
    }

    private fun observeSettingsAndFocus() {
        val repo = (application as TipVoiceApp).settingsRepository
        visibilityJob?.cancel()
        visibilityJob = serviceScope.launch {
            combine(
                repo.settingsFlow,
                TipVoiceAccessibilityService.isConnected,
                TipVoiceAccessibilityService.isKeyboardVisible,
                TipVoiceAccessibilityService.isSensitiveFocused,
                bubbleStateFlow
            ) { settings, a11yConnected, keyboardVisible, sensitiveFocused, bubbleState ->
                FocusSnapshot(settings, a11yConnected, keyboardVisible, sensitiveFocused, bubbleState)
            }.combine(TipVoiceAccessibilityService.isEditableFocused) { snap, editableFocused ->
                snap to editableFocused
            }.collect { (snap, editableFocused) ->
                val settings = snap.settings
                val keyboardVisible = snap.keyboardVisible
                TipVoiceAccessibilityService.protectSensitive = settings.protectSensitiveFields
                val newName = settings.activeProfile?.name.orEmpty()
                val heading = ProfileRouting.notificationTitle(getString(R.string.app_name), settings)
                if (newName != activeProfileName || heading != notificationHeading) {
                    activeProfileName = newName
                    notificationHeading = heading
                    if (snap.bubbleState == BubbleState.IDLE) {
                        updateNotification(getString(R.string.notification_text))
                    }
                }
                if (sessionHide.onKeyboardVisibleChanged(keyboardVisible)) {
                    LiveLog.add("bubble", "bubble-restored-next-keyboard")
                }

                // Keyboard edges: closing collects bubble + preview and ends any recording
                // safely; opening may auto-start only if Armin enabled that setting (default
                // off — tap-to-start). The gate guarantees one start per keyboard session.
                val keyboardJustClosed = prevKeyboardVisible && !keyboardVisible
                val shouldAutoStart = autoGate.onKeyboardVisibleChanged(
                    keyboardVisible = keyboardVisible,
                    autoStartEnabled = settings.autoStartOnKeyboard,
                    bubbleEnabled = settings.bubbleEnabled,
                    sessionHidden = sessionHide.hidden,
                    sensitiveFocused = snap.sensitiveFocused,
                    isIdle = snap.bubbleState == BubbleState.IDLE,
                )
                prevKeyboardVisible = keyboardVisible
                if (keyboardJustClosed) {
                    LiveLog.add(
                        "bubble",
                        "keyboard-closed collect package=${TipVoiceAccessibilityService.focusedPackage.value}"
                    )
                    endRecordingForHide("keyboard-closed")
                    stopLivePreview()
                }
                if (shouldAutoStart && editableFocused) {
                    LiveLog.add("dictation", "auto-start-keyboard")
                    startRecording()
                }

                val visible = BubbleVisibility.shouldShow(
                    keyboardVisible = keyboardVisible,
                    accessibilityConnected = snap.a11yConnected,
                    autoHide = settings.autoHideBubble,
                    sensitiveFocused = snap.sensitiveFocused,
                    protectSensitive = settings.protectSensitiveFields,
                    isIdle = snap.bubbleState == BubbleState.IDLE,
                    sessionHidden = sessionHide.hidden,
                    recentActivity = android.os.SystemClock.elapsedRealtime() < recentActivityUntilMs,
                    editableFocused = editableFocused,
                )
                val wasVisible = bubbleView?.visibility == View.VISIBLE
                bubbleView?.visibility = if (visible) View.VISIBLE else View.GONE
                if (!visible) stopLivePreview()
                if (wasVisible != visible) {
                    LiveLog.add(
                        "bubble",
                        "visible=$visible keyboard=$keyboardVisible editableFocused=$editableFocused " +
                            "package=${TipVoiceAccessibilityService.focusedPackage.value} " +
                            "a11y=${snap.a11yConnected} sensitive=${snap.sensitiveFocused} " +
                            "autoHide=${settings.autoHideBubble} sessionHidden=${sessionHide.hidden}"
                    )
                }
                // Pending insert (0.1.17): focus/keyboard returning to the package
                // the dictation started in retries automatically — the 0.1.15
                // witness sat on the card after the user came back to Messages.
                if (pendingState != null && snap.bubbleState == BubbleState.IDLE) {
                    maybeRetryPendingOnFocus(
                        editableFocused = editableFocused,
                        sensitiveFocused = snap.sensitiveFocused,
                    )
                }
                if (snap.bubbleState == BubbleState.IDLE) {
                    // Readiness is the normal state: model loaded and next live session
                    // pre-created before any tap, refreshed whenever settings/profile change.
                    warmEngineFor(settings)
                }
                applyAppearance(settings.bubble)
                holdToTalk = settings.holdToTalk
                bubbleControls = settings.bubbleControls
                if (settings.enabledProfiles.size != enabledProfileCount) {
                    enabledProfileCount = settings.enabledProfiles.size
                    updateNotification(getString(R.string.notification_text))
                }
            }
        }
    }

    private data class FocusSnapshot(
        val settings: ir.tipstopnetwork.tipvoice.data.AppSettings,
        val a11yConnected: Boolean,
        val keyboardVisible: Boolean,
        val sensitiveFocused: Boolean,
        val bubbleState: BubbleState,
    )

    /**
     * Keyboard closed or bubble hidden mid-recording: real speech is finalised and inserted,
     * an empty take is cancelled with no insert. Never leaves a recording running unseen.
     */
    private fun endRecordingForHide(reason: String) {
        if (currentState != BubbleState.RECORDING) return
        val hasSpeech = audioRecorder.hasSpeechDetected || lastLiveText.isNotBlank()
        when (autoGate.closeAction(isRecording = true, hasSpeech = hasSpeech)) {
            AutoDictationGate.CloseAction.FINALIZE -> {
                LiveLog.add("dictation", "finalize reason=$reason hasSpeech=true")
                stopRecordingAndTranscribe(reason)
            }
            AutoDictationGate.CloseAction.CANCEL -> {
                LiveLog.add("dictation", "cancel reason=$reason hasSpeech=false")
                cancelEmptyRecording()
            }
            AutoDictationGate.CloseAction.NONE -> Unit
        }
    }

    /** Discards the current take: no final pass, no insert, preview card collected. */
    private fun cancelEmptyRecording() {
        if (currentState != BubbleState.RECORDING) return
        stopSessionTimer()
        stopLivePreview()
        audioRecorder.stopAndGetPcm()
        setBubbleState(BubbleState.IDLE)
    }

    /** Resize the overlay window around its centre so the droplet does not jump when the size changes. */
    private fun applyAppearance(appearance: BubbleAppearance) {
        val view = bubbleView ?: return
        val params = layoutParams ?: return
        val density = resources.displayMetrics.density
        view.setAppearance(appearance)
        val newW = (BubbleView.WINDOW_W_DP * appearance.sizeScale * density).toInt()
        val newH = (BubbleView.WINDOW_H_DP * appearance.sizeScale * density).toInt()
        if (newW != params.width || newH != params.height) {
            params.x += (params.width - newW) / 2
            params.y += (params.height - newH) / 2
            params.width = newW
            params.height = newH
            runCatching { windowManager?.updateViewLayout(view, params) }
        }
    }

    private fun onBubbleTapped() {
        dismissProfilePicker()
        when (currentState) {
            BubbleState.IDLE -> startRecording()
            BubbleState.RECORDING -> stopRecordingAndTranscribe("manual-tap")
            BubbleState.PROCESSING -> Unit
        }
    }

    private fun openLanguagePacks() {
        startActivity(
            Intent(this, ir.tipstopnetwork.tipvoice.MainActivity::class.java)
                .setAction(DictationStart.ACTION_OPEN_PACKS)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        )
    }

    private fun startRecording() {
        autoGate.noteManualStart()
        serviceScope.launch {
            val settings = (application as TipVoiceApp).settingsRepository.getSettings()
            val blocked = DictationStart.blockedReason(settings)
            if (blocked != null) {
                LiveLog.add("dictation", "start blocked: pack/profile not ready")
                showToast(blocked)
                openLanguagePacks()
                return@launch
            }

            if (settings.protectSensitiveFields && TipVoiceAccessibilityService.isSensitiveFocused.value) {
                LiveLog.add("dictation", "start blocked: sensitive field")
                showToast("در فیلد رمز یا کد، دیکته انجام نمی‌شود.")
                return@launch
            }
            // Remember the field now, while the keyboard is up: by insert time Android may no
            // longer report an input-focused node (the 0.1.1 insert failure).
            TipVoiceAccessibilityService.captureTarget("record-start")
            recordingTargetPackage = TipVoiceAccessibilityService.focusedPackage.value
                ?: TipVoiceAccessibilityService.getFocusedPackage()
            // A pending card survives a new dictation (0.1.17): it closes only on
            // successful insert or the user's explicit dismiss, never silently.
            if (pendingState != null) {
                LiveLog.add("insert", "pending kept across new dictation chars=${pendingText.length}")
            }
            capturedSelectionForCommand = TipVoiceAccessibilityService.getSelectedText()

            // Live preview only when the active profile transcribes on-device. Started before the recorder so
            // its queued session setup precedes the first audio chunk; failure just means no preview card.
            if (settings.dictationLanguageMode == DictationLanguageMode.AUTO_FA_AZ) {
                val store = (application as TipVoiceApp).packStore
                val faOk = store.statusOf(ir.tipstopnetwork.tipvoice.data.DictationLanguageSwitch.PERSIAN_PACK_ID) is
                    ir.tipstopnetwork.tipvoice.engine.PackStatus.Installed
                val azOk = store.statusOf(ir.tipstopnetwork.tipvoice.data.DictationLanguageSwitch.AZERBAIJANI_PACK_ID) is
                    ir.tipstopnetwork.tipvoice.engine.PackStatus.Installed
                if (!faOk || !azOk) {
                    showToast("حالت خودکار هر دو پک فارسی و آذربایجانی را می‌خواهد؛ اول پکِ نیست را دانلود کن.")
                    openLanguagePacks()
                    return@launch
                }
            }
            val activeProfile = settings.activeProfile
            // Automatic mode: live preview is provisional, in the prior language.
            recordingAzerbaijani = if (settings.dictationLanguageMode == DictationLanguageMode.AUTO_FA_AZ) {
                settings.autoLanguagePrior == "az"
            } else {
                activeProfile?.languageCodes == setOf("az")
            }
            val engine = if (activeProfile != null && activeProfile.isOnDevice && activeProfile.packId.isNotEmpty() &&
                !audioRecorder.isRecording
            ) {
                (application as TipVoiceApp).onDeviceEngine
            } else {
                null
            }
            if (engine != null && activeProfile != null) {
                liveEngine = engine
                livePreviewActive = true
                val generation = ++liveGeneration
                engine.startLive(
                    activeProfile.packId, activeProfile.languageCodes,
                    onPreview = { text, stableChars ->
                        mainHandler.post {
                            if (livePreviewActive && generation == liveGeneration) {
                                showLivePreview(text, stableChars)
                            }
                        }
                    },
                    onHint = { hint -> audioRecorder.updateEndpointHint(hint) },
                )
            }

            recordingAutoFaAz = settings.dictationLanguageMode == DictationLanguageMode.AUTO_FA_AZ
            recordingPrior = if (settings.autoLanguagePrior == "az") "az" else "fa"
            recordingEnergyThreshold = settings.audio.energyThreshold
            speculativeSegments.clear()
            speculativeInFlight = false
            speculativeStartedAtMs = 0L
            val started = audioRecorder.start(
                scope = serviceScope,
                vadAutoStop = settings.vadAutoStopEnabled,
                trailingSilenceMs = settings.trailingSilenceMs,
                adaptiveEndpointEnabled = settings.adaptiveEndpointEnabled,
                autoLanguageMode = settings.dictationLanguageMode == DictationLanguageMode.AUTO_FA_AZ,
                tuning = settings.audio,
                onAutoStop = {
                    mainHandler.post {
                        if (currentState == BubbleState.RECORDING) {
                            // Silence endpoint: stop and insert automatically, no second tap needed.
                            stopRecordingAndTranscribe("auto-silence")
                        }
                    }
                },
                onError = { message ->
                    mainHandler.post {
                        stopLivePreview()
                        setBubbleState(BubbleState.IDLE)
                        showToast(message)
                    }
                },
                onChunk = if (engine != null) {
                    { pcm -> if (livePreviewActive) engine.pushLive(pcm) }
                } else {
                    null
                },
                onSilenceCheckpoint = { segment, from, to, silenceMs, speechMs ->
                    // Auto fa/az only: whole-decode both packs' next segment now,
                    // inside the silence wait, instead of after the endpoint.
                    launchSpeculativeSegment(segment, from, to, silenceMs, speechMs, kind = "silence")
                },
                onPeriodicCheckpoint = { segment, from, to, speechMs ->
                    // Long take (0.1.17): checkpoint segment at a stable pause or
                    // forced by speech length, so manual-tap is fast too.
                    launchSpeculativeSegment(segment, from, to, 0L, speechMs, kind = "periodic")
                },
                onSpeechResumed = {
                    // The silence segment covers past audio and stays valid; only
                    // the "this was the end" assumption is invalidated.
                    if (speculativeSegments.isNotEmpty()) {
                        LiveLog.add("asr", "speculative invalidated reason=speech-resumed segmentKept=true")
                    }
                }
            )
            if (started) {
                lastLiveText = ""; firstPreviewAtMs = 0L
                recordStartedAtMs = android.os.SystemClock.elapsedRealtime()
                LiveLog.add("dictation", "recording started profile=${activeProfile?.name.orEmpty()} pack=${activeProfile?.packId.orEmpty()}")
                setBubbleState(BubbleState.RECORDING)
                startSessionTimer(settings.sessionLimitSeconds)
            } else {
                stopLivePreview()
            }
        }
    }

    /**
     * Starts one speculative segment decode of BOTH packs (other first, then
     * prior — 0.1.18 whole-quality) on the separate speculative engine (never
     * queues behind the live session). Sequential on one engine thread with
     * both packs resident: witness decodes were 353-522 ms each, so the pair
     * fits inside the 1.5-1.9 s endpoint silence wait that starts at the
     * 600 ms checkpoint. Returns false when not applicable or a segment is
     * already in flight — the recorder then retries the periodic checkpoint
     * shortly, and the tail at the stop covers any gap by falling back to the
     * whole decode if coverage is broken.
     */
    private fun launchSpeculativeSegment(
        segment: ShortArray,
        fromSample: Int,
        toSample: Int,
        silenceMs: Long,
        speechMs: Long,
        kind: String,
    ): Boolean {
        if (!recordingAutoFaAz || speechMs < 900 || speculativeInFlight) return false
        if (toSample <= fromSample) return false
        val prior = recordingPrior
        val other = if (prior == "az") "fa" else "az"
        speculativeInFlight = true
        if (speculativeStartedAtMs == 0L) {
            speculativeStartedAtMs = android.os.SystemClock.elapsedRealtime()
        }
        val deferred = serviceScope.async(Dispatchers.Default) {
            try {
                listOf(
                    decodeSpeculativeSegment(
                        segment, fromSample, toSample, silenceMs, other,
                        ir.tipstopnetwork.tipvoice.data.DictationLanguageSwitch.packFor(other),
                    ),
                    decodeSpeculativeSegment(
                        segment, fromSample, toSample, silenceMs, prior,
                        ir.tipstopnetwork.tipvoice.data.DictationLanguageSwitch.packFor(prior),
                    ),
                )
            } finally {
                speculativeInFlight = false
            }
        }
        speculativeSegments.add(deferred)
        LiveLog.add(
            "asr",
            "speculative start kind=$kind codes=$other+$prior silenceMs=$silenceMs speechMs=$speechMs " +
                "segmentMs=${(toSample - fromSample) * 1000 / 16_000} segments=${speculativeSegments.size}"
        )
        return true
    }

    /** Decodes one checkpoint segment; a speechless segment is an empty success
     *  so merged coverage stays contiguous instead of forcing a whole decode. */
    private suspend fun decodeSpeculativeSegment(
        segment: ShortArray,
        fromSample: Int,
        toSample: Int,
        silenceMs: Long,
        code: String,
        packId: String,
    ): ir.tipstopnetwork.tipvoice.engine.SpeculativeAttempt {
        val vad = ir.tipstopnetwork.tipvoice.audio.SilenceGuard.evaluate(
            segment, energyThreshold = recordingEnergyThreshold,
        )
        val decodeStarted = System.currentTimeMillis()
        val result = if (!vad.hasSpeech) {
            ir.tipstopnetwork.tipvoice.network.SttResult.Success(
                text = "", latencyMs = 0, detectedLanguage = code,
                logpSum = 0.0, tokenCount = 0, wordCount = 0,
                audioMs = (toSample - fromSample) * 1000L / 16_000,
            )
        } else {
            (application as TipVoiceApp).speculativeEngine.transcribe(
                ir.tipstopnetwork.tipvoice.audio.WavEncoder.encodePcm16ToWav(vad.trimmedSamples),
                packId, setOf(code),
            )
        }
        return ir.tipstopnetwork.tipvoice.engine.SpeculativeAttempt(
            code = code, packId = packId, result = result,
            decodeMs = System.currentTimeMillis() - decodeStarted,
            startedAtSilenceMs = silenceMs,
            coveredFromSample = fromSample,
            coveredToSample = toSample,
        )
    }

    private var sessionTicker: Runnable? = null

    /** Warns one minute before the session limit, then stops and still transcribes what was recorded. */
    private fun startSessionTimer(limitSeconds: Int) {
        stopSessionTimer()
        val startedAt = android.os.SystemClock.elapsedRealtime()
        var warned = false
        val tick = object : Runnable {
            override fun run() {
                if (currentState != BubbleState.RECORDING) return
                val elapsed = ((android.os.SystemClock.elapsedRealtime() - startedAt) / 1000).toInt()
                when (SessionLimit.phase(elapsed, limitSeconds)) {
                    SessionLimit.Phase.STOP -> {
                        showToast("Session limit reached (${SessionLimit.format(limitSeconds)}). Transcribing what was recorded.")
                        stopRecordingAndTranscribe("session-limit")
                        return
                    }
                    SessionLimit.Phase.WARN -> if (!warned) {
                        warned = true
                        val left = SessionLimit.sanitize(limitSeconds) - elapsed
                        showToast("About ${SessionLimit.format(left.coerceAtLeast(0))} left in this session.")
                    }
                    SessionLimit.Phase.OK -> Unit
                }
                mainHandler.postDelayed(this, 1000L)
            }
        }
        sessionTicker = tick
        mainHandler.postDelayed(tick, 1000L)
    }

    private fun stopSessionTimer() {
        sessionTicker?.let { mainHandler.removeCallbacks(it) }
        sessionTicker = null
    }

    private fun stopRecordingAndTranscribe(reason: String = "manual") {
        if (currentState != BubbleState.RECORDING) return
        LiveLog.add("dictation", "stop reason=$reason insert=auto")
        stopSessionTimer()
        // Close the preview card, but keep the live session: finishing it is the incremental
        // final pass (commits already decoded the take; finish only re-decodes the open tail).
        val finishingEngine = detachLivePreviewForFinal()
        setBubbleState(BubbleState.PROCESSING)

        val packageSnapshot = TipVoiceAccessibilityService.getFocusedPackage()
        val selectionSnapshot = capturedSelectionForCommand
        capturedSelectionForCommand = null

        serviceScope.launch {
            val pcmSamples = audioRecorder.stopAndGetPcm()
            if (pcmSamples.isEmpty()) {
                finishingEngine?.cancelLive()
                setBubbleState(BubbleState.IDLE)
                showToast("No speech detected")
                return@launch
            }

            val repo = (application as TipVoiceApp).settingsRepository
            val settings = repo.getSettings()
            val finalStartedAt = android.os.SystemClock.elapsedRealtime()
            // Drain + finish the live session first; the pipeline reuses its transcript when
            // it provably covers the take, otherwise it decodes the whole recording.
            val liveFinal = finishingEngine?.finishLiveTranscript()
            if (liveFinal != null && liveFinal.text.isNotBlank()) lastLiveText = liveFinal.text
            // Speculative segments (0.1.17, both packs since 0.1.18): await
            // checkpoint decodes, decode only the tail since the last
            // checkpoint (both packs, small overlap so a boundary word
            // survives), merge per language. Manual tap and silence endpoint
            // take the same path. Any gap/failure -> null -> pipeline
            // whole-decodes that side after the endpoint.
            var speculative: ir.tipstopnetwork.tipvoice.engine.SpeculativeAttempt? = null
            var speculativePrior: ir.tipstopnetwork.tipvoice.engine.SpeculativeAttempt? = null
            var segmentAttempts: List<ir.tipstopnetwork.tipvoice.engine.SpeculativeAttempt> =
                emptyList()
            var tailDecodeMs = 0L
            if (recordingAutoFaAz && speculativeSegments.isNotEmpty()) {
                val segments = speculativeSegments.flatMap { it.await() }
                speculativeSegments.clear()
                val prior = recordingPrior
                val other = if (prior == "az") "fa" else "az"
                val lastTo = segments.maxOfOrNull { it.coveredToSample } ?: 0
                val overlapSamples = (ir.tipstopnetwork.tipvoice.engine
                    .SpeculativeCheckpointPolicy.TAIL_OVERLAP_MS * 16).toInt()
                val tailFrom = (lastTo - overlapSamples).coerceAtLeast(0)
                val all = if (segments.isNotEmpty() && pcmSamples.size > lastTo) {
                    val tailSegment = pcmSamples.copyOfRange(tailFrom, pcmSamples.size)
                    val tails = listOf(other, prior).map { code ->
                        decodeSpeculativeSegment(
                            tailSegment, tailFrom, pcmSamples.size, 0L, code,
                            ir.tipstopnetwork.tipvoice.data.DictationLanguageSwitch.packFor(code),
                        )
                    }
                    tailDecodeMs = tails.sumOf { it.decodeMs }
                    segments + tails
                } else {
                    segments
                }
                segmentAttempts = all
                speculative = ir.tipstopnetwork.tipvoice.engine.SpeculativeSegments
                    .merge(all.filter { it.code == other })
                speculativePrior = ir.tipstopnetwork.tipvoice.engine.SpeculativeSegments
                    .merge(all.filter { it.code == prior })
                if (speculative == null || speculativePrior == null) {
                    LiveLog.add(
                        "asr",
                        "speculative merge failed segments=${all.size} " +
                            "otherHit=${speculative != null} priorHit=${speculativePrior != null} " +
                            "fallback=whole-decode"
                    )
                }
            }
            val speculativeSavedMs = listOfNotNull(speculative, speculativePrior)
                .sumOf { it.decodeMs }.let { (it - tailDecodeMs).coerceAtLeast(0) }
            if (recordingAutoFaAz) {
                LiveLog.add(
                    "asr",
                    "speculative=${if (speculative != null && speculativePrior != null) "hit" else "miss"} " +
                        "stopReason=$reason segments=${speculative?.segmentCount ?: 0} " +
                        "priorSegments=${speculativePrior?.segmentCount ?: 0} " +
                        "tailDecodeMs=$tailDecodeMs savedMs=$speculativeSavedMs finalPassSoFarMs=" +
                        "${android.os.SystemClock.elapsedRealtime() - finalStartedAt}"
                )
            }
            val pipelineStartedAt = android.os.SystemClock.elapsedRealtime()
            var result = pipeline.processPcm(
                pcmSamples = pcmSamples,
                settings = settings,
                selectedTextForCommand = selectionSnapshot,
                appPackage = packageSnapshot,
                secretsFor = { repo.loadSecrets(it) },
                liveFinal = liveFinal,
                speculative = speculative,
                speculativePrior = speculativePrior,
                speculativeSegments = segmentAttempts
            )

            val finalMs = android.os.SystemClock.elapsedRealtime() - finalStartedAt
            // Final pass must never erase a good live transcript: empty/short final falls back to cleaned live text.
            val liveGuarded = ir.tipstopnetwork.tipvoice.text.TranscriptGuard.clean(
                lastLiveText, settings.effectiveLanguages, settings.transcriptGuard
            )
            val liveCleaned = if (recordingAzerbaijani) {
                ir.tipstopnetwork.tipvoice.text.AzerbaijaniText.convert(liveGuarded)
            } else {
                ir.tipstopnetwork.tipvoice.text.PersianTextCleaner.clean(liveGuarded)
            }
            val finalChars = (result as? PipelineResult.Success)?.finalText?.length ?: 0
            // Automatic fa/az: the live text is provisional prior-language text and must
            // never override the dual-decode winner. It only rescues a failed pipeline.
            val autoMode = settings.dictationLanguageMode == DictationLanguageMode.AUTO_FA_AZ
            val chosen = if (autoMode && result is PipelineResult.Success) {
                result.finalText
            } else {
                ir.tipstopnetwork.tipvoice.text.FinalTextChoice.choose(
                    (result as? PipelineResult.Success)?.finalText.orEmpty(), liveCleaned
                )
            }
            if (chosen != (result as? PipelineResult.Success)?.finalText && chosen.isNotBlank()) {
                LiveLog.add("dictation", "final fallback to live text finalChars=$finalChars liveChars=${liveCleaned.length}")
                result = PipelineResult.Success(chosen, lastLiveText, chosen, finalMs, cleanupUsedFallback = true)
            }
            LiveLog.add("metrics", "recordMs=${finalStartedAt - recordStartedAtMs} finalPassMs=$finalMs pipelineMs=${android.os.SystemClock.elapsedRealtime() - pipelineStartedAt} liveChars=${lastLiveText.length} result=${result.javaClass.simpleName}")
            recentActivityUntilMs = android.os.SystemClock.elapsedRealtime() + 2_000L
            setBubbleState(BubbleState.IDLE)

            when (result) {
                is PipelineResult.NoSpeech -> {
                    showToast("No speech detected")
                }

                is PipelineResult.Error -> {
                    bubbleView?.flash(BubbleView.Visual.ERROR)
                    showToast(result.message)
                }

                is PipelineResult.Success -> {
                    // Next dictation's live preview starts in the detected language.
                    if (autoMode) {
                        result.detectedLanguageCode?.let { repo.setAutoLanguagePrior(it) }
                    }
                    val insertStartedAt = android.os.SystemClock.elapsedRealtime()
                    val outcome = TipVoiceAccessibilityService.insertText(result.finalText)
                    val insertMs = android.os.SystemClock.elapsedRealtime() - insertStartedAt
                    LastDictationDebugStore.update(
                        LastDictationDebug(
                            rawChars = result.rawText.length,
                            cleanedChars = result.textAfterCleanup.length,
                            insertedChars = if (outcome.inserted) result.finalText.length else 0,
                            nodeInfo = outcome.nodeInfo
                        )
                    )

                    if (outcome.inserted && settings.historyEnabled) {
                        (application as TipVoiceApp).historyStore.add(result.finalText)
                    }
                    LiveLog.add(
                        "metrics",
                        "insertMs=$insertMs finalPassMs=$finalMs " +
                            "speechEndToInsertEstMs=${audioRecorder.lastSpeechToStopMs + finalMs + insertMs}"
                    )
                    LiveLog.add("dictation", "inserted=${outcome.inserted} path=${outcome.nodeInfo?.insertionPath.orEmpty()} chars=${result.finalText.length}")
                    bubbleView?.flash(if (outcome.inserted) BubbleView.Visual.DONE else BubbleView.Visual.ERROR)
                    if (!outcome.inserted) {
                        // Never lose the text: keep it on a card with retry/copy. The accessibility
                        // service already used the clipboard only as the logged last resort.
                        if (ir.tipstopnetwork.tipvoice.text.InsertionTarget.shouldKeepPending(
                                outcome.inserted, result.finalText
                            )
                        ) {
                            showPendingCard(result.finalText, recordingTargetPackage)
                        }
                        showToast(outcome.failureReason ?: "درج نشد؛ متن روی کارت ماند.")
                    } else if (result.cleanupUsedFallback) {
                        showToast("Cleanup timed out; inserted raw transcript.")
                    }
                }
            }
            // Readiness for the next tap, prepared after insertion so it never delays this one.
            warmEngineFor(repo.getSettings())
        }
    }

    /**
     * Warms the active on-device profile; in automatic fa/az mode also loads the other
     * pack's handle (no second live session) so the final dual decode is not cold.
     */
    private fun warmEngineFor(settings: ir.tipstopnetwork.tipvoice.data.AppSettings) {
        val engine = (application as TipVoiceApp).onDeviceEngine
        settings.activeProfile?.takeIf { it.isOnDevice && it.packId.isNotEmpty() }?.let {
            engine.warmUp(it.packId, it.languageCodes)
        }
        if (settings.dictationLanguageMode == DictationLanguageMode.AUTO_FA_AZ) {
            val otherPack = if (settings.autoLanguagePrior == "az") {
                ir.tipstopnetwork.tipvoice.data.DictationLanguageSwitch.PERSIAN_PACK_ID
            } else {
                ir.tipstopnetwork.tipvoice.data.DictationLanguageSwitch.AZERBAIJANI_PACK_ID
            }
            engine.warmPackOnly(otherPack)
            // Speculative whole decodes of BOTH packs run on their own engine
            // (0.1.17 other, 0.1.18 prior too); keep both handles resident.
            val priorPack = if (settings.autoLanguagePrior == "az") {
                ir.tipstopnetwork.tipvoice.data.DictationLanguageSwitch.AZERBAIJANI_PACK_ID
            } else {
                ir.tipstopnetwork.tipvoice.data.DictationLanguageSwitch.PERSIAN_PACK_ID
            }
            (application as TipVoiceApp).speculativeEngine.warmPackOnly(otherPack)
            (application as TipVoiceApp).speculativeEngine.warmPackOnly(priorPack)
        }
    }

    private fun setBubbleState(state: BubbleState) {
        currentState = state
        bubbleStateFlow.value = state
        if (BubbleControlsPlacement.visible(bubbleControls, holdToTalk, state == BubbleState.RECORDING)) {
            showRecordingControls()
        } else {
            hideRecordingControls()
        }
        when (state) {
            BubbleState.IDLE -> {
                bubbleView?.setVisual(BubbleView.Visual.IDLE, haptic = false)
                updateNotification(getString(R.string.notification_text))
            }

            BubbleState.RECORDING -> {
                bubbleView?.setVisual(BubbleView.Visual.RECORDING)
                updateNotification(getString(R.string.notification_recording))
            }

            BubbleState.PROCESSING -> {
                bubbleView?.setVisual(BubbleView.Visual.PROCESSING)
                updateNotification(getString(R.string.notification_processing))
            }
        }
    }

    /** Stops recording and throws the audio away. Nothing is sent to the server. */
    private fun cancelRecording() {
        if (currentState != BubbleState.RECORDING) return
        stopSessionTimer()
        stopLivePreview()
        audioRecorder.stopAndGetPcm()
        capturedSelectionForCommand = null
        setBubbleState(BubbleState.IDLE)
        showToast("Dictation cancelled")
    }

    private fun roundButton(label: String, description: String, fill: Int, textColor: Int, onClick: () -> Unit): TextView {
        val density = resources.displayMetrics.density
        val size = (44 * density).toInt()
        return TextView(this).apply {
            text = label
            contentDescription = description
            gravity = Gravity.CENTER
            setTextColor(textColor)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(fill) }
            elevation = 6 * density
            layoutParams = LinearLayout.LayoutParams(size, size).apply { marginStart = (4 * density).toInt(); marginEnd = (4 * density).toInt() }
            setOnClickListener { onClick() }
        }
    }

    private fun showRecordingControls() {
        if (controlsView != null) return
        val wm = windowManager ?: return
        val bubbleParams = layoutParams ?: return
        val density = resources.displayMetrics.density
        val night = (resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
            android.content.res.Configuration.UI_MODE_NIGHT_YES
        val hd = if (night) HdColors.Dark else HdColors.Light
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(roundButton("✕", "Cancel dictation", hd.surfaceHigh.toArgb(), hd.textPrimary.toArgb()) { cancelRecording() })
            addView(roundButton("✓", "Finish and insert", hd.accent.toArgb(), hd.onAccent.toArgb()) { stopRecordingAndTranscribe("controls") })
        }
        val dm = resources.displayMetrics
        val w = (96 * density).toInt()
        val h = (44 * density).toInt()
        val spot = BubbleControlsPlacement.place(
            bubbleParams.x, bubbleParams.y, bubbleParams.width, bubbleParams.height, w, h, dm.widthPixels, dm.heightPixels
        )
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = spot.x
            y = spot.y
        }
        controlsView = row
        runCatching { wm.addView(row, params) }.onFailure { controlsView = null }
    }

    private fun hideRecordingControls() {
        val v = controlsView ?: return
        runCatching { windowManager?.removeView(v) }
        controlsView = null
    }

    /**
     * Card holding dictated text whose automatic insert failed, with «درج دوباره» and «کپی متن».
     * The text itself is shown only here (the user's own dictation); it never goes to the log.
     */
    private fun showPendingCard(newText: String, targetPackage: String?) {
        // Never lose an earlier pending text: a second failed insert appends.
        val previous = pendingState?.takeIf {
            it.status == ir.tipstopnetwork.tipvoice.text.PendingInsertState.Status.ACTIVE
        }
        val text = if (previous != null && previous.text.isNotBlank() && previous.text != newText) {
            previous.text + "\n" + newText
        } else {
            newText
        }
        dismissPendingCard()
        pendingText = text
        pendingState = ir.tipstopnetwork.tipvoice.text.PendingInsertState(
            text = text,
            targetPackage = targetPackage ?: previous?.targetPackage,
            createdAtMs = android.os.SystemClock.elapsedRealtime(),
        )
        val wm = windowManager ?: return
        val density = resources.displayMetrics.density
        val night = (resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
            android.content.res.Configuration.UI_MODE_NIGHT_YES
        val hd = if (night) HdColors.Dark else HdColors.Light
        val pad = (14 * density).toInt()

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 20 * density
                setColor(hd.chrome.toArgb())
                setStroke((1 * density).toInt(), hd.glassBorderTop.toArgb())
            }
            elevation = 12 * density
            setPadding(pad, pad, pad, pad)
        }
        card.addView(TextView(this).apply {
            this.text = "درج نشد؛ متن گم نشده است:"
            setTextColor(hd.textSecondary.toArgb())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
        })
        card.addView(TextView(this).apply {
            this.text = text
            setTextColor(hd.textPrimary.toArgb())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            maxLines = 4
            ellipsize = android.text.TextUtils.TruncateAt.END
            setPadding(0, (6 * density).toInt(), 0, (10 * density).toInt())
        })
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        fun actionButton(label: String, primary: Boolean, onClick: () -> Unit) = TextView(this).apply {
            this.text = label
            gravity = Gravity.CENTER
            setTextColor(if (primary) hd.onAccent.toArgb() else hd.textPrimary.toArgb())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 14 * density
                setColor(if (primary) hd.accent.toArgb() else hd.surfaceHigh.toArgb())
            }
            setPadding((16 * density).toInt(), (10 * density).toInt(), (16 * density).toInt(), (10 * density).toInt())
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { marginEnd = (8 * density).toInt() }
            setOnClickListener { onClick() }
        }
        row.addView(actionButton("درج دوباره", primary = true) { retryPendingInsert() })
        row.addView(actionButton("کپی متن", primary = false) {
            val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            clipboard?.setPrimaryClip(ClipData.newPlainText("TipVoice dictation", pendingText))
            LiveLog.add("insert", "pending text copied by user chars=${pendingText.length}")
            showToast("متن کپی شد؛ هرجا خواستی بچسبان.")
        })
        row.addView(actionButton("بستن", primary = false) { dismissPendingCard() })
        card.addView(row)

        val cardWidth = minOf(
            (340 * density).toInt(),
            resources.displayMetrics.widthPixels - (32 * density).toInt()
        ).coerceAtLeast((220 * density).toInt())
        val params = WindowManager.LayoutParams(
            cardWidth,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            y = (120 * density).toInt()
        }
        pendingCardView = card
        runCatching { wm.addView(card, params) }.onFailure { pendingCardView = null }
        LiveLog.add("insert", "pending card shown chars=${text.length} targetPackage=${pendingState?.targetPackage}")
        schedulePendingAutoRetry(text)
    }

    /**
     * Immediate automatic retries after a failed insert, gated by
     * [ir.tipstopnetwork.tipvoice.text.PendingInsertPolicy]: never into a
     * launcher/system UI/sensitive field or a different app than the dictation
     * target. After these fast rounds, focus returning to the target package
     * retries again (maybeRetryPendingOnFocus); the card stays until success
     * or the user's explicit dismiss.
     */
    private fun schedulePendingAutoRetry(text: String) {
        pendingRetryJob?.cancel()
        pendingRetryJob = serviceScope.launch {
            for (waitMs in ir.tipstopnetwork.tipvoice.text.InsertionTarget.PENDING_AUTO_RETRY_DELAYS_MS) {
                kotlinx.coroutines.delay(waitMs)
                if (pendingText != text) return@launch
                if (attemptPendingAutoInsert(reason = "immediate")) return@launch
            }
        }
    }

    /** Focus/keyboard returned: auto-retry pending text into its target package. */
    private fun maybeRetryPendingOnFocus(editableFocused: Boolean, sensitiveFocused: Boolean) {
        val state = pendingState ?: return
        val decision = ir.tipstopnetwork.tipvoice.text.PendingInsertPolicy.decide(
            state = state,
            focusedPackage = TipVoiceAccessibilityService.focusedPackage.value,
            editableFocused = editableFocused,
            sensitiveFocused = sensitiveFocused,
            ownPackage = packageName,
            nowMs = android.os.SystemClock.elapsedRealtime(),
        )
        if (decision != ir.tipstopnetwork.tipvoice.text.PendingInsertPolicy.Decision.RETRY) return
        serviceScope.launch { attemptPendingAutoInsert(reason = "focus-return") }
    }

    /** One policy-gated automatic pending attempt. True when inserted. */
    private suspend fun attemptPendingAutoInsert(reason: String): Boolean {
        val state = pendingState ?: return false
        if (pendingRetryInFlight || currentState != BubbleState.IDLE) return false
        val decision = ir.tipstopnetwork.tipvoice.text.PendingInsertPolicy.decide(
            state = state,
            focusedPackage = TipVoiceAccessibilityService.focusedPackage.value,
            editableFocused = TipVoiceAccessibilityService.isEditableFocused.value,
            sensitiveFocused = TipVoiceAccessibilityService.isSensitiveFocused.value,
            ownPackage = packageName,
            nowMs = android.os.SystemClock.elapsedRealtime(),
        )
        if (decision != ir.tipstopnetwork.tipvoice.text.PendingInsertPolicy.Decision.RETRY) {
            LiveLog.add(
                "insert",
                "pending auto-retry skipped reason=$reason decision=${decision.name.lowercase()} " +
                    "attempts=${state.autoAttempts} chars=${state.text.length}"
            )
            return false
        }
        pendingRetryInFlight = true
        try {
            TipVoiceAccessibilityService.captureTarget("pending-auto-retry")
            val startedAt = android.os.SystemClock.elapsedRealtime()
            val outcome = TipVoiceAccessibilityService.insertText(state.text)
            if (pendingState !== state && pendingText != state.text) return outcome.inserted
            val updated = ir.tipstopnetwork.tipvoice.text.PendingInsertPolicy
                .onAutoAttempt(state, outcome.inserted, android.os.SystemClock.elapsedRealtime())
            pendingState = updated
            LiveLog.add(
                "insert",
                "pending auto-retry reason=$reason inserted=${outcome.inserted} " +
                    "attempts=${updated.autoAttempts} insertMs=" +
                    "${android.os.SystemClock.elapsedRealtime() - startedAt} chars=${state.text.length}"
            )
            if (outcome.inserted) {
                onPendingInserted(state.text)
                return true
            }
            return false
        } finally {
            pendingRetryInFlight = false
        }
    }

    private fun onPendingInserted(text: String) {
        dismissPendingCard()
        bubbleView?.flash(BubbleView.Visual.DONE)
        showToast("درج شد.")
        serviceScope.launch {
            val settings = (application as TipVoiceApp).settingsRepository.getSettings()
            if (settings.historyEnabled) (application as TipVoiceApp).historyStore.add(text)
        }
    }

    private fun retryPendingInsert() {
        val text = pendingText
        if (text.isBlank() || pendingRetryInFlight) return
        // Manual tap = the user's confirmation, also for a different app than
        // the original target. Launcher/system UI still never receives it.
        val focusedPackage = TipVoiceAccessibilityService.focusedPackage.value
        if (ir.tipstopnetwork.tipvoice.text.PendingInsertPolicy
                .isBlockedPackage(focusedPackage, packageName) &&
            focusedPackage != null
        ) {
            showToast("اول به برنامه‌ای که متن را می‌خواهی برگرد، بعد «درج دوباره» را بزن.")
            LiveLog.add("insert", "pending manual retry blocked package=$focusedPackage chars=${text.length}")
            return
        }
        TipVoiceAccessibilityService.captureTarget("pending-retry")
        pendingRetryInFlight = true
        serviceScope.launch {
            try {
                val startedAt = android.os.SystemClock.elapsedRealtime()
                val outcome = TipVoiceAccessibilityService.insertText(text)
                pendingState?.let {
                    pendingState = ir.tipstopnetwork.tipvoice.text.PendingInsertPolicy
                        .onManualResult(it, outcome.inserted)
                }
                LiveLog.add(
                    "insert",
                    "pending retry inserted=${outcome.inserted} insertMs=" +
                        "${android.os.SystemClock.elapsedRealtime() - startedAt} chars=${text.length}"
                )
                if (outcome.inserted) {
                    onPendingInserted(text)
                } else {
                    showToast("باز هم درج نشد؛ روی فیلد متن بزن و دوباره «درج دوباره» را بزن.")
                }
            } finally {
                pendingRetryInFlight = false
            }
        }
    }

    private fun dismissPendingCard() {
        pendingRetryJob?.cancel()
        pendingRetryJob = null
        pendingState?.let {
            pendingState = ir.tipstopnetwork.tipvoice.text.PendingInsertPolicy.onDismiss(it)
        }
        pendingState = null
        val view = pendingCardView ?: run { pendingText = ""; return }
        runCatching { windowManager?.removeView(view) }
        pendingCardView = null
        pendingText = ""
    }

    /**
     * Shows/updates the live-preview card: RTL, last few lines only, brand-dark surface. Not touchable, so it
     * never blocks the bubble, the keyboard or the target field. Main thread only.
     */
    private fun showLivePreview(rawText: String, rawStableChars: Int = rawText.length) {
        if (rawText.isBlank()) return
        lastLiveText = rawText
        // Azerbaijani live text is shown in Perso-Arabic script from the first partial.
        val text = if (recordingAzerbaijani) {
            ir.tipstopnetwork.tipvoice.text.AzerbaijaniText.convert(rawText)
        } else rawText
        val stableChars = if (recordingAzerbaijani) {
            ir.tipstopnetwork.tipvoice.text.AzerbaijaniText.convertedStableLength(rawText, rawStableChars)
        } else rawStableChars
        if (firstPreviewAtMs == 0L) {
            firstPreviewAtMs = android.os.SystemClock.elapsedRealtime()
            LiveLog.add("metrics", "firstLivePreviewMs=${firstPreviewAtMs - recordStartedAtMs}")
        }
        val wm = windowManager ?: return
        val density = resources.displayMetrics.density
        val cardWidth = minOf(
            (264 * density).toInt(),
            resources.displayMetrics.widthPixels - (32 * density).toInt()
        ).coerceAtLeast((160 * density).toInt())
        // Keep only the tail; maxLines + ellipsize-start shows the last lines of it.
        val shownStart = (text.length - LIVE_PREVIEW_MAX_CHARS).coerceAtLeast(0)
        val shown = text.substring(shownStart)
        // Stable head in primary text colour, still-revising tail muted (brand tokens), so
        // the card reads as progressively committed instead of one uncertain block.
        val stableInShown = (stableChars - shownStart).coerceIn(0, shown.length)
        val styled = android.text.SpannableString(shown).apply {
            if (stableInShown < shown.length) {
                setSpan(
                    android.text.style.ForegroundColorSpan(LIVE_PREVIEW_TAIL_COLOR),
                    stableInShown, shown.length,
                    android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
                )
            }
        }

        var view = livePreviewView
        if (view == null) {
            view = TextView(this).apply {
                layoutDirection = View.LAYOUT_DIRECTION_RTL
                textDirection = View.TEXT_DIRECTION_RTL
                textAlignment = View.TEXT_ALIGNMENT_VIEW_START
                gravity = Gravity.START
                setTextColor(LIVE_PREVIEW_TEXT_COLOR)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f)
                setLineSpacing(0f, 1.25f)
                maxLines = 3
                ellipsize = android.text.TextUtils.TruncateAt.START
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = 20 * density
                    setColor(LIVE_PREVIEW_BG_COLOR)
                    setStroke((1 * density).toInt(), LIVE_PREVIEW_BORDER_COLOR)
                }
                elevation = 12 * density
                setPadding(
                    (12 * density).toInt(), (8 * density).toInt(),
                    (12 * density).toInt(), (8 * density).toInt()
                )
            }
            val params = WindowManager.LayoutParams(
                cardWidth,
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
                PixelFormat.TRANSLUCENT
            ).apply { gravity = Gravity.TOP or Gravity.START }
            livePreviewView = view
            livePreviewParams = params
            view.text = styled
            positionLivePreview()
            runCatching { wm.addView(view, params) }.onFailure {
                livePreviewView = null
                livePreviewParams = null
            }
        } else {
            if (view.text.toString() != shown) view.text = styled
            livePreviewParams?.width = cardWidth
            positionLivePreview()
            livePreviewParams?.let { runCatching { wm.updateViewLayout(view, it) } }
        }
    }

    /** Places the preview card above the bubble (below it when the bubble sits near the top). Main thread only. */
    private fun positionLivePreview() {
        val view = livePreviewView ?: return
        val params = livePreviewParams ?: return
        val bubble = layoutParams ?: return
        val density = resources.displayMetrics.density
        val margin = (16 * density).toInt()
        val gap = (12 * density).toInt()
        view.measure(
            View.MeasureSpec.makeMeasureSpec(params.width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        )
        val cardHeight = view.measuredHeight
        val screenWidth = resources.displayMetrics.widthPixels
        // Hug the bubble's side of the screen instead of centring over the target text.
        val bubbleCentreX = bubble.x + bubble.width / 2
        params.x = if (bubbleCentreX < screenWidth / 2) {
            (bubble.x - (8 * density).toInt())
                .coerceIn(margin, (screenWidth - params.width - margin).coerceAtLeast(margin))
        } else {
            (bubble.x + bubble.width - params.width + (8 * density).toInt())
                .coerceIn(margin, (screenWidth - params.width - margin).coerceAtLeast(margin))
        }
        val above = bubble.y - cardHeight - gap
        params.y = if (above >= margin) above else bubble.y + bubble.height + gap
    }

    /** Ends the live session and removes the preview card. Safe when no preview is running. Main thread only. */
    private fun stopLivePreview() {
        liveEngine?.cancelLive()
        detachLivePreviewForFinal()
    }

    /**
     * Removes the preview card and detaches the live engine without cancelling its session,
     * so the caller can finish it as the incremental final pass. Main thread only.
     */
    private fun detachLivePreviewForFinal(): TinyAsrTranscriber? {
        livePreviewActive = false
        liveGeneration++
        val engine = liveEngine
        liveEngine = null
        livePreviewView?.let { runCatching { windowManager?.removeView(it) } }
        livePreviewView = null
        livePreviewParams = null
        return engine
    }

    private fun removeBubbleOverlay() {
        hideDismissTarget()
        hideRecordingControls()
        stopLivePreview()
        val view = bubbleView ?: return
        runCatching { windowManager?.removeView(view) }
        bubbleView = null
    }

    private fun showToast(message: String) {
        mainHandler.post {
            Toast.makeText(applicationContext, message, Toast.LENGTH_LONG).show()
        }
    }

    companion object {
        private const val CHANNEL_ID = "tipvoice_bubble"
        private const val NOTIFICATION_ID = 1001
        private const val LONG_PRESS_MS = 500L
        private const val DISMISS_TARGET_DP = 72f
        private const val DISMISS_BOTTOM_MARGIN_DP = 56f
        private const val DISMISS_DROP_RADIUS_DP = 72f
        // TipsTopNetwork brand tokens for the live-preview card (dark surface / primary text / accent border).
        private const val LIVE_PREVIEW_BG_COLOR = 0xE6163468.toInt()
        private const val LIVE_PREVIEW_TEXT_COLOR = 0xFFE8EEF7.toInt()
        private const val LIVE_PREVIEW_TAIL_COLOR = 0xFF8CA3BF.toInt()
        private const val LIVE_PREVIEW_BORDER_COLOR = 0x402196F3
        private const val LIVE_PREVIEW_MAX_CHARS = 180
        const val ACTION_STOP = "ir.tipstopnetwork.tipvoice.action.STOP_BUBBLE"
        const val ACTION_NEXT_PROFILE = "ir.tipstopnetwork.tipvoice.action.NEXT_PROFILE"


        private val _isRunning = MutableStateFlow(false)
        val isRunning: StateFlow<Boolean> = _isRunning.asStateFlow()

        fun start(context: Context) {
            val intent = Intent(context, FloatingBubbleService::class.java)
            ContextCompat.startForegroundService(context, intent)
        }

        /**
         * Auto-start used after onboarding, on app resume and when Accessibility connects.
         * This was the 0.1.0 gap: nothing ever started the service unless the user found
         * the Settings switch, so no bubble appeared next to the keyboard.
         */
        fun startIfReady(context: Context, reason: String): Boolean {
            val overlay = Settings.canDrawOverlays(context)
            val mic = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED
            if (!overlay || !mic) {
                LiveLog.add("bubble", "auto-start skipped ($reason) overlay=$overlay mic=$mic")
                return false
            }
            if (_isRunning.value) return true
            LiveLog.add("bubble", "auto-start ($reason)")
            return runCatching { start(context); true }
                .onFailure { LiveLog.add("bubble", "auto-start failed ($reason): ${it.javaClass.simpleName}") }
                .getOrDefault(false)
        }

        fun stop(context: Context) {
            val intent = Intent(context, FloatingBubbleService::class.java).apply {
                action = ACTION_STOP
            }
            context.startService(intent)
        }
    }
}

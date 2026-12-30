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
    private val pipeline by lazy {
        val engine = (application as ir.tipstopnetwork.tipvoice.TipVoiceApp).onDeviceEngine
        DictationPipeline(onDevice = engine, languageDetector = engine)
    }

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
    private var livePreviewView: LinearLayout? = null
    private var livePreviewTextView: TextView? = null
    private var statusCardView: View? = null
    private var statusCardParams: WindowManager.LayoutParams? = null
    private var statusDismissRunnable: Runnable? = null
    private var livePreviewParams: WindowManager.LayoutParams? = null
    private var liveEngine: TinyAsrTranscriber? = null
    @Volatile private var livePreviewActive = false
    private var liveGeneration = 0
    @Volatile private var lastLiveText: String = ""
    /** Snapshot at record start: Azerbaijani takes show/insert Perso-Arabic script, never Latin. */
    @Volatile private var recordingAzerbaijani: Boolean = false
    @Volatile private var recordStartedAtMs: Long = 0L
    @Volatile private var firstPreviewAtMs: Long = 0L

    /** Package the current dictation started in (pending-insert target). */
    @Volatile private var recordingTargetPackage: String? = null

    // Dictated text whose insert failed: kept on a card with retry/copy so it is
    // never lost, and auto-retried when focus returns to the target package.
    private var pendingCardView: View? = null
    @Volatile private var pendingText: String = ""
    @Volatile private var pendingState: ir.tipstopnetwork.tipvoice.text.PendingInsertState? = null
    @Volatile private var pendingRetryInFlight = false
    private var pendingRetryJob: kotlinx.coroutines.Job? = null

    // Accessibility repair card (0.1.29): shown instead of recording when
    // the service is enabled-but-not-connected (or disabled), so dictated
    // text is never produced into a dead insertion path.
    private var repairCardView: View? = null
    private var prevA11yConnected: Boolean? = null
    private var lastPendingSkipDecision: String? = null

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
            startHealthWatchdog()
        }

        return START_STICKY
    }

    /**
     * 0.1.36: swipe-away from recents must not silently kill dictation.
     * If the bubble is still enabled, ask the system to restart us;
     * MIUI may refuse, in which case a tap-to-start notification remains.
     */
    override fun onTaskRemoved(rootIntent: Intent?) {
        val bubbleOn = AccessibilityHealthStore.snapshot(this).bubbleEnabledMirror
        LiveLog.add("bubble", "task removed bubbleEnabled=$bubbleOn")
        if (bubbleOn) {
            val restarted = runCatching { start(this); true }.getOrDefault(false)
            if (!restarted) AccessibilityHealthNotifier.notifyTapToStartBubble(this, "task-removed")
        }
        super.onTaskRemoved(rootIntent)
    }

    private var healthWatchdogJob: Job? = null

    /** Polls accessibility health; notifies once (rarely re-notifies) when broken. */
    private fun startHealthWatchdog() {
        if (healthWatchdogJob?.isActive == true) return
        healthWatchdogJob = serviceScope.launch {
            while (true) {
                runCatching { AccessibilityHealthWatchdog.tick(this@FloatingBubbleService, "watchdog") }
                kotlinx.coroutines.delay(HEALTH_TICK_MS)
            }
        }
    }

    override fun onDestroy() {
        _isRunning.value = false
        visibilityJob?.cancel()
        healthWatchdogJob?.cancel()
        stopSessionTimer()
        stopLivePreview()
        if (audioRecorder.isRecording) {
            audioRecorder.stopAndGetPcm()
        }
        dismissProfilePicker()
        dismissStatusCard()
        dismissRepairCard()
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
                cornerRadius = 24 * density
                setColor(hd.surface.copy(alpha = 0.96f).toArgb())
                setStroke((1 * density).toInt(), hd.glassBorderTop.toArgb())
            }

            val listLayout = LinearLayout(this@FloatingBubbleService).apply {
                orientation = LinearLayout.VERTICAL
                background = cardBg
                elevation = 12 * density
                setPadding(pad, pad, pad, pad)
            }

            listLayout.layoutDirection = View.LAYOUT_DIRECTION_RTL
            val titleView = TextView(this@FloatingBubbleService).apply {
                text = "تغییر سریع زبان حباب"
                setTextColor(hd.textPrimary.toArgb())
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
                typeface = android.graphics.Typeface.DEFAULT_BOLD
                setPadding((8 * density).toInt(), 0, (8 * density).toInt(), (2 * density).toInt())
            }
            listLayout.addView(titleView)
            listLayout.addView(TextView(this@FloatingBubbleService).apply {
                text = "با نگه داشتن حباب باز می‌شود"
                setTextColor(hd.textSecondary.toArgb())
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                setPadding((8 * density).toInt(), 0, (8 * density).toInt(), (8 * density).toInt())
            })
            listLayout.addView(TextView(this@FloatingBubbleService).apply {
                text = "برای جابه‌جایی بین فارسی و آذربایجان تورکجه‌سی، حباب را ۱ ثانیه نگه دارید."
                setTextColor(hd.textSecondary.toArgb())
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                setPadding((8 * density).toInt(), 0, (8 * density).toInt(), (10 * density).toInt())
            })
            listLayout.addView(TextView(this@FloatingBubbleService).apply {
                text = "زبان گفتار · انتخاب دستی"
                setTextColor(hd.textPrimary.toArgb())
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
                typeface = android.graphics.Typeface.DEFAULT_BOLD
                setPadding((8 * density).toInt(), 0, (8 * density).toInt(), (6 * density).toInt())
            })

            // Quick dictation-language switch on the bubble card: Persian (default)
            // or Azerbaijani Turkish in Perso-Arabic script. Switching is refused
            // mid-recording so a take is never corrupted.
            val currentLang = ir.tipstopnetwork.tipvoice.data.DictationLanguageSwitch
                .currentCode(settings.profiles, settings.activeProfileId)
            listOf(
                Triple("fa", "فارسی (پیش‌فرض)", "تایپ محاوره‌ای و رسمی • آفلاین"),
                Triple("az", "آذربایجان تورکجه‌سی", "فقط با خط فارسی • آفلاین"),
            ).forEach { (code, label, subtitle) ->
                val selected = code == currentLang
                val row = LinearLayout(this@FloatingBubbleService).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    layoutDirection = View.LAYOUT_DIRECTION_RTL
                    background = GradientDrawable().apply {
                        shape = GradientDrawable.RECTANGLE
                        cornerRadius = 16 * density
                        setColor(if (selected) hd.secondaryContainer.toArgb() else hd.surface.toArgb())
                        setStroke((1 * density).toInt(), if (selected) hd.primaryContainer.toArgb() else hd.divider.toArgb())
                    }
                    setPadding((12 * density).toInt(), (10 * density).toInt(), (12 * density).toInt(), (10 * density).toInt())
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                    ).apply { bottomMargin = (8 * density).toInt() }
                    addView(TextView(this@FloatingBubbleService).apply {
                        text = if (selected) "●" else "○"
                        setTextColor(if (selected) hd.success.toArgb() else hd.textTertiary.toArgb())
                        setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
                        gravity = Gravity.CENTER
                        layoutParams = LinearLayout.LayoutParams((32 * density).toInt(), (32 * density).toInt())
                    })
                    addView(LinearLayout(this@FloatingBubbleService).apply {
                        orientation = LinearLayout.VERTICAL
                        layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                        addView(TextView(this@FloatingBubbleService).apply {
                            text = label
                            setTextColor(hd.textPrimary.toArgb())
                            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
                            typeface = android.graphics.Typeface.DEFAULT_BOLD
                        })
                        addView(TextView(this@FloatingBubbleService).apply {
                            text = subtitle
                            setTextColor(hd.textSecondary.toArgb())
                            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                        })
                    })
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

            listLayout.addView(TextView(this@FloatingBubbleService).apply {
                text = "پروفایل‌ها"
                setTextColor(hd.textPrimary.toArgb())
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
                typeface = android.graphics.Typeface.DEFAULT_BOLD
                setPadding((8 * density).toInt(), (4 * density).toInt(), (8 * density).toInt(), (6 * density).toInt())
            })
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
                text = "بستن"
                setTextColor(hd.textTertiary.toArgb())
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                setPadding((8 * density).toInt(), (10 * density).toInt(), (8 * density).toInt(), (4 * density).toInt())
                setOnClickListener { dismissProfilePicker() }
            }
            listLayout.addView(cancelView)

            val pickerParams = WindowManager.LayoutParams(
                minOf((340 * density).toInt(), resources.displayMetrics.widthPixels - (32 * density).toInt()),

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
                AccessibilityHealthStore.setBubbleEnabledMirror(this@FloatingBubbleService, settings.bubbleEnabled)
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
                // Accessibility reconnect (0.1.29): service came back after a
                // toggle/repair — close the repair card by itself and retry
                // pending text under the existing guards, no extra tap.
                val prevConnected = prevA11yConnected
                prevA11yConnected = snap.a11yConnected
                if (prevConnected != null &&
                    AccessibilityRecovery.isReconnect(prevConnected, snap.a11yConnected)
                ) {
                    LiveLog.add(
                        "a11y",
                        "reconnected pendingChars=${pendingText.length} " +
                            "pendingTarget=${pendingState?.targetPackage}"
                    )
                    dismissRepairCard()
                    lastPendingSkipDecision = null
                    if (pendingState != null && snap.bubbleState == BubbleState.IDLE) {
                        serviceScope.launch {
                            // Focus may settle a beat after rebind; try a few
                            // policy-gated rounds, then the card stays manual.
                            for (waitMs in longArrayOf(300L, 900L, 2_000L)) {
                                kotlinx.coroutines.delay(waitMs)
                                if (pendingState == null) break
                                if (attemptPendingAutoInsert(reason = "a11y-reconnect")) break
                            }
                        }
                    }
                }
                if (snap.a11yConnected) dismissRepairCard()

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
            // Accessibility gate (0.1.29): never record into a dead
            // insertion path. Enabled-but-not-connected gets a short grace
            // for a bind already in flight, then the repair card instead
            // of three lost dictations (Armin's 0.1.28 witness).
            var health = AccessibilityStatus.health(this@FloatingBubbleService)
            if (health == AccessibilityRecovery.Health.ENABLED_NOT_CONNECTED) {
                var waitedMs = 0L
                while (waitedMs < AccessibilityRecovery.CONNECT_GRACE_MS &&
                    !TipVoiceAccessibilityService.isConnected.value
                ) {
                    kotlinx.coroutines.delay(AccessibilityRecovery.CONNECT_POLL_MS)
                    waitedMs += AccessibilityRecovery.CONNECT_POLL_MS
                }
                health = AccessibilityStatus.health(this@FloatingBubbleService)
                if (health == AccessibilityRecovery.Health.CONNECTED) {
                    LiveLog.add("a11y", "connect grace recovered waitedMs=$waitedMs")
                }
            }
            if (AccessibilityRecovery.shouldBlockRecording(health)) {
                LiveLog.add(
                    "dictation",
                    "start blocked: accessibility ${AccessibilityRecovery.logState(health)}"
                )
                showAccessibilityRepairCard(health)
                return@launch
            }
            dismissRepairCard()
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
            val activeProfile = settings.activeProfile
            recordingAzerbaijani = activeProfile?.languageCodes == setOf("az")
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

            val started = audioRecorder.start(
                scope = serviceScope,
                vadAutoStop = settings.vadAutoStopEnabled,
                trailingSilenceMs = settings.trailingSilenceMs,
                adaptiveEndpointEnabled = settings.adaptiveEndpointEnabled,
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
        // Close the preview card, but keep the live session: its finished transcript is
        // only the last fallback if the whole-recording final decode comes back empty.
        val finishingEngine = detachLivePreviewForFinal()
        setBubbleState(BubbleState.PROCESSING)

        val packageSnapshot = TipVoiceAccessibilityService.getFocusedPackage()
        val selectionSnapshot = capturedSelectionForCommand
        capturedSelectionForCommand = null

        serviceScope.launch {
            val pcmSamples = audioRecorder.stopAndGetPcm()
            if (pcmSamples.isEmpty()) {
                finishingEngine?.cancelLive()
                dismissStatusCard()
                setBubbleState(BubbleState.IDLE)
                showToast("صدایی شنیده نشد؛ نزدیک‌تر یا بلندتر بگو و میکروفون را چک کن.")
                return@launch
            }

            val repo = (application as TipVoiceApp).settingsRepository
            val settings = repo.getSettings()
            val finalStartedAt = android.os.SystemClock.elapsedRealtime()
            // 0.1.31: do NOT finish the live session up front (833 ms on the
            // 0.1.30 log). The pipeline asks for it only if the authoritative
            // whole decode comes back empty or fails.
            val pipelineStartedAt = android.os.SystemClock.elapsedRealtime()
            val result = pipeline.processPcm(
                pcmSamples = pcmSamples,
                settings = settings,
                selectedTextForCommand = selectionSnapshot,
                appPackage = packageSnapshot,
                secretsFor = { repo.loadSecrets(it) },
                liveFinalProvider = finishingEngine?.let { engine ->
                    suspend {
                        val lf = engine.finishLiveTranscript()
                        if (lf != null && lf.text.isNotBlank()) lastLiveText = lf.text
                        lf
                    }
                }
            )
            // Whole decode won (normal path): drop the still-open live session
            // without flushing it; warmEngineFor below prepares the standby.
            finishingEngine?.cancelLive()

            val finalMs = android.os.SystemClock.elapsedRealtime() - finalStartedAt
            // No live-text override here (0.1.28): a successful whole decode is inserted
            // exactly as decoded; the pipeline already falls back to the live transcript
            // only when the whole decode is empty or fails.
            LiveLog.add("metrics", "recordMs=${finalStartedAt - recordStartedAtMs} finalPassMs=$finalMs pipelineMs=${android.os.SystemClock.elapsedRealtime() - pipelineStartedAt} liveChars=${lastLiveText.length} result=${result.javaClass.simpleName}")
            recentActivityUntilMs = android.os.SystemClock.elapsedRealtime() + 2_000L
            setBubbleState(BubbleState.IDLE)

            when (result) {
                is PipelineResult.NoSpeech -> {
                    dismissStatusCard()
                    showToast("صدایی شنیده نشد؛ نزدیک‌تر یا بلندتر بگو و میکروفون را چک کن.")
                }

                is PipelineResult.Error -> {
                    bubbleView?.flash(BubbleView.Visual.ERROR)
                    showStatusCard(
                        title = "خطا / معلق",
                        subtitle = result.message,
                        accent = HdColors.Dark.danger.toArgb(),
                        autoDismissMs = 2_400L,
                    )
                    showToast(result.message)
                }

                is PipelineResult.Success -> {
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
                    if (outcome.inserted) {
                        showStatusCard(
                            title = "متن با موفقیت درج شد",
                            subtitle = String.format(java.util.Locale.US, "%.1f", finalMs / 1000f) + " ثانیه",
                            accent = HdColors.Dark.success.toArgb(),
                            autoDismissMs = 1_600L,
                        )
                    }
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

    /** Warms only the manually active on-device profile. */
    private fun warmEngineFor(settings: ir.tipstopnetwork.tipvoice.data.AppSettings) {
        val engine = (application as TipVoiceApp).onDeviceEngine
        settings.activeProfile?.takeIf { it.isOnDevice && it.packId.isNotEmpty() }?.let {
            engine.warmUp(it.packId, it.languageCodes)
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
                showStatusCard(
                    title = "در حال تبدیل دقیق متن...",
                    subtitle = "پردازش کامل روی گوشی (آفلاین)",
                    accent = HdColors.Dark.primaryContainer.toArgb(),
                    autoDismissMs = null,
                )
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
     * Stitch state card for processing / inserted / error. Presentation only:
     * it never touches recording, decoding or insertion, and it is not
     * touchable so it cannot block the keyboard or target field.
     */
    private fun showStatusCard(title: String, subtitle: String, accent: Int, autoDismissMs: Long?) {
        dismissStatusCard()
        val wm = windowManager ?: return
        val density = resources.displayMetrics.density
        val night = (resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
            android.content.res.Configuration.UI_MODE_NIGHT_YES
        val hd = if (night) HdColors.Dark else HdColors.Light
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 24 * density
                setColor(hd.surface.copy(alpha = 0.96f).toArgb())
                setStroke((1 * density).toInt(), hd.glassBorderTop.toArgb())
            }
            elevation = 12 * density
            setPadding((16 * density).toInt(), (14 * density).toInt(), (16 * density).toInt(), (14 * density).toInt())
            addView(TextView(this@FloatingBubbleService).apply {
                text = "●"
                setTextColor(accent)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
                gravity = Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams((36 * density).toInt(), (36 * density).toInt())
            })
            addView(LinearLayout(this@FloatingBubbleService).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                addView(TextView(this@FloatingBubbleService).apply {
                    text = title
                    setTextColor(hd.textPrimary.toArgb())
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
                    typeface = android.graphics.Typeface.DEFAULT_BOLD
                })
                addView(TextView(this@FloatingBubbleService).apply {
                    text = subtitle
                    setTextColor(hd.textSecondary.toArgb())
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                })
            })
        }
        val width = minOf((340 * density).toInt(), resources.displayMetrics.widthPixels - (32 * density).toInt())
            .coerceAtLeast((220 * density).toInt())
        val params = WindowManager.LayoutParams(
            width,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
            PixelFormat.TRANSLUCENT,
        ).apply { gravity = Gravity.TOP or Gravity.START }
        statusCardView = card
        statusCardParams = params
        positionStatusCard(card, params)
        runCatching { wm.addView(card, params) }.onFailure {
            statusCardView = null
            statusCardParams = null
        }
        if (autoDismissMs != null) {
            val runnable = Runnable { dismissStatusCard() }
            statusDismissRunnable = runnable
            mainHandler.postDelayed(runnable, autoDismissMs)
        }
    }

    private fun positionStatusCard(card: View, params: WindowManager.LayoutParams) {
        val bubble = layoutParams ?: return
        val density = resources.displayMetrics.density
        val margin = (16 * density).toInt()
        val gap = (12 * density).toInt()
        card.measure(
            View.MeasureSpec.makeMeasureSpec(params.width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
        )
        val cardHeight = card.measuredHeight
        val screenWidth = resources.displayMetrics.widthPixels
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

    private fun dismissStatusCard() {
        statusDismissRunnable?.let { mainHandler.removeCallbacks(it) }
        statusDismissRunnable = null
        val view = statusCardView ?: return
        runCatching { windowManager?.removeView(view) }
        statusCardView = null
        statusCardParams = null
    }

    /**
     * Plain Persian repair card for enabled-but-not-connected (or disabled)
     * accessibility (0.1.29). Android cannot let the app toggle its own
     * accessibility service, so one button goes straight to the system
     * page and the steps say exactly what to tap; the card closes by
     * itself when the service reconnects.
     */
    private fun showAccessibilityRepairCard(health: AccessibilityRecovery.Health) {
        if (health == AccessibilityRecovery.Health.CONNECTED) {
            dismissRepairCard()
            return
        }
        dismissRepairCard()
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
                cornerRadius = 24 * density
                setColor(hd.surface.copy(alpha = 0.96f).toArgb())
                setStroke((1 * density).toInt(), hd.glassBorderTop.toArgb())
            }
            elevation = 12 * density
            setPadding(pad, pad, pad, pad)
        }
        card.addView(TextView(this).apply {
            text = "درج متن وصل نیست"
            setTextColor(hd.textPrimary.toArgb())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
            typeface = android.graphics.Typeface.DEFAULT_BOLD
        })
        card.addView(TextView(this).apply {
            text = AccessibilityRecovery.repairStepsFa(health) +
                if (pendingState != null) {
                    "\nمتن قبلی‌ات روی کارت مانده و گم نمی‌شود."
                } else {
                    ""
                }
            setTextColor(hd.textSecondary.toArgb())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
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
                cornerRadius = 999 * density
                setColor(if (primary) hd.accent.toArgb() else hd.surfaceHigh.toArgb())
            }
            setPadding((16 * density).toInt(), (10 * density).toInt(), (16 * density).toInt(), (10 * density).toInt())
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { marginEnd = (8 * density).toInt() }
            setOnClickListener { onClick() }
        }
        row.addView(actionButton("درستش کن", primary = true) {
            AccessibilityStatus.openSettings(this)
        })
        row.addView(actionButton("بستن", primary = false) { dismissRepairCard() })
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
        repairCardView = card
        runCatching { wm.addView(card, params) }.onFailure { repairCardView = null }
        LiveLog.add(
            "a11y",
            "repair card shown state=${AccessibilityRecovery.logState(health)} " +
                "pendingChars=${pendingText.length}"
        )
    }

    private fun dismissRepairCard() {
        val view = repairCardView ?: return
        runCatching { windowManager?.removeView(view) }
        repairCardView = null
        LiveLog.add("a11y", "repair card dismissed connected=${TipVoiceAccessibilityService.isConnected.value}")
    }

    /**
     * Card holding dictated text whose automatic insert failed, with «درج دوباره» and «کپی متن».
     * The text itself is shown only here (the user's own dictation); it never goes to the log.
     */
    private fun showPendingCard(newText: String, targetPackage: String?) {
        dismissStatusCard()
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
        lastPendingSkipDecision = null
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
                cornerRadius = 24 * density
                setColor(hd.surface.copy(alpha = 0.96f).toArgb())
                setStroke((1 * density).toInt(), hd.glassBorderTop.toArgb())
            }
            elevation = 12 * density
            setPadding(pad, pad, pad, pad)
        }
        val pendingHealth = AccessibilityStatus.health(this)
        card.addView(TextView(this).apply {
            this.text = "متن آماده است اما درج نشد"
            setTextColor(hd.textSecondary.toArgb())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
            typeface = android.graphics.Typeface.DEFAULT_BOLD
        })
        // Say why it is waiting and how to get out (0.1.29): a dead
        // accessibility binding or an unknown target must never look like
        // a silent loop to a non-technical user.
        val pendingHint = when {
            pendingHealth != AccessibilityRecovery.Health.CONNECTED ->
                "دسترسی‌پذیری وصل نیست. «درستش کن» را بزن و «درج متن TipVoice» را " +
                    "یک بار خاموش و دوباره روشن کن؛ بعد برگرد روی فیلد متن."
            pendingState?.targetPackage == null ->
                "مقصد متن معلوم نیست. روی فیلد متنی که می‌خواهی بزن، بعد «درج دوباره» را بزن؛ " +
                    "یا متن را کپی کن و هرجا خواستی بچسبان."
            else -> null
        }
        if (pendingHint != null) {
            card.addView(TextView(this).apply {
                this.text = pendingHint
                setTextColor(hd.textSecondary.toArgb())
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                setPadding(0, (4 * density).toInt(), 0, 0)
            })
        }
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
                cornerRadius = 999 * density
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
        if (pendingHealth != AccessibilityRecovery.Health.CONNECTED) {
            val repairRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(0, (8 * density).toInt(), 0, 0)
            }
            repairRow.addView(actionButton("درستش کن", primary = true) {
                AccessibilityStatus.openSettings(this)
            })
            card.addView(repairRow)
        }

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
            accessibilityConnected = TipVoiceAccessibilityService.isConnected.value,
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
            accessibilityConnected = TipVoiceAccessibilityService.isConnected.value,
        )
        if (decision != ir.tipstopnetwork.tipvoice.text.PendingInsertPolicy.Decision.RETRY) {
            // No silent blocked_package loop (0.1.29): log a repeated skip
            // decision once; the pending card itself shows the way out.
            val skipKey = decision.name + ":" + state.text.length
            if (skipKey == lastPendingSkipDecision) return false
            lastPendingSkipDecision = skipKey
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
        val health = AccessibilityStatus.health(this)
        if (AccessibilityRecovery.shouldBlockRecording(health)) {
            LiveLog.add(
                "insert",
                "pending manual retry blocked accessibility=" +
                    AccessibilityRecovery.logState(health) + " chars=${text.length}"
            )
            showAccessibilityRepairCard(health)
            return
        }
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
            // Speech-relative too (0.1.34): record-relative conflates the
            // user's start delay (0.1.33: firstSpeech 1290, preview 2298 =
            // 1008 ms of speech) with engine delay.
            val previewMs = firstPreviewAtMs - recordStartedAtMs
            val firstSpeechMs = audioRecorder.firstSpeechAtMs
            LiveLog.add(
                "metrics",
                "firstLivePreviewMs=$previewMs firstSpeechAtMs=$firstSpeechMs " +
                    "firstPreviewSpeechRelativeMs=" +
                    ir.tipstopnetwork.tipvoice.engine.LivePushPolicy
                        .speechRelativeMs(previewMs, firstSpeechMs)
            )
        }
        val wm = windowManager ?: return
        val density = resources.displayMetrics.density
        val cardWidth = minOf(
            (340 * density).toInt(),
            resources.displayMetrics.widthPixels - (32 * density).toInt()
        ).coerceAtLeast((220 * density).toInt())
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
            val night = (resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
                android.content.res.Configuration.UI_MODE_NIGHT_YES
            val hd = if (night) HdColors.Dark else HdColors.Light
            val body = TextView(this).apply {
                layoutDirection = View.LAYOUT_DIRECTION_RTL
                textDirection = View.TEXT_DIRECTION_RTL
                textAlignment = View.TEXT_ALIGNMENT_VIEW_START
                gravity = Gravity.START
                setTextColor(hd.textPrimary.toArgb())
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
                setLineSpacing(0f, 1.3f)
                maxLines = 3
                ellipsize = android.text.TextUtils.TruncateAt.START
            }
            livePreviewTextView = body
            view = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutDirection = View.LAYOUT_DIRECTION_RTL
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = 24 * density
                    setColor(hd.surface.copy(alpha = 0.96f).toArgb())
                    setStroke((1 * density).toInt(), hd.glassBorderTop.toArgb())
                }
                elevation = 12 * density
                setPadding(
                    (16 * density).toInt(), (14 * density).toInt(),
                    (16 * density).toInt(), (14 * density).toInt(),
                )
                addView(LinearLayout(this@FloatingBubbleService).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    layoutDirection = View.LAYOUT_DIRECTION_RTL
                    addView(TextView(this@FloatingBubbleService).apply {
                        this.text = "●"
                        setTextColor(hd.danger.toArgb())
                        setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                        gravity = Gravity.CENTER
                        layoutParams = LinearLayout.LayoutParams((24 * density).toInt(), (24 * density).toInt())
                    })
                    addView(TextView(this@FloatingBubbleService).apply {
                        this.text = "در حال گوش دادن..."
                        setTextColor(hd.textPrimary.toArgb())
                        setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
                        typeface = android.graphics.Typeface.DEFAULT_BOLD
                        layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                    })
                    addView(TextView(this@FloatingBubbleService).apply {
                        this.text = "▂▅▇▅▂"
                        setTextColor(hd.primaryContainer.toArgb())
                        setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
                        typeface = android.graphics.Typeface.DEFAULT_BOLD
                    })
                })
                addView(body)
            }
            val params = WindowManager.LayoutParams(
                cardWidth,
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
                PixelFormat.TRANSLUCENT,
            ).apply { gravity = Gravity.TOP or Gravity.START }
            livePreviewView = view
            livePreviewParams = params
            body.text = styled
            positionLivePreview()
            runCatching { wm.addView(view, params) }.onFailure {
                livePreviewView = null
                livePreviewTextView = null
                livePreviewParams = null
            }
        } else {
            val body = livePreviewTextView
            if (body != null && body.text.toString() != shown) body.text = styled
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
     * so the caller can finish it for the preview/fallback text. Main thread only.
     */
    private fun detachLivePreviewForFinal(): TinyAsrTranscriber? {
        livePreviewActive = false
        liveGeneration++
        val engine = liveEngine
        liveEngine = null
        livePreviewView?.let { runCatching { windowManager?.removeView(it) } }
        livePreviewView = null
        livePreviewTextView = null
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
        private const val LIVE_PREVIEW_TAIL_COLOR = 0xFF9CA3AF.toInt()
        private const val LIVE_PREVIEW_MAX_CHARS = 180
        const val ACTION_STOP = "ir.tipstopnetwork.tipvoice.action.STOP_BUBBLE"
        const val ACTION_NEXT_PROFILE = "ir.tipstopnetwork.tipvoice.action.NEXT_PROFILE"
        private const val HEALTH_TICK_MS = 30_000L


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
                .onFailure {
                    LiveLog.add("bubble", "auto-start failed ($reason): ${it.javaClass.simpleName}")
                    if (reason == "boot" || reason == "task-removed") {
                        AccessibilityHealthNotifier.notifyTapToStartBubble(context, reason)
                    }
                }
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

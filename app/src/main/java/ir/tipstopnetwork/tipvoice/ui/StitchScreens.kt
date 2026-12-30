// SPDX-License-Identifier: GPL-3.0-or-later
package ir.tipstopnetwork.tipvoice.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccessibilityNew
import androidx.compose.material.icons.filled.BuildCircle
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.SaveAlt
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import ir.tipstopnetwork.tipvoice.BuildConfig
import ir.tipstopnetwork.tipvoice.TipVoiceApp
import ir.tipstopnetwork.tipvoice.data.AppSettings
import ir.tipstopnetwork.tipvoice.data.DiagnosticInput
import ir.tipstopnetwork.tipvoice.data.DiagnosticReport
import ir.tipstopnetwork.tipvoice.data.LastDictationDebugStore
import ir.tipstopnetwork.tipvoice.data.LiveLog
import ir.tipstopnetwork.tipvoice.data.SettingsRepository
import ir.tipstopnetwork.tipvoice.service.AccessibilityRecovery
import ir.tipstopnetwork.tipvoice.service.AccessibilityStatus
import ir.tipstopnetwork.tipvoice.service.FloatingBubbleService
import ir.tipstopnetwork.tipvoice.service.TipVoiceAccessibilityService
import ir.tipstopnetwork.tipvoice.ui.components.BrandDisc
import ir.tipstopnetwork.tipvoice.ui.components.Button
import ir.tipstopnetwork.tipvoice.ui.components.Card
import ir.tipstopnetwork.tipvoice.ui.components.IconDisc
import ir.tipstopnetwork.tipvoice.ui.components.OutlinedButton
import ir.tipstopnetwork.tipvoice.ui.components.PrimaryTab
import ir.tipstopnetwork.tipvoice.ui.components.StatusPill
import ir.tipstopnetwork.tipvoice.ui.components.StitchPageHeader
import ir.tipstopnetwork.tipvoice.ui.components.StitchScaffold
import ir.tipstopnetwork.tipvoice.ui.components.TextButton
import ir.tipstopnetwork.tipvoice.ui.theme.Hd
import ir.tipstopnetwork.tipvoice.ui.theme.HdRadius
import ir.tipstopnetwork.tipvoice.version.AppVersion
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.launch

/** Accessibility tab, exact Stitch cards with the real three-state health. */
@Composable
fun AccessibilityStitchScreen(
    selected: PrimaryTab,
    onSelect: (PrimaryTab) -> Unit,
    onOpenOnboarding: () -> Unit,
) {
    val context = LocalContext.current
    val connected by TipVoiceAccessibilityService.isConnected.collectAsStateWithLifecycle()
    val lifecycleOwner = LocalLifecycleOwner.current
    var enabled by remember { mutableStateOf(AccessibilityStatus.isEnabled(context)) }
    DisposableEffect(lifecycleOwner, connected) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) enabled = AccessibilityStatus.isEnabled(context)
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        enabled = AccessibilityStatus.isEnabled(context)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    // 0.1.31: bind grace — a just-opened screen may see enabled-but-not-yet-
    // connected while the system is still binding; don't flash the repair
    // card (or send the user to settings) until the grace has passed.
    var gracePassed by remember { mutableStateOf(connected) }
    androidx.compose.runtime.LaunchedEffect(connected) {
        if (connected) gracePassed = true
        else {
            kotlinx.coroutines.delay(AccessibilityRecovery.CONNECT_GRACE_MS)
            gracePassed = true
        }
    }
    val health = if (!connected && enabled && !gracePassed) {
        AccessibilityRecovery.Health.CONNECTED
    } else {
        AccessibilityRecovery.health(enabled, connected)
    }

    StitchScaffold(
        selected = selected,
        onSelect = onSelect,
        header = {
            StitchPageHeader(
                title = t("وضعیت دسترسی‌پذیری", "Accessibility Status"),
                subtitle = t("درج خودکار متن", "Text Insertion"),
            )
        },
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .clip(HdRadius.Pill)
                .background(Hd.colors.surfaceHigh)
                .border(1.dp, Hd.colors.divider.copy(alpha = 0.55f), HdRadius.Pill)
                .padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            HealthSegment(
                t("وصل است", "Connected"),
                health == AccessibilityRecovery.Health.CONNECTED,
                Hd.colors.successContainer,
                Hd.colors.onSuccessContainer,
                Modifier.weight(1f),
            )
            HealthSegment(
                t("وصل نیست", "Warning"),
                health == AccessibilityRecovery.Health.ENABLED_NOT_CONNECTED,
                Hd.colors.warningContainer,
                Hd.colors.onWarningContainer,
                Modifier.weight(1f),
            )
            HealthSegment(
                t("خاموش", "Off"),
                health == AccessibilityRecovery.Health.DISABLED,
                Hd.colors.errorContainer,
                Hd.colors.onErrorContainer,
                Modifier.weight(1f),
            )
        }

        if (health == AccessibilityRecovery.Health.CONNECTED) Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconDisc(
                        Icons.Filled.VerifiedUser,
                        container = Hd.colors.successContainer,
                        content = Hd.colors.success,
                    )
                    Spacer(Modifier.width(12.dp))
                    Text(
                        t("درج متن وصل و آماده است", "Connected & Ready"),
                        style = MaterialTheme.typography.titleLarge,
                        color = Hd.colors.textPrimary,
                        modifier = Modifier.weight(1f),
                    )
                    if (health == AccessibilityRecovery.Health.CONNECTED) {
                        StatusPill(t("آماده", "Ready"), Hd.colors.successContainer, Hd.colors.onSuccessContainer, Hd.colors.success)
                    }
                }
                Text(
                    t(
                        "حباب TipVoice الان می‌تواند متن گفته‌شده را مستقیم داخل هر برنامه‌ای تایپ کند.",
                        "TipVoice can insert dictated text directly into any app's text field.",
                    ),
                    style = MaterialTheme.typography.bodyLarge,
                    color = Hd.colors.textSecondary,
                )
            }
        }

        if (health == AccessibilityRecovery.Health.ENABLED_NOT_CONNECTED) Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconDisc(
                        Icons.Filled.Warning,
                        container = Hd.colors.warningContainer,
                        content = Hd.colors.connecting,
                    )
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            t("درج متن وصل نیست", "Text insertion isn't connected"),
                            style = MaterialTheme.typography.titleLarge,
                            color = Hd.colors.textPrimary,
                        )
                        Text(
                            t("دسترسی روشن است اما ارتباط قطع شده", "Enabled in settings, but service isn't bound"),
                            style = MaterialTheme.typography.bodyMedium,
                            color = Hd.colors.textSecondary,
                        )
                    }
                }
                Text(
                    t("فقط ۳ کار ساده انجام بدید:", "3 quick steps to fix:"),
                    style = MaterialTheme.typography.titleMedium,
                    color = Hd.colors.textPrimary,
                )
                RepairStep("۱", "1", t("دکمه «درستش کن» پایین رو بزنید.", "Tap \"Fix It Now\" below."))
                RepairStep("۲", "2", t("گزینه TipVoice رو خاموش و دوباره روشن کنید.", "Turn TipVoice off and back on."))
                RepairStep("۳", "3", t("برگردید اینجا؛ خودش سبز می‌شود.", "Come back here — it will turn green."))
                Button(onClick = { AccessibilityStatus.openSettings(context) }, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Filled.BuildCircle, contentDescription = null, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(t("درستش کن", "Fix It Now"))
                }
            }
        }

        if (health == AccessibilityRecovery.Health.DISABLED) Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconDisc(
                        Icons.Filled.AccessibilityNew,
                        container = Hd.colors.surfaceHigh,
                        content = Hd.colors.textSecondary,
                    )
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            t("دسترسی‌پذیری خاموش است", "Accessibility is Off"),
                            style = MaterialTheme.typography.titleLarge,
                            color = Hd.colors.textPrimary,
                        )
                        Text(
                            t("برای نوشتن خودکار متن لازم است", "Required to insert dictated text"),
                            style = MaterialTheme.typography.bodyMedium,
                            color = Hd.colors.textSecondary,
                        )
                    }
                }
                Text(
                    t(
                        "این مجوز فقط برای قرار دادن متن گفته‌شده داخل کادر تایپ استفاده می‌شود و هیچ اطلاعاتی ذخیره یا ارسال نمی‌شود.",
                        "This permission is only used to paste your dictated text into the active text box. Nothing is recorded or sent.",
                    ),
                    style = MaterialTheme.typography.bodyLarge,
                    color = Hd.colors.textSecondary,
                )
                OutlinedButton(onClick = { AccessibilityStatus.openSettings(context) }, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Filled.Settings, contentDescription = null, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(t("رفتن به تنظیمات دسترسی‌پذیری", "Open Accessibility Settings"))
                }
            }
        }

        OutlinedButton(onClick = onOpenOnboarding, modifier = Modifier.fillMaxWidth()) {
            Text(t("مجوزها و راه‌اندازی", "Permissions and setup"))
        }
    }
}

@Composable
private fun HealthSegment(
    text: String,
    selected: Boolean,
    container: Color,
    content: Color,
    modifier: Modifier,
) {
    Box(
        modifier
            .clip(HdRadius.Pill)
            .background(if (selected) container else Color.Transparent)
            .padding(horizontal = 8.dp, vertical = 9.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text,
            style = MaterialTheme.typography.labelLarge,
            color = if (selected) content else Hd.colors.textSecondary,
            maxLines = 1,
        )
    }
}

@Composable
private fun RepairStep(faNumber: String, enNumber: String, text: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier.size(28.dp).clip(CircleShape).background(Hd.colors.primaryContainer),
            contentAlignment = Alignment.Center,
        ) {
            Text(t(faNumber, enNumber), style = MaterialTheme.typography.labelLarge, color = Color.White)
        }
        Spacer(Modifier.width(10.dp))
        Text(text, style = MaterialTheme.typography.bodyLarge, color = Hd.colors.textPrimary, modifier = Modifier.weight(1f))
    }
}

/** Diagnostics tab: exact Stitch surface over the existing masked report. */
@Composable
fun DiagnosticsStitchScreen(
    repository: SettingsRepository,
    selected: PrimaryTab,
    onSelect: (PrimaryTab) -> Unit,
) {
    val context = LocalContext.current
    val app = context.applicationContext as? TipVoiceApp
    val settings by repository.settingsFlow.collectAsStateWithLifecycle(initialValue = AppSettings())
    val packStatus by (app?.packStore?.status ?: kotlinx.coroutines.flow.MutableStateFlow(emptyMap()))
        .collectAsStateWithLifecycle()
    val bubbleRunning by FloatingBubbleService.isRunning.collectAsStateWithLifecycle()
    val a11yConnected by TipVoiceAccessibilityService.isConnected.collectAsStateWithLifecycle()
    val lastDebug by LastDictationDebugStore.lastDebug.collectAsStateWithLifecycle()
    val logLines by LiveLog.lines.collectAsStateWithLifecycle()
    val perm = checkPermissionStatus(context, a11yConnected)
    val active = settings.activeProfile
    val packState = active?.takeIf { it.isOnDevice }?.packId?.let { packStatus[it] }
    var lastReport by remember { mutableStateOf<String?>(null) }

    fun header() = buildString {
        appendLine("TipVoice ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
        appendLine("uiLanguage=${settings.uiLanguage} bubbleEnabled=${settings.bubbleEnabled} bubbleRunning=$bubbleRunning")
        appendLine("overlay=${perm.overlayGranted} accessibility=${perm.accessibilityGranted} mic=${perm.microphoneGranted} batteryExempt=${perm.batteryOptimizedExempt}")
        appendLine("profile=${active?.name.orEmpty()} engine=${active?.engine} pack=${active?.packId.orEmpty()} packStatus=${packState?.javaClass?.simpleName ?: "none"}")
        appendLine("keyboardVisible=${TipVoiceAccessibilityService.isKeyboardVisible.value} sensitive=${TipVoiceAccessibilityService.isSensitiveFocused.value}")
        lastDebug?.let { appendLine(it.formatForClipboard()) }
    }

    fun buildReport(): String {
        val secrets = settings.activeSecrets
        val networkStatus = runCatching {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            val caps = cm?.getNetworkCapabilities(cm.activeNetwork)
            when {
                caps == null -> "offline-or-unknown"
                caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "online wifi"
                caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "online cellular"
                caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "online ethernet"
                caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN) -> "online vpn"
                else -> "online other"
            }
        }.getOrDefault("unknown (no network permission)")
        return DiagnosticReport.build(
            DiagnosticInput(
                generatedAt = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss", Locale.ROOT)),
                versionName = BuildConfig.VERSION_NAME,
                versionCode = BuildConfig.VERSION_CODE,
                deviceManufacturer = Build.MANUFACTURER.orEmpty(),
                deviceModel = Build.MODEL.orEmpty(),
                androidRelease = Build.VERSION.RELEASE.orEmpty(),
                androidSdk = Build.VERSION.SDK_INT,
                uiLanguage = settings.uiLanguage,
                dictationLanguageMode = settings.dictationLanguageMode.stored,
                autoDetectLanguage = settings.autoDetectLanguage,
                profileName = active?.name.orEmpty(),
                engine = active?.engine?.name ?: "none",
                packId = active?.packId.orEmpty(),
                packStatuses = packStatus.mapValues { it.value.javaClass.simpleName },
                profileCount = settings.profiles.size,
                enabledProfileCount = settings.enabledProfiles.size,
                authType = active?.authType?.name ?: "none",
                baseUrl = active?.baseUrl.orEmpty(),
                llmUrl = active?.llmUrl.orEmpty(),
                sttModel = active?.sttModel.orEmpty(),
                llmModel = active?.llmModel.orEmpty(),
                cleanupEnabled = active?.cleanupEnabled ?: false,
                trustUserCa = active?.trustUserCa ?: false,
                secretValues = listOf(
                    secrets.bearerToken, secrets.basicUsername, secrets.basicPassword,
                    secrets.customHeaderValue, secrets.llmApiKey,
                ),
                bubbleEnabled = settings.bubbleEnabled,
                bubbleRunning = bubbleRunning,
                overlayGranted = perm.overlayGranted,
                microphoneGranted = perm.microphoneGranted,
                accessibilityEnabled = AccessibilityStatus.isEnabled(context),
                accessibilityConnected = a11yConnected,
                accessibilityConnects = TipVoiceAccessibilityService.connectCount,
                accessibilityDisconnects = TipVoiceAccessibilityService.disconnectCount,
                accessibilityConnectsTotal = ir.tipstopnetwork.tipvoice.service.AccessibilityHealthStore.snapshot(context).connects,
                accessibilityDisconnectsTotal = ir.tipstopnetwork.tipvoice.service.AccessibilityHealthStore.snapshot(context).disconnects,
                accessibilityLastHealth = ir.tipstopnetwork.tipvoice.service.AccessibilityHealthStore.snapshot(context).lastHealth,
                accessibilityLastChangeAtMs = ir.tipstopnetwork.tipvoice.service.AccessibilityHealthStore.snapshot(context).lastChangeAtMs,
                accessibilityBrokenSinceMs = ir.tipstopnetwork.tipvoice.service.AccessibilityHealthStore.snapshot(context).brokenSinceMs,
                batteryExempt = perm.batteryOptimizedExempt,
                keyboardVisible = TipVoiceAccessibilityService.isKeyboardVisible.value,
                sensitiveFieldFocused = TipVoiceAccessibilityService.isSensitiveFocused.value,
                networkStatus = networkStatus,
                vadAutoStopEnabled = settings.vadAutoStopEnabled,
                adaptiveEndpointEnabled = settings.adaptiveEndpointEnabled,
                trailingSilenceMs = settings.trailingSilenceMs,
                autoStartOnKeyboard = settings.autoStartOnKeyboard,
                holdToTalk = settings.holdToTalk,
                protectSensitiveFields = settings.protectSensitiveFields,
                sessionLimitSeconds = settings.sessionLimitSeconds,
                transcriptGuard = settings.transcriptGuard,
                historyEnabled = settings.historyEnabled,
                dictionaryTermCount = settings.dictionaryTerms.size,
                snippetCount = settings.snippets.size,
                lastDebug = lastDebug,
                logLines = logLines,
            ),
        ).also { lastReport = it }
    }

    val saveReportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/plain"),
    ) { uri ->
        val payload = lastReport
        if (uri != null && payload != null) {
            runCatching {
                context.contentResolver.openOutputStream(uri)?.use { it.write(payload.toByteArray(Charsets.UTF_8)) }
                    ?: error("no output stream")
            }.onSuccess {
                Toast.makeText(context, t("گزارش ذخیره شد.", "Report saved."), Toast.LENGTH_SHORT).show()
            }.onFailure {
                Toast.makeText(context, t("ذخیره گزارش نشد.", "Could not save the report."), Toast.LENGTH_SHORT).show()
            }
        }
    }

    fun copyReport() {
        val payload = buildReport()
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        clipboard?.setPrimaryClip(ClipData.newPlainText("TipVoice diagnostic report", payload))
        LiveLog.add("diagnostic", "report copied chars=${payload.length}")
        Toast.makeText(context, t("گزارش تشخیصی کپی شد؛ برای آنا بفرست.", "Diagnostic report copied; send it to Ana."), Toast.LENGTH_SHORT).show()
    }

    fun shareReport() {
        val payload = buildReport()
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        clipboard?.setPrimaryClip(ClipData.newPlainText("TipVoice diagnostic report", payload))
        LiveLog.add("diagnostic", "report copied+share chars=${payload.length}")
        Toast.makeText(context, t("گزارش تشخیصی کپی شد؛ برای آنا بفرست.", "Diagnostic report copied; send it to Ana."), Toast.LENGTH_SHORT).show()
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, "TipVoice diagnostic report")
            putExtra(Intent.EXTRA_TEXT, payload)
        }
        context.startActivity(Intent.createChooser(send, t("گزارش تشخیصی برای آنا", "Diagnostic report for Ana")))
    }

    StitchScaffold(
        selected = selected,
        onSelect = onSelect,
        header = {
            StitchPageHeader(
                title = t("گزارش تشخیصی برای آنا", "Diagnostic Report for Ana"),
                subtitle = t("برای بررسی سریع وضعیت برنامه بدون هیچ متن شخصی", "Quick health check with zero personal text"),
            )
        },
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .clip(HdRadius.Card)
                .background(Hd.colors.successContainer)
                .border(1.dp, Hd.colors.success.copy(alpha = 0.25f), HdRadius.Card)
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Filled.Shield, contentDescription = null, tint = Hd.colors.success, modifier = Modifier.size(24.dp))
            Spacer(Modifier.width(10.dp))
            Text(
                t("هیچ متن گفته‌شده یا صدایی در این گزارش نیست.", "No dictated text or audio is included in this report."),
                style = MaterialTheme.typography.bodyLarge,
                color = Hd.colors.onSuccessContainer,
                modifier = Modifier.weight(1f),
            )
        }

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = ::copyReport, modifier = Modifier.weight(1f)) {
                Icon(Icons.Filled.ContentCopy, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(t("کپی", "Copy"))
            }
            OutlinedButton(onClick = ::shareReport, modifier = Modifier.weight(1f)) {
                Icon(Icons.Filled.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(t("اشتراک", "Share"))
            }
            OutlinedButton(
                onClick = {
                    if (lastReport == null) buildReport()
                    saveReportLauncher.launch(DiagnosticReport.FILE_NAME)
                },
                modifier = Modifier.weight(1f),
            ) {
                Icon(Icons.Filled.SaveAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(t("ذخیره", "Save"))
            }
        }

        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    t("اطلاعات دستگاه و نسخه", "Version & Device Info"),
                    style = MaterialTheme.typography.titleLarge,
                    color = Hd.colors.textPrimary,
                )
                DiagnosticInfoRow(t("نسخه TipVoice", "TipVoice Version"), "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
                DiagnosticInfoRow(t("سیستم‌عامل", "OS"), "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
                DiagnosticInfoRow(
                    t("سرویس درج متن", "Accessibility"),
                    if (a11yConnected) t("متصل", "Connected") else t("وصل نیست", "Not connected"),
                )
                DiagnosticInfoRow(
                    t("بسته فعال", "Active Pack"),
                    active?.packId?.ifBlank { t("ندارد", "None") } ?: t("ندارد", "None"),
                )
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    t("گزارش زنده سرویس", "Live Log Viewer"),
                    style = MaterialTheme.typography.titleLarge,
                    color = Hd.colors.textPrimary,
                    modifier = Modifier.weight(1f),
                )
                StatusPill(t("زنده", "Live"), Hd.colors.successContainer, Hd.colors.onSuccessContainer, Hd.colors.success)
            }
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(HdRadius.Card)
                    .background(Color(0xFF111317))
                    .border(1.dp, Color.White.copy(alpha = 0.10f), HdRadius.Card)
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    header(),
                    color = Color(0xFFD1FAE5),
                    fontFamily = FontFamily.Monospace,
                    fontSize = 12.sp,
                    lineHeight = 18.sp,
                )
                if (logLines.isEmpty()) {
                    Text(
                        t(
                            "هنوز رویدادی ثبت نشده است؛ حباب را روشن کن و کنار کیبورد امتحان کن.",
                            "No events yet; turn the bubble on and try it next to the keyboard.",
                        ),
                        color = Color(0xFF9CA3AF),
                        fontFamily = FontFamily.Monospace,
                        fontSize = 12.sp,
                        lineHeight = 18.sp,
                    )
                } else {
                    logLines.takeLast(80).forEach { line ->
                        Text(
                            line,
                            color = Color(0xFFD1FAE5),
                            fontFamily = FontFamily.Monospace,
                            fontSize = 12.sp,
                            lineHeight = 18.sp,
                        )
                    }
                }
            }
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = {
                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                clipboard?.setPrimaryClip(ClipData.newPlainText("TipVoice live log", LiveLog.snapshotText(header())))
                Toast.makeText(context, t("لاگ کپی شد.", "Log copied."), Toast.LENGTH_SHORT).show()
            }) { Text(t("کپی لاگ", "Copy log")) }
            OutlinedButton(onClick = {
                val send = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_SUBJECT, "TipVoice live log")
                    putExtra(Intent.EXTRA_TEXT, LiveLog.snapshotText(header()))
                }
                context.startActivity(Intent.createChooser(send, t("اشتراک‌گذاری لاگ", "Share log")))
            }) { Text(t("اشتراک‌گذاری", "Share")) }
            TextButton(onClick = { LiveLog.clear(); LastDictationDebugStore.clear() }) {
                Text(t("پاک‌کردن", "Clear"))
            }
        }
    }
}

@Composable
private fun DiagnosticInfoRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = MaterialTheme.typography.bodyLarge, color = Hd.colors.textSecondary, modifier = Modifier.weight(1f))
        Text(value, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold, color = Hd.colors.textPrimary)
    }
    HorizontalDivider(color = Hd.colors.divider.copy(alpha = 0.55f))
}

/** About tab: exact Stitch identity/privacy/update surface with real version. */
@Composable
fun AboutStitchScreen(
    selected: PrimaryTab,
    onSelect: (PrimaryTab) -> Unit,
    onOpenOnboarding: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var updateInfo by remember { mutableStateOf<ir.tipstopnetwork.tipvoice.update.UpdateInfo?>(null) }
    var updateStatus by remember { mutableStateOf<String?>(null) }
    var updateBusy by remember { mutableStateOf(false) }

    StitchScaffold(
        selected = selected,
        onSelect = onSelect,
        header = { Spacer(Modifier.height(4.dp)) },
    ) {
        Column(
            Modifier.fillMaxWidth().padding(top = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            BrandDisc(size = 96.dp)
            Text("TipVoice", style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Bold, color = Hd.colors.textPrimary)
            Text(
                t("از مجموعه TipsTopNetwork", "by TipsTopNetwork"),
                style = MaterialTheme.typography.bodyLarge,
                color = Hd.colors.primary,
            )
            Box(
                Modifier
                    .clip(HdRadius.Pill)
                    .background(Hd.colors.surfaceHigh)
                    .border(1.dp, Hd.colors.divider.copy(alpha = 0.55f), HdRadius.Pill)
                    .padding(horizontal = 14.dp, vertical = 7.dp),
            ) {
                Text(
                    "v${BuildConfig.VERSION_NAME} (Build ${BuildConfig.VERSION_CODE})",
                    style = MaterialTheme.typography.labelLarge,
                    color = Hd.colors.textSecondary,
                )
            }
        }

        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconDisc(
                        Icons.Filled.VerifiedUser,
                        container = Hd.colors.successContainer,
                        content = Hd.colors.success,
                    )
                    Spacer(Modifier.width(12.dp))
                    Text(
                        t("حریم خصوصی واقعی و آفلاین", "100% Offline Privacy"),
                        style = MaterialTheme.typography.titleLarge,
                        color = Hd.colors.textPrimary,
                        modifier = Modifier.weight(1f),
                    )
                }
                Text(
                    t(
                        "همه‌چیز داخل خود گوشی پردازش می‌شود. هیچ صدا، متن یا اطلاعاتی از گوشی شما بیرون نمی‌رود.",
                        "Everything is processed right on your phone. Nothing leaves your device—no audio, no text, no tracking.",
                    ),
                    style = MaterialTheme.typography.bodyLarge,
                    color = Hd.colors.textSecondary,
                )
            }
        }

        val info = updateInfo
        if (info != null && info.isNewer) {
            Button(
                onClick = {
                    LiveLog.add("update", "download opened in browser version=${info.versionName} source=manual")
                    runCatching { ir.tipstopnetwork.tipvoice.update.AppUpdater.openDownload(context, info) }
                        .onSuccess { updateStatus = t("دانلود رسمی در مرورگر باز شد.", "Official download opened in your browser.") }
                        .onFailure { updateStatus = t("خطا: ${it.message}", "Error: ${it.message}") }
                },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(Icons.Filled.SystemUpdate, contentDescription = null, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text(t("دانلود ${info.versionName} در مرورگر", "Download ${info.versionName} in browser"))
            }
        } else {
            Button(
                onClick = {
                    updateBusy = true
                    updateStatus = t("در حال بررسی…", "Checking…")
                    LiveLog.add("update", "manual-check start")
                    scope.launch {
                        runCatching { ir.tipstopnetwork.tipvoice.update.AppUpdater.check() }
                            .onSuccess {
                                updateInfo = it
                                LiveLog.add(
                                    "update",
                                    if (it.isNewer) "manual-check result=available version=${it.versionName} code=${it.versionCode}"
                                    else "manual-check result=up-to-date version=${it.versionName} code=${it.versionCode}",
                                )
                                updateStatus = if (it.isNewer) {
                                    t("نسخه ${it.versionName} آماده است.", "Version ${it.versionName} is ready.")
                                } else {
                                    t("آخرین بررسی: امروز • نسخه شما به‌روز است", "Last checked: Today • Up to date")
                                }
                            }
                            .onFailure {
                                LiveLog.add("update", "manual-check result=failed error=${it.javaClass.simpleName}")
                                updateStatus = t("بررسی ناموفق: ${it.message}", "Check failed: ${it.message}")
                            }
                        updateBusy = false
                    }
                },
                enabled = !updateBusy,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(Icons.Filled.SystemUpdate, contentDescription = null, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text(t("بررسی به‌روزرسانی", "Check for Updates"))
            }
        }
        Text(
            updateStatus ?: t("برای بررسی نسخه تازه، دکمه بالا را بزنید", "Tap the button above to check for a new version"),
            style = MaterialTheme.typography.bodyMedium,
            color = Hd.colors.textSecondary,
            modifier = Modifier.fillMaxWidth(),
        )

        OutlinedButton(onClick = onOpenOnboarding, modifier = Modifier.fillMaxWidth()) {
            Text(t("مجوزها و راه‌اندازی", "Permissions and setup"))
        }
        Text(
            "${AppVersion(BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE).footerPrefix()} — " +
                t(
                    "طراحی مسیر از Handy الهام گرفته است (MIT). بدون SDK ابری و آمارگیری.",
                    "Pipeline design inspired by cjpais/Handy (MIT). No cloud SDKs, no analytics.",
                ),
            style = MaterialTheme.typography.bodySmall,
            color = Hd.colors.textTertiary,
        )
    }
}

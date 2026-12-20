package ir.tipstopnetwork.tipvoice.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import ir.tipstopnetwork.tipvoice.service.TipVoiceAccessibilityService
import ir.tipstopnetwork.tipvoice.ui.components.Button
import ir.tipstopnetwork.tipvoice.ui.components.Card
import ir.tipstopnetwork.tipvoice.ui.components.GlassScreen
import ir.tipstopnetwork.tipvoice.ui.components.OutlinedButton
import ir.tipstopnetwork.tipvoice.ui.components.TextButton
import ir.tipstopnetwork.tipvoice.ui.theme.Hd
import ir.tipstopnetwork.tipvoice.ui.theme.HdMotion
import ir.tipstopnetwork.tipvoice.ui.theme.HdRadius
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.ui.draw.clip

data class PermissionStatus(
    val overlayGranted: Boolean,
    /** Enabled in system accessibility settings (setting only, insertion may still be dead). */
    val accessibilityEnabled: Boolean,
    /** Service actually bound in this process: insertion can really run. */
    val accessibilityConnected: Boolean,
    val microphoneGranted: Boolean,
    val batteryOptimizedExempt: Boolean
) {
    val accessibilityState: ir.tipstopnetwork.tipvoice.service.AccessibilityConnectionState
        get() = ir.tipstopnetwork.tipvoice.service.AccessibilityConnectionPolicy.state(
            enabledInSettings = accessibilityEnabled,
            serviceConnected = accessibilityConnected,
        )
}

fun checkPermissionStatus(context: Context, a11yConnected: Boolean = false): PermissionStatus {
    // Enabled-in-settings and actually-connected are different truths
    // (0.1.25 witness: enabled=true while the service was never re-bound
    // after the update and every insert failed). Never OR them together.
    val overlay = Settings.canDrawOverlays(context)
    val mic = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
        PackageManager.PERMISSION_GRANTED
    val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
    val batteryExempt = pm?.isIgnoringBatteryOptimizations(context.packageName) ?: false
    return PermissionStatus(
        overlayGranted = overlay,
        accessibilityEnabled = ir.tipstopnetwork.tipvoice.service.AccessibilityStatus.isEnabled(context),
        accessibilityConnected = a11yConnected,
        microphoneGranted = mic,
        batteryOptimizedExempt = batteryExempt
    )
}

@Composable
fun OnboardingScreen(
    onFinished: () -> Unit,
    profiles: List<ir.tipstopnetwork.tipvoice.data.ServerProfile> = emptyList(),
    packStatus: Map<String, ir.tipstopnetwork.tipvoice.engine.PackStatus> = emptyMap(),
    onDownloadLanguages: (Set<String>) -> Unit = {},
    initialLanguages: Set<String> = setOf("fa"),
    checkPermissions: Boolean = true,
) {
    var chosenLanguages by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(initialLanguages.sorted().joinToString(",")) }
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val a11yConnected by TipVoiceAccessibilityService.isConnected.collectAsStateWithLifecycle()

    var status by remember(a11yConnected) {
        mutableStateOf(
            if (checkPermissions) checkPermissionStatus(context, a11yConnected)
            else PermissionStatus(false, false, false, false, false)
        )
    }
    var showRestrictedHelpDialog by remember { mutableStateOf(false) }

    val micLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) {
        status = checkPermissionStatus(context, a11yConnected)
    }

    DisposableEffect(lifecycleOwner, a11yConnected) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                status = checkPermissionStatus(context, a11yConnected)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    if (showRestrictedHelpDialog) {
        AlertDialog(
            onDismissRequest = { showRestrictedHelpDialog = false },
            title = { Text(t("راهنمای تنظیم محدودشده در Android 13+", "Android 13+ Restricted Setting Help")) },
            text = {
                Text(
                    t(
                        "چون TipVoice خارج از Play Store نصب شده (نصب دستی)، اندروید اجازهٔ دسترسی‌پذیری را تا وقتی تنظیمات محدودشده را باز نکنی، مسدود می‌کند:\n\n" +
                            "1. پایین روی «باز کردن اطلاعات برنامه» بزن.\n" +
                            "2. روی منوی سه‌نقطه (⋮) در گوشهٔ بالا سمت راست بزن.\n" +
                            "3. روی «اجازهٔ تنظیمات محدودشده» بزن و با PIN یا اثرانگشت تأیید کن.\n" +
                            "4. برگرد این‌جا و روی «باز کردن دسترسی‌پذیری» بزن تا «درج متن TipVoice» را فعال کنی.",
                        "Because TipVoice is sideloaded (not from Play Store), Android blocks " +
                            "Accessibility permission until you unlock restricted settings:\n\n" +
                            "1. Tap \"Open App Info\" below.\n" +
                            "2. Tap the three-dot menu (⋮) in the top-right corner.\n" +
                            "3. Tap \"Allow restricted settings\" and confirm with your PIN/fingerprint.\n" +
                            "4. Return here and tap \"Open Accessibility\" to enable TipVoice Text Insertion."
                    )
                )
            },
            confirmButton = {
                Button(onClick = {
                    showRestrictedHelpDialog = false
                    val intent = Intent(
                        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.parse("package:${context.packageName}")
                    )
                    context.startActivity(intent)
                }) {
                    Text(t("باز کردن اطلاعات برنامه", "Open App Info"))
                }
            },
            dismissButton = {
                TextButton(onClick = { showRestrictedHelpDialog = false }) {
                    Text(t("بستن", "Close"))
                }
            }
        )
    }

    GlassScreen(title = t("راه‌اندازی TipVoice", "Set up TipVoice")) {
            Text(
                text = t(
                    "TipVoice یک حباب شناور روی کیبورد همیشگی‌ات می‌گذارد و صدایت را روی همین گوشی و به‌صورت آفلاین می‌شناسد؛ این حالت پیش‌فرض است و صدا از گوشی بیرون نمی‌رود. " +
                        "پروفایل فارسی آفلاین از اول آماده است؛ فقط پک en-fa (فارسی و انگلیسی) را در قدم بعدی دانلود کن. " +
                        "«سرور خودت» کاملاً اختیاری و به‌صورت پیش‌فرض خاموش است و فقط اگر سرور خودت را داری، بعداً می‌توانی فعالش کنی.",
                    "TipVoice puts a floating bubble over your normal keyboard and recognises your speech on this phone. " +
                        "Using your own server is optional."
                ),
                style = MaterialTheme.typography.bodyMedium
            )

            val chosenSet = chosenLanguages.split(',').filter { it.isNotEmpty() }.toSet()
            LanguageSetupCard(
                profiles = profiles,
                status = packStatus,
                chosen = chosenSet,
                onChosenChange = { chosenLanguages = it.sorted().joinToString(",") },
                onDownload = onDownloadLanguages,
            )

            PermissionStepCard(
                stepNumber = 1,
                title = t("حباب شناور روی برنامه‌ها", "Floating Bubble Overlay"),
                description = t("اجازه می‌دهد حباب کوچک دیکته روی هر برنامه‌ای دیده شود، درحالی‌که کیبورد همیشگی‌ات سر جایش می‌ماند.", "Allows the small dictation bubble to appear over any app while you keep your normal keyboard."),
                granted = status.overlayGranted,
                buttonLabel = t("اجازهٔ حباب شناور", "Grant Overlay"),
                onAction = {
                    val intent = Intent(
                        Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:${context.packageName}")
                    )
                    context.startActivity(intent)
                }
            )

            val a11yNotConnected = status.accessibilityState ==
                ir.tipstopnetwork.tipvoice.service.AccessibilityConnectionState.ENABLED_NOT_CONNECTED
            PermissionStepCard(
                stepNumber = 2,
                title = t("درج متن با دسترسی‌پذیری", "Accessibility Text Insertion"),
                description = if (a11yNotConnected) {
                    t("در تنظیمات فعال است ولی اندروید هنوز سرویس درج را وصل نکرده؛ درج کار نمی‌کند. «درج متن TipVoice» را یک بار خاموش و دوباره روشن کن تا وصل شود.", "Enabled in settings but Android has not bound the insertion service yet, so insertion cannot work. Toggle TipVoice Text Insertion off and on once to reconnect it.")
                } else {
                    t("متن دیکته‌شده را در کادر متنیِ فعال درج می‌کند و برای فرمان‌های صوتی، متن انتخاب‌شده را می‌خواند. هیچ محتوای دیگری از صفحه را نمی‌خواند، ذخیره نمی‌کند و نمی‌فرستد.", "Inserts dictated text into the focused text box and reads selected text for voice commands. Never reads, stores, or sends other screen content.")
                },
                granted = status.accessibilityConnected,
                statusLabel = when (status.accessibilityState) {
                    ir.tipstopnetwork.tipvoice.service.AccessibilityConnectionState.CONNECTED ->
                        t("وصل است", "Connected")
                    ir.tipstopnetwork.tipvoice.service.AccessibilityConnectionState.ENABLED_NOT_CONNECTED ->
                        t("فعال ولی وصل نیست", "Enabled, not connected")
                    ir.tipstopnetwork.tipvoice.service.AccessibilityConnectionState.DISABLED ->
                        t("لازم است", "Needed")
                },
                buttonLabel = if (a11yNotConnected) {
                    t("خاموش/روشن‌کردن درج متن", "Toggle Text Insertion off/on")
                } else {
                    t("باز کردن دسترسی‌پذیری", "Open Accessibility")
                },
                secondaryLabel = t("در Android 13+ مسدود شده؟", "Android 13+ blocked?"),
                onSecondaryAction = { showRestrictedHelpDialog = true },
                onAction = {
                    context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                }
            )

            PermissionStepCard(
                stepNumber = 3,
                title = t("میکروفون (و اعلان)", "Microphone (& Notification)"),
                description = t("فقط وقتی روی حباب می‌زنی یا نگهش می‌داری، صدا را با کیفیت 16 kHz و تک‌کاناله ضبط می‌کند.", "Records 16 kHz mono audio only while you tap or hold the bubble."),
                granted = status.microphoneGranted,
                buttonLabel = t("اجازهٔ میکروفون", "Grant Microphone"),
                onAction = {
                    val perms = buildList {
                        add(Manifest.permission.RECORD_AUDIO)
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            add(Manifest.permission.POST_NOTIFICATIONS)
                        }
                    }
                    micLauncher.launch(perms.toTypedArray())
                }
            )

            PermissionStepCard(
                stepNumber = 4,
                title = t("معافیت از بهینه‌سازی باتری", "Battery Optimization Exemption"),
                description = t("پیشنهاد می‌شود تا اندروید سرویس حباب شناور را در پس‌زمینه نبندد.", "Recommended so Android doesn't kill the floating bubble service in the background."),
                granted = status.batteryOptimizedExempt,
                buttonLabel = t("معافیت باتری", "Exempt Battery"),
                onAction = {
                    // No REQUEST_IGNORE_BATTERY_OPTIMIZATIONS permission (Play Protect
                    // audit 0.1.12): open the system battery-optimization list instead,
                    // where the user can exempt TipVoice manually.
                    runCatching {
                        context.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
                    }
                }
            )

            Spacer(modifier = Modifier.height(8.dp))

            val coreReady = status.overlayGranted && status.accessibilityConnected && status.microphoneGranted
            Button(
                onClick = onFinished,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(if (coreReady) t("ادامه به تنظیمات", "Continue to Settings") else t("ادامه به تنظیمات (بعداً تنظیم کن)", "Continue to Settings (Configure Later)"))
            }
    }
}

@Composable
internal fun PermissionStepCard(
    stepNumber: Int,
    title: String,
    description: String,
    granted: Boolean,
    statusLabel: String? = null,
    buttonLabel: String,
    secondaryLabel: String? = null,
    onSecondaryAction: (() -> Unit)? = null,
    onAction: () -> Unit
) {
    val hd = Hd.colors
    val accentColor by animateColorAsState(
        if (granted) hd.success else hd.danger,
        HdMotion.gentle(),
        label = "stepStatus"
    )
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "$stepNumber. $title",
                    style = MaterialTheme.typography.titleMedium
                )
                Row(
                    modifier = Modifier
                        .clip(HdRadius.Pill)
                        .background(accentColor.copy(alpha = 0.14f))
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    AnimatedContent(targetState = granted, label = "stepIcon") { ok ->
                        Icon(
                            imageVector = if (ok) Icons.Filled.Check else Icons.Filled.Close,
                            contentDescription = null,
                            tint = accentColor,
                            modifier = Modifier.size(14.dp)
                        )
                    }
                    Text(
                        text = statusLabel ?: if (granted) t("فعال شده", "Granted") else t("لازم است", "Needed"),
                        style = MaterialTheme.typography.labelMedium,
                        color = accentColor
                    )
                }
            }
            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall,
                color = hd.textSecondary
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!granted) {
                    Button(onClick = onAction) {
                        Text(buttonLabel)
                    }
                } else {
                    OutlinedButton(onClick = onAction) {
                        Text(t("باز کردن تنظیمات", "Open Settings"))
                    }
                }
                if (secondaryLabel != null && onSecondaryAction != null) {
                    TextButton(onClick = onSecondaryAction) {
                        Text(secondaryLabel)
                    }
                }
            }
        }
    }
}

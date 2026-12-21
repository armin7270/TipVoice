package ir.tipstopnetwork.tipvoice.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.Lifecycle
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import ir.tipstopnetwork.tipvoice.BuildConfig
import ir.tipstopnetwork.tipvoice.data.AppSettings
import ir.tipstopnetwork.tipvoice.version.AppVersion
import ir.tipstopnetwork.tipvoice.data.DiagnosticInput
import ir.tipstopnetwork.tipvoice.data.DiagnosticReport
import ir.tipstopnetwork.tipvoice.data.LastDictationDebugStore
import ir.tipstopnetwork.tipvoice.data.LiveLog
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import android.content.Intent
import ir.tipstopnetwork.tipvoice.data.AuthType
import ir.tipstopnetwork.tipvoice.data.DictationLanguageSwitch
import ir.tipstopnetwork.tipvoice.data.LanguageOption
import ir.tipstopnetwork.tipvoice.data.Languages
import ir.tipstopnetwork.tipvoice.data.ProfilePreset
import ir.tipstopnetwork.tipvoice.data.ProfileSecrets
import ir.tipstopnetwork.tipvoice.data.ServerProfile
import ir.tipstopnetwork.tipvoice.audio.AudioTuning
import ir.tipstopnetwork.tipvoice.audio.SessionLimit
import ir.tipstopnetwork.tipvoice.data.SettingsRepository
import ir.tipstopnetwork.tipvoice.network.ConnectionTestResult
import ir.tipstopnetwork.tipvoice.network.SttClient
import ir.tipstopnetwork.tipvoice.network.UrlPolicy
import ir.tipstopnetwork.tipvoice.service.FloatingBubbleService
import ir.tipstopnetwork.tipvoice.ui.components.Button
import ir.tipstopnetwork.tipvoice.ui.components.Card
import ir.tipstopnetwork.tipvoice.ui.components.FilterChip
import ir.tipstopnetwork.tipvoice.ui.components.GlassScreen
import ir.tipstopnetwork.tipvoice.ui.components.IconButton
import ir.tipstopnetwork.tipvoice.ui.components.NavRow
import ir.tipstopnetwork.tipvoice.ui.theme.Hd
import ir.tipstopnetwork.tipvoice.ui.components.OutlinedButton
import ir.tipstopnetwork.tipvoice.ui.components.Switch
import ir.tipstopnetwork.tipvoice.ui.components.TextButton
import ir.tipstopnetwork.tipvoice.service.AccessibilityRecovery
import ir.tipstopnetwork.tipvoice.service.AccessibilityStatus
import ir.tipstopnetwork.tipvoice.service.TipVoiceAccessibilityService
import kotlinx.coroutines.launch

@Composable
fun SettingsScreen(
    repository: SettingsRepository,
    onOpenOnboarding: () -> Unit,
    onNavigate: (Route) -> Unit = {},
    onEditLanguages: (profileId: String) -> Unit = { onNavigate(Route.LANGUAGES) },
    /** Opens the language packs screen; with a profile id it picks that profile's pack. */
    onOpenPacks: (profileId: String?) -> Unit = {}
) {
    val context = LocalContext.current
    val packStatus by ((context.applicationContext as? ir.tipstopnetwork.tipvoice.TipVoiceApp)?.packStore?.status
        ?: kotlinx.coroutines.flow.MutableStateFlow(emptyMap())).collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val settings by repository.settingsFlow.collectAsStateWithLifecycle(initialValue = AppSettings())
    val bubbleRunning by FloatingBubbleService.isRunning.collectAsStateWithLifecycle()
    val a11yLive by TipVoiceAccessibilityService.isConnected.collectAsStateWithLifecycle()
    val lifecycleOwner = LocalLifecycleOwner.current
    var a11yEnabled by remember { mutableStateOf(AccessibilityStatus.isEnabled(context)) }
    DisposableEffect(lifecycleOwner, a11yLive) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                a11yEnabled = AccessibilityStatus.isEnabled(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        a11yEnabled = AccessibilityStatus.isEnabled(context)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    // Enabled in settings is not connected (0.1.29 witness): keep both.
    val a11yConnected = a11yLive
    val a11yHealth = AccessibilityRecovery.health(a11yEnabled, a11yLive)
    val lastDebug by LastDictationDebugStore.lastDebug.collectAsStateWithLifecycle()

    var showPresetDialog by remember { mutableStateOf(false) }

    // Editable fields bound to the currently selected profile
    var editingProfileId by remember { mutableStateOf<String?>(null) }
    var profileName by remember { mutableStateOf("") }
    var profilePreset by remember { mutableStateOf(ProfilePreset.TAILSCALE_HTTP) }
    var baseUrl by remember { mutableStateOf("") }
    var authType by remember { mutableStateOf(AuthType.BEARER) }
    var bearerToken by remember { mutableStateOf("") }
    var basicUsername by remember { mutableStateOf("") }
    var basicPassword by remember { mutableStateOf("") }
    var customHeaderName by remember { mutableStateOf("") }
    var customHeaderValue by remember { mutableStateOf("") }
    var showSecret by remember { mutableStateOf(false) }
    var sttModel by remember { mutableStateOf(AppSettings.DEFAULT_STT_MODEL) }
    var trustUserCa by remember { mutableStateOf(false) }

    var cleanupEnabled by remember { mutableStateOf(false) }
    var llmUrl by remember { mutableStateOf("") }
    var llmApiKey by remember { mutableStateOf("") }
    var showLlmKey by remember { mutableStateOf(false) }
    var llmModel by remember { mutableStateOf("") }
    var llmPrompt by remember { mutableStateOf(AppSettings.DEFAULT_CLEANUP_PROMPT) }


    var testingConnection by remember { mutableStateOf(false) }
    var testResult by remember { mutableStateOf<ConnectionTestResult?>(null) }
    var statusBanner by remember { mutableStateOf<String?>(null) }

    // Expand a profile after it is created, or if the one being edited was deleted.
    LaunchedEffect(settings.profiles.map { it.id }, settings.activeProfileId) {
        if (editingProfileId == null || settings.profiles.none { it.id == editingProfileId }) {
            editingProfileId = settings.activeProfile?.id
        }
    }

    // Sync form state whenever the expanded profile changes.
    LaunchedEffect(editingProfileId) {
        val active = settings.profiles.firstOrNull { it.id == editingProfileId }
        if (active != null) {
            profileName = active.name
            profilePreset = active.preset
            baseUrl = active.baseUrl
            authType = active.authType
            customHeaderName = active.customHeaderName
            sttModel = active.sttModel
            trustUserCa = active.trustUserCa
            cleanupEnabled = active.cleanupEnabled
            llmUrl = active.llmUrl
            llmModel = active.llmModel
            llmPrompt = active.llmPrompt

            val secrets = repository.loadSecrets(active.id)
            bearerToken = secrets.bearerToken
            basicUsername = secrets.basicUsername
            basicPassword = secrets.basicPassword
            customHeaderValue = secrets.customHeaderValue
            llmApiKey = secrets.llmApiKey
            testResult = null
            statusBanner = null
        }
    }

    val sttClient = remember { SttClient() }

    val editingOnDevice = settings.profiles.firstOrNull { it.id == editingProfileId }?.isOnDevice == true
    val urlValidationError = remember(baseUrl, editingOnDevice) {
        when {
            editingOnDevice -> null
            baseUrl.isBlank() -> t("نشانی سرورت را وارد کن.", "Enter your server URL.")
            else -> runCatching { UrlPolicy.validateUrl(baseUrl) }.exceptionOrNull()?.message
        }
    }

    val llmUrlValidationError = remember(llmUrl, cleanupEnabled) {
        if (!cleanupEnabled || llmUrl.isBlank()) null
        else runCatching { UrlPolicy.validateUrl(llmUrl) }.exceptionOrNull()?.message
    }

    fun buildDraftProfile(): Pair<ServerProfile, ProfileSecrets> {
        val profile = ServerProfile(
            id = editingProfileId ?: ServerProfile.fromPreset(profilePreset).id,
            name = profileName.trim().ifEmpty { profilePreset.label },
            preset = profilePreset,
            baseUrl = baseUrl.trim(),
            authType = authType,
            customHeaderName = customHeaderName.trim(),
            sttModel = sttModel.trim().ifEmpty { AppSettings.DEFAULT_STT_MODEL },
            cleanupEnabled = cleanupEnabled,
            llmUrl = llmUrl.trim(),
            llmModel = llmModel.trim(),
            llmPrompt = llmPrompt.trim().ifEmpty { AppSettings.DEFAULT_CLEANUP_PROMPT },
            trustUserCa = trustUserCa,
            languages = settings.profiles.firstOrNull { it.id == editingProfileId }?.languages ?: emptyList(),
            enabled = settings.profiles.firstOrNull { it.id == editingProfileId }?.enabled ?: true,
            engine = settings.profiles.firstOrNull { it.id == editingProfileId }?.engine ?: ir.tipstopnetwork.tipvoice.data.SpeechEngine.SERVER,
            packId = settings.profiles.firstOrNull { it.id == editingProfileId }?.packId ?: ""
        )
        val secrets = ProfileSecrets(
            bearerToken = bearerToken.trim(),
            basicUsername = basicUsername.trim(),
            basicPassword = basicPassword,
            customHeaderValue = customHeaderValue.trim(),
            llmApiKey = llmApiKey.trim()
        )
        return profile to secrets
    }

    if (showPresetDialog) {
        AlertDialog(
            onDismissRequest = { showPresetDialog = false },
            title = { Text(t("پروفایل تازه", "New profile")) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = {
                            showPresetDialog = false
                            val created = ServerProfile.onDevice(packId = "")
                            scope.launch {
                                repository.saveProfile(created, ProfileSecrets(), setActive = true)
                                onOpenPacks(created.id)
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            Text(t("روی گوشی (آفلاین)", "On this phone"), style = MaterialTheme.typography.titleSmall)
                            Text(t("پک زبان را دانلود کن؛ آفلاین کار می‌کند.", "Download a language pack. Works offline."), style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    Text(
                        t("یا سرور خودت (اختیاری):", "Or your own server:"),
                        style = MaterialTheme.typography.bodyMedium
                    )
                    ProfilePreset.entries.forEach { preset ->
                        OutlinedButton(
                            onClick = {
                                showPresetDialog = false
                                val created = ServerProfile.fromPreset(preset)
                                scope.launch {
                                    repository.saveProfile(created, ProfileSecrets(), setActive = true)
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.fillMaxWidth()) {
                                Text(preset.label, style = MaterialTheme.typography.titleSmall)
                                Text(preset.urlPlaceholder, style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { showPresetDialog = false }) {
                    Text(t("لغو", "Cancel"))
                }
            }
        )
    }

    GlassScreen(
        title = "TipVoice",
        actions = {
            TextButton(onClick = onOpenOnboarding) {
                Text(t("مجوزها", "Permissions"))
            }
        }
    ) {
            // Accessibility repair banner (0.1.29): app-open detection for
            // enabled-but-not-connected, with the one-tap repair route.
            if (a11yHealth != AccessibilityRecovery.Health.CONNECTED) {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            t("درج متن وصل نیست", "Text insertion is not connected"),
                            style = MaterialTheme.typography.titleMedium,
                            color = Hd.colors.danger
                        )
                        Text(
                            if (a11yHealth == AccessibilityRecovery.Health.ENABLED_NOT_CONNECTED) {
                                t(
                                    "دسترسی‌پذیری TipVoice روشن است ولی وصل نیست؛ برای همین متن درج نمی‌شود. «درستش کن» را بزن و «درج متن TipVoice» را یک بار خاموش و دوباره روشن کن، بعد برگرد این‌جا؛ خودم تشخیص می‌دهم.",
                                    "TipVoice accessibility is on but not connected, so text cannot be inserted. Tap Fix, turn TipVoice Text Insertion off and on once, then come back here."
                                )
                            } else {
                                t(
                                    "دسترسی‌پذیری TipVoice خاموش است؛ بدون آن متن درج نمی‌شود. «درستش کن» را بزن و «درج متن TipVoice» را روشن کن.",
                                    "TipVoice accessibility is off; text cannot be inserted without it. Tap Fix and turn TipVoice Text Insertion on."
                                )
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = Hd.colors.textSecondary
                        )
                        Button(onClick = { AccessibilityStatus.openSettings(context) }) {
                            Text(t("درستش کن", "Fix it"))
                        }
                    }
                }
            }

            // UI language: Persian default, English optional.
            Card(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(t("زبان برنامه", "App language"), style = MaterialTheme.typography.titleMedium)
                        Text(
                            t("فارسی پیش‌فرض است و راست‌چین نمایش داده می‌شود.", "Persian is the default and is shown right-to-left."),
                            style = MaterialTheme.typography.bodySmall, color = Hd.colors.textSecondary
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (settings.uiLanguage == "en") {
                            OutlinedButton(onClick = { scope.launch { repository.setUiLanguage("fa") } }) { Text("فارسی") }
                            Button(onClick = {}) { Text("English") }
                        } else {
                            Button(onClick = {}) { Text("فارسی") }
                            OutlinedButton(onClick = { scope.launch { repository.setUiLanguage("en") } }) { Text("English") }
                        }
                    }
                }
            }


            // Dictation language: Persian (default) or Azerbaijani Turkish in Perso-Arabic script.
            run {
                val currentLang = DictationLanguageSwitch.currentCode(settings.profiles, settings.activeProfileId)
                val azPack = ir.tipstopnetwork.tipvoice.engine.ModelPacks.find(DictationLanguageSwitch.AZERBAIJANI_PACK_ID)
                val azStatus = packStatus[DictationLanguageSwitch.AZERBAIJANI_PACK_ID]
                val packStore = (context.applicationContext as? ir.tipstopnetwork.tipvoice.TipVoiceApp)?.packStore
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(t("زبان دیکته", "Dictation language"), style = MaterialTheme.typography.titleMedium)
                        Text(
                            t(
                                "فارسی پیش‌فرض است. ترکی آذربایجانی با پک جداگانهٔ tr-az روی همین گوشی و آفلاین کار می‌کند و متنش با خط فارسی نوشته می‌شود، نه لاتین. پک بر پایهٔ آذربایجانی معیار است؛ لهجهٔ ارومیه و وام‌واژه‌های فارسی ممکن است گاهی خطا بدهد.",
                                "Persian is the default. Azerbaijani Turkish runs offline with the separate tr-az pack and is written in Perso-Arabic script, never Latin. The pack is standard Azerbaijani; the Urmia dialect and Persian loanwords may sometimes err."
                            ),
                            style = MaterialTheme.typography.bodySmall, color = Hd.colors.textSecondary
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(
                                selected = currentLang == "fa",
                                onClick = { scope.launch { repository.setDictationLanguage("fa") } },
                                label = { Text(t("فارسی", "Persian")) }
                            )
                            FilterChip(
                                selected = currentLang == "az",
                                onClick = { scope.launch { repository.setDictationLanguage("az") } },
                                label = { Text(t("ترکی آذربایجانی (خط فارسی)", "Azerbaijani (Perso-Arabic)")) }
                            )
                        }
                        when (azStatus) {
                            is ir.tipstopnetwork.tipvoice.engine.PackStatus.Installed -> Text(
                                t("پک آذربایجانی (tr-az) دانلود شده و آماده است.", "The Azerbaijani pack (tr-az) is downloaded and ready."),
                                style = MaterialTheme.typography.bodySmall, color = Hd.colors.success
                            )
                            is ir.tipstopnetwork.tipvoice.engine.PackStatus.Downloading -> {
                                androidx.compose.material3.LinearProgressIndicator(
                                    progress = { azStatus.fraction },
                                    modifier = Modifier.fillMaxWidth(),
                                    color = Hd.colors.accent,
                                    trackColor = Hd.colors.divider,
                                )
                                Text(
                                    t(
                                        "در حال دانلود پک آذربایجانی: ${ir.tipstopnetwork.tipvoice.engine.ModelPacks.formatMb(azStatus.doneBytes)} از ${ir.tipstopnetwork.tipvoice.engine.ModelPacks.formatMb(azStatus.totalBytes)} · ${(azStatus.fraction * 100).toInt()}%" +
                                            (if (azStatus.sourceLabelFa.isNotEmpty()) " · منبع: ${azStatus.sourceLabelFa}" else "") +
                                            (if (azStatus.bytesPerSecond > 0) " · ${ir.tipstopnetwork.tipvoice.engine.ModelPacks.formatSpeed(azStatus.bytesPerSecond)}" else ""),
                                        "Downloading the Azerbaijani pack: ${ir.tipstopnetwork.tipvoice.engine.ModelPacks.formatMb(azStatus.doneBytes)} of ${ir.tipstopnetwork.tipvoice.engine.ModelPacks.formatMb(azStatus.totalBytes)} · ${(azStatus.fraction * 100).toInt()}%" +
                                            (if (azStatus.sourceLabelEn.isNotEmpty()) " · source: ${azStatus.sourceLabelEn}" else "") +
                                            (if (azStatus.bytesPerSecond > 0) " · ${ir.tipstopnetwork.tipvoice.engine.ModelPacks.formatSpeed(azStatus.bytesPerSecond)}" else "")
                                    ),
                                    style = MaterialTheme.typography.bodySmall, color = Hd.colors.textSecondary
                                )
                                OutlinedButton(onClick = { azPack?.let { packStore?.cancel(it) } }) {
                                    Text(t("لغو دانلود", "Cancel download"))
                                }
                            }
                            is ir.tipstopnetwork.tipvoice.engine.PackStatus.Paused -> {
                                Text(
                                    t("دانلود نیمه‌کاره نگه داشته شده: ${(azStatus.fraction * 100).toInt()}% — ادامه از همان‌جا می‌رود و اگر منبعی کند یا قطع شود خودش منبع را عوض می‌کند.", "Partial download kept: ${(azStatus.fraction * 100).toInt()}% — resuming continues from there and switches source by itself if one is slow or drops."),
                                    style = MaterialTheme.typography.bodySmall, color = Hd.colors.textSecondary
                                )
                                Button(onClick = { azPack?.let { packStore?.download(it) } }, modifier = Modifier.fillMaxWidth()) {
                                    Text(t("ادامه دانلود پک آذربایجانی", "Resume the Azerbaijani pack download"))
                                }
                            }
                            is ir.tipstopnetwork.tipvoice.engine.PackStatus.Failed -> {
                                Text(azStatus.message, style = MaterialTheme.typography.bodySmall, color = Hd.colors.danger)
                                Button(onClick = { azPack?.let { packStore?.download(it) } }, modifier = Modifier.fillMaxWidth()) {
                                    Text(t("تلاش دوباره برای دانلود پک آذربایجانی", "Retry the Azerbaijani pack download"))
                                }
                            }
                            else -> Button(
                                onClick = { azPack?.let { packStore?.download(it) } },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    t(
                                        "دانلود پک آذربایجانی آذربایجانی (tr-az، حدود ${azPack?.let { ir.tipstopnetwork.tipvoice.engine.ModelPacks.formatMb(it.downloadBytes) } ?: ""})",
                                        "Download the Azerbaijani pack (tr-az, about ${azPack?.let { ir.tipstopnetwork.tipvoice.engine.ModelPacks.formatMb(it.downloadBytes) } ?: ""})"
                                    )
                                )
                            }
                        }
                        Text(
                            t(
                                "پک فقط با زدن دانلود می‌آید، از Google Drive و GitHub (هرکدام سالم و سریع‌تر بود) با ادامهٔ خودکار دانلود می‌شود، با SHA-256 ثابت بررسی می‌شود و در حافظهٔ خصوصی برنامه می‌ماند؛ مدل tinyasr با مجوز GPL-3.0-or-later است. روی کارت حباب هم با نگه‌داشتن حباب می‌توانی زبان را سریع عوض کنی.",
                                "The pack downloads only when you tap, from Google Drive or GitHub (whichever is healthy and faster) with automatic resume, is checked against a fixed SHA-256 and stays in private storage; the tinyasr model is GPL-3.0-or-later. Long-press the bubble to switch language quickly."
                            ),
                            style = MaterialTheme.typography.bodySmall, color = Hd.colors.textTertiary
                        )
                    }
                }
            }

            // Persian-first status: active profile + pack, with exact next step.
            run {
                val active = settings.activeProfile
                val pack = active?.takeIf { it.isOnDevice }?.let { ir.tipstopnetwork.tipvoice.engine.ModelPacks.find(it.packId) }
                val packState = pack?.let { packStatus[it.id] }
                val packReady = packState is ir.tipstopnetwork.tipvoice.engine.PackStatus.Installed
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            t("فارسی آفلاین روی گوشی", "Offline Persian on this phone"),
                            style = MaterialTheme.typography.titleMedium
                        )
                        Text(
                            when {
                                active == null -> t("هنوز پروفایلی فعال نیست.", "No profile is active yet.")
                                !active.isOnDevice -> t(
                                    "پروفایل فعال «${active.name}» روی سرور خودت است؛ سرور اختیاری است و ما هیچ سروری فعال نکرده‌ایم.",
                                    "The active profile \"${active.name}\" uses your own server; a server is optional and we enabled none."
                                )
                                packReady -> t(
                                    "پروفایل «${active.name}» فعال است و پک فارسی (en-fa) نصب شده؛ کنار Gboard روی حباب بزن و فارسی صحبت کن.",
                                    "Profile \"${active.name}\" is active and the Persian pack (en-fa) is installed; tap the bubble next to Gboard and speak Persian."
                                )
                                else -> t(
                                    "پروفایل «${active.name}» فعال است ولی پک فارسی (en-fa) هنوز دانلود نشده؛ قدم بعدی: دکمه زیر را بزن و پک را دانلود کن.",
                                    "Profile \"${active.name}\" is active but the Persian pack (en-fa) is not downloaded yet; next step: tap below and download it."
                                )
                            },
                            style = MaterialTheme.typography.bodySmall, color = Hd.colors.textSecondary
                        )
                        if (active?.isOnDevice == true && !packReady) {
                            Button(onClick = { onOpenPacks(active.id) }, modifier = Modifier.fillMaxWidth()) {
                                Text(t("دانلود پک فارسی (en-fa)", "Download the Persian pack (en-fa)"))
                            }
                        }
                        Text(
                            t(
                                "«روی گوشی» یعنی آفلاین و پیش‌فرض ما؛ صدا از گوشی بیرون نمی‌رود. «سرور خودت» اختیاری و پیش‌فرض خاموش است و فقط وقتی فعال می‌شود که خودت سرور داشته باشی و نشانی‌اش را وارد کنی.",
                                "\"On this phone\" means offline and is our default; audio never leaves the phone. \"Your own server\" is optional, off by default, and only turns on when you have a server and enter its address."
                            ),
                            style = MaterialTheme.typography.bodySmall, color = Hd.colors.textSecondary
                        )
                        Text(
                            t(
                                "بخش «فایل» برای رونویسی فایل صوتی آماده است: ویس، جلسه یا سخنرانی با پسوند m4a/mp3/ogg/wav را بده تا متن و خروجی بگیری؛ برای دیکته روزانه لازم نیست.",
                                "The Files tab transcribes ready audio: give it a voice note, meeting or lecture (m4a/mp3/ogg/wav) and get text out; daily dictation does not need it."
                            ),
                            style = MaterialTheme.typography.bodySmall, color = Hd.colors.textSecondary
                        )
                    }
                }
            }

            SectionHeader(t("پروفایل‌ها", "Profiles"), t("هر پروفایل یا «روی گوشی» آفلاین است یا روی «سرور خودت»؛ سرور اختیاری و پیش‌فرض خاموش است.", "Each profile runs on this phone or on your own server, with its own languages and cleanup."))

            if (settings.profiles.none { it.isOnDevice }) {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(t("دانلود زبان", "Download a language"), style = MaterialTheme.typography.titleMedium)
                        Text(
                            t("روی گوشی یعنی بدون سرور و آفلاین؛ پک زبان را دانلود کن تا صدا روی خود گوشی به متن تبدیل شود. این پیش‌فرض ماست.", "Dictate on this phone, with no server. Pick a language pack and TipVoice recognises speech offline."),
                            style = MaterialTheme.typography.bodySmall,
                            color = Hd.colors.textSecondary,
                        )
                        Button(onClick = { onOpenPacks(null) }, modifier = Modifier.fillMaxWidth()) {
                            Text(t("دانلود زبان", "Download a language"))
                        }
                        TextButton(onClick = onOpenOnboarding) {
                            Text(t("نمایش دوباره راه‌اندازی", "Show setup again"))
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (settings.profiles.isNotEmpty()) {
                        TextButton(onClick = {
                            val exported = repository.exportProfilesWithoutSecrets(settings.profiles)
                            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                            clipboard?.setPrimaryClip(ClipData.newPlainText("TipVoice profiles", exported))
                            Toast.makeText(context, t("پروفایل‌ها بدون رازها کپی شدند.", "Exported profiles JSON (no secrets) to clipboard."), Toast.LENGTH_SHORT).show()
                        }) {
                            Text(t("خروجی", "Export"))
                        }
                    }
                    Button(onClick = { showPresetDialog = true }) {
                        Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Text(t(" تازه", " New"))
                    }
                }
            }

            if (settings.profiles.isEmpty()) {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(t("هنوز پروفایلی نیست", "No profiles yet"), style = MaterialTheme.typography.titleMedium)
                        Text(
                            t("برای دیکته روی گوشی پک زبان دانلود کن، یا اگر سرور خودت را داری آن را اضافه کن.", "Download a language pack to dictate on this phone, or add your own server."),
                            style = MaterialTheme.typography.bodySmall
                        )
                        Button(onClick = { showPresetDialog = true }) {
                            Text(t("ساخت پروفایل اول", "Create First Profile"))
                        }
                    }
                }
            } else {
                ProfilesSection(
                    profiles = settings.profiles,
                    activeId = settings.activeProfile?.id,
                    expandedId = editingProfileId,
                    onToggleExpanded = { id ->
                        if (editingProfileId == id) {
                            editingProfileId = null
                        } else {
                            editingProfileId = id
                            val p = settings.profiles.firstOrNull { it.id == id }
                            if (p?.enabled == true) {
                                scope.launch { repository.setActiveProfile(id) }
                            }
                        }
                    },
                    onEnabledChange = { id, enabled ->
                        scope.launch {
                            val ok = repository.setProfileEnabled(id, enabled)
                            if (!ok) {
                                Toast.makeText(context, t("حداقل یک پروفایل باید روشن بماند.", "Keep at least one profile on."), Toast.LENGTH_SHORT).show()
                            }
                        }
                    },
                ) { profile ->
                val onDevice = profile.isOnDevice
                EngineChooser(profile.engine) { engine ->
                    scope.launch { repository.setProfileEngine(profile.id, engine) }
                }
                if (onDevice) {
                    ProfilePackRow(profile.packId, packStatus[profile.packId]) { onOpenPacks(profile.id) }
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onEditLanguages(profile.id) },
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                        Text(t("زبان‌ها", "Languages"), style = MaterialTheme.typography.titleMedium)
                        Text(
                            t("برای دقت بیشتر این پروفایل را روی یک زبان قفل کن.", "Lock this profile to one language for the most accurate results."),
                            style = MaterialTheme.typography.bodySmall,
                            color = Hd.colors.textSecondary
                        )
                    }
                    Text(
                        Languages.summary(profile.languageCodes),
                        style = MaterialTheme.typography.bodyMedium,
                        color = Hd.colors.accent
                    )
                }

                OutlinedTextField(
                    value = profileName,
                    onValueChange = { profileName = it },
                    label = { Text(t("نام پروفایل", "Profile Name")) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                if (!onDevice) {
                OutlinedTextField(
                    value = baseUrl,
                    onValueChange = { baseUrl = it },
                    label = { Text(t("نشانی سرور خودت", "Your server URL") + " (${profilePreset.urlPlaceholder})") },
                    singleLine = true,
                    isError = urlValidationError != null,
                    supportingText = urlValidationError?.let { err -> { Text(err) } },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    modifier = Modifier.fillMaxWidth()
                )

                Text(t("احراز هویت", "Authentication"), style = MaterialTheme.typography.labelLarge)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val allowedAuthTypes = if (profilePreset == ProfilePreset.PUBLIC_HTTPS) {
                        AuthType.entries
                    } else {
                        listOf(AuthType.NONE, AuthType.BEARER, AuthType.BASIC, AuthType.CUSTOM_HEADER)
                    }
                    allowedAuthTypes.forEach { type ->
                        FilterChip(
                            selected = authType == type,
                            onClick = { authType = type },
                            label = { Text(type.label) }
                        )
                    }
                }

                when (authType) {
                    AuthType.NONE -> Unit
                    AuthType.BEARER -> {
                        OutlinedTextField(
                            value = bearerToken,
                            onValueChange = { bearerToken = it },
                            label = { Text(t("کلید Bearer (رمزنگاری‌شده ذخیره می‌شود)", "Bearer API Key (stored encrypted)")) },
                            singleLine = true,
                            visualTransformation = if (showSecret) VisualTransformation.None else PasswordVisualTransformation(),
                            trailingIcon = {
                                IconButton(onClick = { showSecret = !showSecret }) {
                                    Icon(
                                        imageVector = if (showSecret) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                        contentDescription = t("نمایش یا پنهان‌کردن راز", "Toggle secret visibility")
                                    )
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    AuthType.BASIC -> {
                        OutlinedTextField(
                            value = basicUsername,
                            onValueChange = { basicUsername = it },
                            label = { Text(t("نام کاربری HTTP Basic", "HTTP Basic Username")) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = basicPassword,
                            onValueChange = { basicPassword = it },
                            label = { Text(t("رمز HTTP Basic (رمزنگاری‌شده ذخیره می‌شود)", "HTTP Basic Password (stored encrypted)")) },
                            singleLine = true,
                            visualTransformation = if (showSecret) VisualTransformation.None else PasswordVisualTransformation(),
                            trailingIcon = {
                                IconButton(onClick = { showSecret = !showSecret }) {
                                    Icon(
                                        imageVector = if (showSecret) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                        contentDescription = t("نمایش یا پنهان‌کردن رمز", "Toggle password visibility")
                                    )
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    AuthType.CUSTOM_HEADER -> {
                        OutlinedTextField(
                            value = customHeaderName,
                            onValueChange = { customHeaderName = it },
                            label = { Text(t("نام هدر (مثل X-API-Key)", "Header Name (e.g. X-API-Key)")) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = customHeaderValue,
                            onValueChange = { customHeaderValue = it },
                            label = { Text(t("مقدار هدر (رمزنگاری‌شده ذخیره می‌شود)", "Header Value (stored encrypted)")) },
                            singleLine = true,
                            visualTransformation = if (showSecret) VisualTransformation.None else PasswordVisualTransformation(),
                            trailingIcon = {
                                IconButton(onClick = { showSecret = !showSecret }) {
                                    Icon(
                                        imageVector = if (showSecret) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                        contentDescription = t("نمایش یا پنهان‌کردن مقدار هدر", "Toggle header value visibility")
                                    )
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }

                OutlinedTextField(
                    value = sttModel,
                    onValueChange = { sttModel = it },
                    label = { Text(t("مدل تبدیل صدا (مثل whisper-large-v3-turbo)", "STT Model (e.g. whisper-large-v3-turbo)")) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(t("اعتماد به گواهی TLS خودم", "Trust my own CA (user-added TLS certificates)"), style = MaterialTheme.typography.bodyMedium)
                        Text(
                            t("پیش‌فرض خاموش است؛ فقط برای سرور HTTPS خصوصی با گواهی خودت روشن کن.", "Off by default. Enable only for private HTTPS servers signed by your own CA."),
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    Switch(
                        checked = trustUserCa,
                        onCheckedChange = { trustUserCa = it }
                    )
                }
                }

                // --- Per-Profile Optional AI Cleanup ---
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(t("پاک‌سازی هوشمند (اختیاری)", "AI Cleanup (Optional)"), style = MaterialTheme.typography.titleMedium)
                        Text(
                            t("به /v1/chat/completions وصل می‌شود؛ در خطا یا بعد از ۳ ثانیه متن خام برمی‌گردد.", "Calls /v1/chat/completions. Falls back to raw text on error or after 3 s."),
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    Switch(
                        checked = cleanupEnabled,
                        onCheckedChange = { cleanupEnabled = it }
                    )
                }

                if (cleanupEnabled) {
                    OutlinedTextField(
                        value = llmUrl,
                        onValueChange = { llmUrl = it },
                        label = { Text(t("نشانی سرور مدل زبانی (مثل http://100.x.y.z:11434)", "LLM Server URL (e.g. http://100.x.y.z:11434)")) },
                        singleLine = true,
                        isError = llmUrlValidationError != null,
                        supportingText = llmUrlValidationError?.let { err -> { Text(err) } },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                        modifier = Modifier.fillMaxWidth()
                    )

                    OutlinedTextField(
                        value = llmApiKey,
                        onValueChange = { llmApiKey = it },
                        label = { Text(t("کلید API مدل زبانی (اختیاری، رمزنگاری‌شده)", "LLM API Key (optional, stored encrypted)")) },
                        singleLine = true,
                        visualTransformation = if (showLlmKey) VisualTransformation.None else PasswordVisualTransformation(),
                        trailingIcon = {
                            IconButton(onClick = { showLlmKey = !showLlmKey }) {
                                Icon(
                                    imageVector = if (showLlmKey) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                    contentDescription = t("نمایش یا پنهان‌کردن کلید مدل", "Toggle LLM key visibility")
                                )
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    )

                    OutlinedTextField(
                        value = llmModel,
                        onValueChange = { llmModel = it },
                        label = { Text(t("مدل زبانی (مثل qwen2.5:7b)", "LLM Model (e.g. qwen2.5:7b)")) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    OutlinedTextField(
                        value = llmPrompt,
                        onValueChange = { llmPrompt = it },
                        label = { Text(t("پرامپت سیستم پاک‌سازی", "Cleanup System Prompt")) },
                        minLines = 3,
                        modifier = Modifier.fillMaxWidth()
                    )

                    TextButton(onClick = { llmPrompt = AppSettings.DEFAULT_CLEANUP_PROMPT }) {
                        Text(t("بازنشانی پرامپت", "Reset prompt to default"))
                    }
                }

                // --- Save / Test Connection / Delete Profile ---
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Button(
                        enabled = (onDevice || urlValidationError == null) && llmUrlValidationError == null,
                        onClick = {
                            val (draftProfile, draftSecrets) = buildDraftProfile()
                            scope.launch {
                                repository.saveProfile(draftProfile, draftSecrets, setActive = true)
                                statusBanner = "Saved profile '${draftProfile.name}'."
                            }
                        }
                    ) {
                        Text(t("ذخیره پروفایل", "Save Profile"))
                    }

                    if (!onDevice) OutlinedButton(
                        enabled = !testingConnection,
                        onClick = {
                            val (draftProfile, draftSecrets) = buildDraftProfile()
                            scope.launch {
                                testingConnection = true
                                testResult = null
                                if (urlValidationError == null && llmUrlValidationError == null) {
                                    repository.saveProfile(draftProfile, draftSecrets, setActive = true)
                                }
                                testResult = sttClient.testConnection(
                                    profile = draftProfile,
                                    secrets = draftSecrets,
                                    language = Languages.optionFor(
                                        settings.profiles.firstOrNull { it.id == editingProfileId }?.languageCodes
                                            ?: emptySet()
                                    )
                                )
                                testingConnection = false
                            }
                        }
                    ) {
                        if (testingConnection) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                        } else {
                            Text(t("آزمایش اتصال", "Test connection"))
                        }
                    }

                    Spacer(modifier = Modifier.weight(1f))

                    editingProfileId?.let { idToDelete ->
                        IconButton(onClick = {
                            scope.launch {
                                repository.deleteProfile(idToDelete)
                                testResult = null
                                statusBanner = t("پروفایل حذف شد.", "Profile deleted.")
                            }
                        }) {
                            Icon(Icons.Default.Delete, contentDescription = t("حذف پروفایل", "Delete profile"))
                        }
                    }
                }

                testResult?.let { res ->
                    val statusPart = res.httpStatus?.let { "HTTP $it · " } ?: ""
                    Text(
                        text = "${statusPart}${res.latencyMs} ms — ${res.reason}",
                        color = if (res.success) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodyMedium
                    )
                }

                statusBanner?.let { msg ->
                    Text(msg, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodySmall)
                }
                }
            }


            SectionHeader(t("عمومی", "General"), t("حباب شناور، تاریخچه و فهرست‌های واژه.", "The floating droplet, history and your word lists."))

            // --- Floating Bubble Control Card ---
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(t("حباب شناور دیکته", "Floating Dictation Bubble") + if (bubbleRunning) t(" · در حال اجرا", " · running") else t(" · متوقف", " · stopped"), style = MaterialTheme.typography.titleMedium)
                            Text(
                                text = if (a11yConnected) {
                                    t("برای دیکته روی حباب بزن؛ نگه‌داشتن حباب پروفایل را عوض می‌کند.", "Tap bubble to dictate; long-press bubble to switch profile.")
                                } else {
                                    t("دسترسی‌پذیری فعال نیست؛ از «مجوزها» فعالش کن.", "Accessibility not enabled — tap Permissions to set up.")
                                },
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                        Switch(
                            checked = settings.bubbleEnabled,
                            onCheckedChange = { enable ->
                                scope.launch { repository.setBubbleEnabled(enable) }
                                if (enable) FloatingBubbleService.startIfReady(context, "settings-switch")
                                else FloatingBubbleService.stop(context)
                            }
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            t("حباب فقط وقتی کیبورد باز است دیده شود", "Show bubble only when the keyboard is open"),
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.weight(1f)
                        )
                        Switch(
                            checked = settings.autoHideBubble,
                            onCheckedChange = { scope.launch { repository.setAutoHideBubble(it) } }
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            t("توقف خودکار ضبط با سکوت", "Auto-stop recording on silence (VAD)"),
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.weight(1f)
                        )
                        Switch(
                            checked = settings.vadAutoStopEnabled,
                            onCheckedChange = { scope.launch { repository.setVadAutoStopEnabled(it) } }
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                t("مکث تطبیقی (پایان جمله را خودش می‌فهمد)", "Adaptive pause (detects sentence end)"),
                                style = MaterialTheme.typography.bodyMedium
                            )
                            Text(
                                t(
                                    "جملهٔ کامل زودتر درج می‌شود؛ جملهٔ ناتمام تا حداکثر مهلت سکوت صبر می‌کند. خاموشش کنی رفتار قبلی برمی‌گردد.",
                                    "A complete sentence inserts sooner; an unfinished one waits up to the maximum silence. Turning it off restores the old behaviour."
                                ),
                                style = MaterialTheme.typography.bodySmall, color = Hd.colors.textSecondary
                            )
                        }
                        Switch(
                            checked = settings.adaptiveEndpointEnabled,
                            onCheckedChange = { scope.launch { repository.setAdaptiveEndpointEnabled(it) } }
                        )
                    }

                    TrailingSilenceRow(
                        ms = settings.trailingSilenceMs,
                        onCommit = { scope.launch { repository.setTrailingSilenceMs(it) } }
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            t(
                                "شروع خودکار دیکته با بازشدن کیبورد",
                                "Start dictation automatically when the keyboard opens"
                            ),
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.weight(1f)
                        )
                        Switch(
                            checked = settings.autoStartOnKeyboard,
                            onCheckedChange = { scope.launch { repository.setAutoStartOnKeyboard(it) } }
                        )
                    }
                }
            }

            Card(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                        Text(t("نگه‌داشتن برای صحبت", "Hold to talk"), style = MaterialTheme.typography.titleMedium)
                        Text(
                            if (settings.holdToTalk) "Press and hold the droplet to dictate, release to insert. Tap still toggles hands-free. Switch profiles from the notification or the Quick Settings tile."
                            else t("با ضربه شروع و متوقف می‌شود؛ روشن کن تا نگه‌داشتن هم برای صحبت کار کند.", "Tap the droplet to start and stop. Turn on to also press and hold for push-to-talk."),
                            style = MaterialTheme.typography.bodySmall,
                            color = Hd.colors.textSecondary
                        )
                    }
                    Switch(
                        checked = settings.holdToTalk,
                        onCheckedChange = { scope.launch { repository.setHoldToTalk(it) } }
                    )
                }
            }

            Card(modifier = Modifier.fillMaxWidth()) {
                SwitchRow(
                    title = t("دکمه‌های تأیید و لغو", "Check and cancel buttons"),
                    subtitle = t("هنگام ضبط با ضربه، تیک برای درج و ضربدر برای دور انداختن دیده شود. پیش‌فرض خاموش است.", "While recording in tap mode, show a check to insert and an X to discard. Off by default; not shown with Hold to talk."),
                    checked = settings.bubbleControls,
                    onCheckedChange = { scope.launch { repository.setBubbleControls(it) } }
                )
            }

            Card(modifier = Modifier.fillMaxWidth()) {
                QuietSpeechRows(settings.audio) { scope.launch { repository.setAudioTuning(it) } }
            }

            Card(modifier = Modifier.fillMaxWidth()) {
                SessionLimitRow(
                    seconds = settings.sessionLimitSeconds,
                    onCommit = { scope.launch { repository.setSessionLimitSeconds(it) } }
                )
            }

            Card(modifier = Modifier.fillMaxWidth()) {
                NavRow(
                    title = t("پک‌های زبان", "Language packs"),
                    subtitle = t("پک‌هایی که صدا را روی گوشی تشخیص می‌دهند دانلود یا حذف کن.", "Download or delete the packs that recognise speech on this phone."),
                    trailing = packStatus.values.count { it is ir.tipstopnetwork.tipvoice.engine.PackStatus.Installed }.let { if (it == 0) t("هیچ‌کدام", "None") else "$it" },
                    onClick = { onOpenPacks(null) }
                )
            }

            Card(modifier = Modifier.fillMaxWidth()) {
                NavRow(
                    title = t("خروجی و ورودی", "Export and import"),
                    subtitle = t("پشتیبان‌گیری یا انتقال واژه‌نامه، میان‌برها، پروفایل‌ها و تنظیمات.", "Back up or move dictionary, snippets, profiles and settings."),
                    onClick = { onNavigate(Route.BACKUP) }
                )
            }

            Card(modifier = Modifier.fillMaxWidth()) {
                NavRow(
                    title = t("تاریخچه", "History"),
                    subtitle = t("فهرست اختیاری و محلی دیکته‌ها با شمارش کلمه.", "Optional local list of what you dictated, with a word count."),
                    trailing = if (settings.historyEnabled) t("روشن", "On") else t("خاموش", "Off"),
                    onClick = { onNavigate(Route.HISTORY) }
                )
            }

            Card(modifier = Modifier.fillMaxWidth()) {
                NavRow(
                    title = t("سبک نوشتن", "Writing style"),
                    subtitle = t("شخصی، کاری، ایمیل و دیگر، هرکدام با لحن خودش.", "Personal, Work, Email and Other, each with its own tone."),
                    onClick = { onNavigate(Route.STYLES) }
                )
            }

            Card(modifier = Modifier.fillMaxWidth()) {
                NavRow(
                    title = t("قوانین پاک‌سازی", "Cleanup rules"),
                    subtitle = t("اصلاح خودکار، نشانه‌گذاری گفتاری و فهرست‌ها، برای هر زبان.", "Self-correction, spoken punctuation and lists, per language."),
                    trailing = settings.cleanup.languages.sorted().joinToString(" ") { it.uppercase() }.ifEmpty { t("خاموش", "Off") },
                    onClick = { onNavigate(Route.CLEANUP) }
                )
            }

            Card(modifier = Modifier.fillMaxWidth()) {
                NavRow(
                    title = t("ظاهر حباب", "Bubble appearance"),
                    subtitle = t("اندازه، شفافیت و کوچک‌شدن به نقطه، با پیش‌نمایش زنده.", "Size, opacity and shrink to a dot, with a live preview."),
                    trailing = "${settings.bubble.sizePercent}%",
                    onClick = { onNavigate(Route.BUBBLE) }
                )
            }

            // --- Dictionary and snippets live on their own screens ---
            Card(modifier = Modifier.fillMaxWidth()) {
                NavRow(
                    title = t("واژه‌نامه", "Dictionary"),
                    subtitle = t("نام‌ها و اصطلاح‌هایی که باید درست نوشته شوند.", "Names and jargon to spell correctly."),
                    trailing = settings.dictionaryTerms.size.toString(),
                    onClick = { onNavigate(Route.DICTIONARY) }
                )
                HorizontalDivider(color = Hd.colors.divider, modifier = Modifier.padding(horizontal = 16.dp))
                NavRow(
                    title = t("میان‌برها", "Snippets"),
                    subtitle = t("عبارت‌های کوتاه که به متن ذخیره‌شده تبدیل می‌شوند.", "Short trigger phrases that expand to saved text."),
                    trailing = settings.snippets.size.toString(),
                    onClick = { onNavigate(Route.SNIPPETS) }
                )
            }

            Card(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                        Text(t("پالایش متن‌های خراب", "Filter bad transcripts"), style = MaterialTheme.typography.titleMedium)
                        Text(
                            t("تکرارهای بی‌پایان را جمع می‌کند و واژه‌های خارج از زبان‌های انتخابی را حذف می‌کند؛ تکرار کوتاه مثل «خیلی خیلی» می‌ماند.",
                              "Collapse runaway repeats and drop words in a script outside your selected languages. Short repeats are kept."),
                            style = MaterialTheme.typography.bodySmall,
                            color = Hd.colors.textSecondary
                        )
                    }
                    Switch(
                        checked = settings.transcriptGuard,
                        onCheckedChange = { scope.launch { repository.setTranscriptGuard(it) } }
                    )
                }
            }

            SectionHeader(t("حریم خصوصی", "Privacy"), t("TipVoice حساب ابری، آمارگیری و ردیابی ندارد. پروفایل روی گوشی صدا را روی گوشی نگه می‌دارد؛ پروفایل سرور خودت صدا را فقط به سرور خودت می‌فرستد.", "TipVoice has no cloud account, analytics or tracking. On-device profiles keep audio on this phone; own-server profiles send it only to your server."))

            Card(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                        Text(t("محافظت از فیلدهای حساس", "Protect sensitive fields"), style = MaterialTheme.typography.titleMedium)
                        Text(
                            t("حباب در فیلد رمز، کارت، پین و کد یک‌بارمصرف پنهان می‌شود و هرگز ضبط یا درج نمی‌کند. به دسترسی‌پذیری نیاز دارد.", "Hide the droplet and never record, insert or read text in password, card, PIN and one-time-code fields. Needs the accessibility service."),
                            style = MaterialTheme.typography.bodySmall,
                            color = Hd.colors.textSecondary
                        )
                    }
                    Switch(
                        checked = settings.protectSensitiveFields,
                        onCheckedChange = { scope.launch { repository.setProtectSensitiveFields(it) } }
                    )
                }
            }

            // --- Live log (in-memory only, no user text) ---
            run {
                val logLines by LiveLog.lines.collectAsStateWithLifecycle()
                val perm = checkPermissionStatus(context, a11yConnected)
                val active = settings.activeProfile
                val packState = active?.takeIf { it.isOnDevice }?.packId?.let { packStatus[it] }
                fun header() = buildString {
                    appendLine("TipVoice ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
                    appendLine("uiLanguage=${settings.uiLanguage} bubbleEnabled=${settings.bubbleEnabled} bubbleRunning=$bubbleRunning")
                    appendLine("overlay=${perm.overlayGranted} accessibility=${perm.accessibilityGranted} mic=${perm.microphoneGranted} batteryExempt=${perm.batteryOptimizedExempt}")
                    appendLine("profile=${active?.name.orEmpty()} engine=${active?.engine} pack=${active?.packId.orEmpty()} packStatus=${packState?.javaClass?.simpleName ?: "none"}")
                    appendLine("keyboardVisible=${TipVoiceAccessibilityService.isKeyboardVisible.value} sensitive=${TipVoiceAccessibilityService.isSensitiveFocused.value}")
                    lastDebug?.let { appendLine(it.formatForClipboard()) }
                }
                // «گزارش تشخیصی برای آنا»: one payload for copy, share and save.
                var lastReport by remember { mutableStateOf<String?>(null) }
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
                            generatedAt = LocalDateTime.now()
                                .format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss", Locale.ROOT)),
                            versionName = BuildConfig.VERSION_NAME,
                            versionCode = BuildConfig.VERSION_CODE,
                            deviceManufacturer = Build.MANUFACTURER.orEmpty(),
                            deviceModel = Build.MODEL.orEmpty(),
                            androidRelease = Build.VERSION.RELEASE.orEmpty(),
                            androidSdk = Build.VERSION.SDK_INT,
                            uiLanguage = settings.uiLanguage,
                            dictationLanguageMode = settings.dictationLanguageMode.stored,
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
                                secrets.customHeaderValue, secrets.llmApiKey
                            ),
                            bubbleEnabled = settings.bubbleEnabled,
                            bubbleRunning = bubbleRunning,
                            overlayGranted = perm.overlayGranted,
                            microphoneGranted = perm.microphoneGranted,
                            accessibilityEnabled = AccessibilityStatus.isEnabled(context),
                            accessibilityConnected = a11yLive,
                            accessibilityConnects = TipVoiceAccessibilityService.connectCount,
                            accessibilityDisconnects = TipVoiceAccessibilityService.disconnectCount,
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
                            logLines = logLines
                        )
                    ).also { lastReport = it }
                }
                val saveReportLauncher = rememberLauncherForActivityResult(
                    ActivityResultContracts.CreateDocument("text/plain")
                ) { uri ->
                    val payload = lastReport
                    if (uri != null && payload != null) {
                        runCatching {
                            context.contentResolver.openOutputStream(uri)?.use {
                                it.write(payload.toByteArray(Charsets.UTF_8))
                            } ?: error("no output stream")
                        }.onSuccess {
                            Toast.makeText(context, t("گزارش ذخیره شد.", "Report saved."), Toast.LENGTH_SHORT).show()
                        }.onFailure {
                            Toast.makeText(context, t("ذخیره گزارش نشد.", "Could not save the report."), Toast.LENGTH_SHORT).show()
                        }
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(t("لاگ زنده و تشخیص (بدون متن کاربر)", "Live log and diagnostics (no user text)"), style = MaterialTheme.typography.titleLarge)
                        Text(
                            t("رویدادهای حباب، کیبورد، نشست و درج با زمان؛ متن دیکته‌ات هرگز در لاگ نیست. برای تشخیص مشکل کپی یا اشتراک‌گذاری کن.",
                              "Bubble, keyboard, session and insertion events with times; your dictated text is never in the log. Copy or share it to diagnose problems."),
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
                Button(
                    onClick = {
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
                    },
                    modifier = Modifier.fillMaxWidth()
                ) { Text(t("گزارش تشخیصی برای آنا", "Diagnostic report for Ana")) }
                OutlinedButton(
                    onClick = {
                        if (lastReport == null) buildReport()
                        saveReportLauncher.launch(DiagnosticReport.FILE_NAME)
                    },
                    modifier = Modifier.fillMaxWidth()
                ) { Text(t("ذخیره فایل گزارش تشخیصی", "Save diagnostic report file")) }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = {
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
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(header(), style = MaterialTheme.typography.bodySmall)
                        if (logLines.isEmpty()) {
                            Text(
                                t("هنوز رویدادی ثبت نشده است؛ حباب را روشن کن و کنار کیبورد امتحان کن.",
                                  "No events yet; turn the bubble on and try it next to the keyboard."),
                                style = MaterialTheme.typography.bodySmall
                            )
                        } else {
                            logLines.takeLast(80).forEach { line ->
                                Text(line, style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
            }

            SectionHeader(t("به‌روزرسانی", "Update"), t("نسخه تازه از ریلیز رسمی TipVoice در مرورگر دانلود می‌شود.", "Updates download from the official TipVoice release in your browser."))
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    var updateInfo by remember { mutableStateOf<ir.tipstopnetwork.tipvoice.update.UpdateInfo?>(null) }
                    var updateStatus by remember { mutableStateOf<String?>(null) }
                    var updateBusy by remember { mutableStateOf(false) }
                    Text(
                        "TipVoice ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
                        style = MaterialTheme.typography.titleMedium
                    )
                    updateStatus?.let {
                        Text(it, style = MaterialTheme.typography.bodySmall, color = Hd.colors.textSecondary)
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
                            modifier = Modifier.fillMaxWidth()
                        ) { Text(t("دانلود ${info.versionName} در مرورگر", "Download ${info.versionName} in browser")) }
                    } else {
                        OutlinedButton(
                            onClick = {
                                updateBusy = true
                                updateStatus = t("در حال بررسی…", "Checking…"); LiveLog.add("update", "manual-check start")
                                scope.launch {
                                    runCatching { ir.tipstopnetwork.tipvoice.update.AppUpdater.check() }
                                        .onSuccess {
                                            updateInfo = it
                                            LiveLog.add("update", if (it.isNewer) "manual-check result=available version=${it.versionName} code=${it.versionCode}" else "manual-check result=up-to-date version=${it.versionName} code=${it.versionCode}"); updateStatus = if (it.isNewer) t("نسخه ${it.versionName} آماده است.", "Version ${it.versionName} is ready.") else t("همین نسخه، تازه‌ترین است.", "This version is the latest.")
                                        }
                                        .onFailure { LiveLog.add("update", "manual-check result=failed error=${it.javaClass.simpleName}"); updateStatus = t("بررسی ناموفق: ${it.message}", "Check failed: ${it.message}") }
                                    updateBusy = false
                                }
                            },
                            enabled = !updateBusy,
                            modifier = Modifier.fillMaxWidth()
                        ) { Text(t("بررسی به‌روزرسانی", "Check for updates")) }
                    }
                }
            }

            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = "${AppVersion(BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE).footerPrefix()} — " + t("طراحی مسیر از Handy الهام گرفته است (MIT). بدون SDK ابری و آمارگیری.", "Pipeline design inspired by cjpais/Handy (MIT). No cloud SDKs, no analytics."),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
    }
}

@Composable
private fun SectionHeader(title: String, subtitle: String) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(title, style = MaterialTheme.typography.titleLarge, color = Hd.colors.accent)
        Text(subtitle, style = MaterialTheme.typography.bodySmall, color = Hd.colors.textSecondary)
    }
}

/** Slider for the longest dictation session. Commits when the finger lifts. */
/**
 * Trailing-silence endpoint slider: how long a pause may last before dictation ends and
 * inserts. Default 3.0 s so a natural mid-sentence thinking pause never cuts Armin off.
 */
@Composable
fun TrailingSilenceRow(ms: Int, onCommit: (Int) -> Unit) {
    var draft by remember(ms) { mutableStateOf(ms.toFloat()) }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(
                t("حداکثر مهلت سکوت پیش از درج", "Maximum silence before insert"),
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.weight(1f)
            )
            Text(
                String.format(java.util.Locale.US, "%.1f", draft / 1000f) + t(" ثانیه", " s"),
                style = MaterialTheme.typography.bodyMedium,
                color = Hd.colors.accent
            )
        }
        Text(
            t(
                "مکث وسط جمله تا این مدت دیکته را تمام نمی‌کند؛ بعدش متن خودش درج می‌شود. با مکث تطبیقی، جملهٔ کامل ممکن است زودتر درج شود.",
                "A mid-sentence pause up to this long does not end dictation; after it, the text inserts itself. With the adaptive pause, a complete sentence may insert sooner."
            ),
            style = MaterialTheme.typography.bodySmall,
            color = Hd.colors.textSecondary
        )
        ir.tipstopnetwork.tipvoice.ui.components.Slider(
            value = draft,
            onValueChange = { draft = it },
            valueRange = ir.tipstopnetwork.tipvoice.audio.EnergyVad.MIN_TRAILING_SILENCE_MS.toFloat()..
                ir.tipstopnetwork.tipvoice.audio.EnergyVad.MAX_TRAILING_SILENCE_MS.toFloat(),
            steps = 27,
            onValueChangeFinished = { onCommit(draft.toInt()) }
        )
    }
}

@Composable
fun SessionLimitRow(seconds: Int, onCommit: (Int) -> Unit) {
    var draft by remember(seconds) { mutableStateOf(seconds.toFloat()) }
    val steps = (SessionLimit.MAX_SECONDS - SessionLimit.MIN_SECONDS) / SessionLimit.STEP_SECONDS - 1
    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(t("سقف هر نشست", "Session limit"), style = MaterialTheme.typography.titleMedium)
            Text(SessionLimit.format(draft.toInt()), style = MaterialTheme.typography.bodyMedium, color = Hd.colors.accent)
        }
        Text(
            t("یک دقیقه پیش از سقف هشدار می‌دهد، بعد متوقف می‌شود و همان ضبط‌شده را به متن تبدیل می‌کند.", "TipVoice warns a minute before the limit, then stops and still transcribes what you recorded."),
            style = MaterialTheme.typography.bodySmall,
            color = Hd.colors.textSecondary
        )
        ir.tipstopnetwork.tipvoice.ui.components.Slider(
            value = draft,
            onValueChange = { draft = it },
            valueRange = SessionLimit.MIN_SECONDS.toFloat()..SessionLimit.MAX_SECONDS.toFloat(),
            steps = steps,
            onValueChangeFinished = { onCommit(draft.toInt()) }
        )
    }
}

/** Input gain and speech-detection sensitivity for quiet speakers. Commits when the finger lifts. */
@Composable
fun QuietSpeechRows(tuning: AudioTuning, onCommit: (AudioTuning) -> Unit) {
    var gain by remember(tuning.gainPercent) { mutableStateOf(tuning.gainPercent.toFloat()) }
    var sens by remember(tuning.sensitivityPercent) { mutableStateOf(tuning.sensitivityPercent.toFloat()) }
    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(t("صدای آهسته", "Quiet speech"), style = MaterialTheme.typography.titleMedium)
        Text(
            t("اگر وسط صحبت قطع می‌شود یا صدای آهسته را نمی‌شنود، بهره و حساسیت را بیشتر کن.", "If TipVoice cuts you off or misses soft speech, raise the gain and the sensitivity."),
            style = MaterialTheme.typography.bodySmall,
            color = Hd.colors.textSecondary
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(t("بهره ورودی", "Input gain"), style = MaterialTheme.typography.bodyMedium)
            Text("${gain.toInt()}%", style = MaterialTheme.typography.bodyMedium, color = Hd.colors.accent)
        }
        ir.tipstopnetwork.tipvoice.ui.components.Slider(
            value = gain, onValueChange = { gain = it },
            valueRange = AudioTuning.MIN_GAIN.toFloat()..AudioTuning.MAX_GAIN.toFloat(),
            onValueChangeFinished = { onCommit(AudioTuning(gain.toInt(), sens.toInt())) }
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(t("حساسیت تشخیص صدا", "Speech sensitivity"), style = MaterialTheme.typography.bodyMedium)
            Text("${sens.toInt()}%", style = MaterialTheme.typography.bodyMedium, color = Hd.colors.accent)
        }
        ir.tipstopnetwork.tipvoice.ui.components.Slider(
            value = sens, onValueChange = { sens = it },
            valueRange = 0f..100f,
            onValueChangeFinished = { onCommit(AudioTuning(gain.toInt(), sens.toInt())) }
        )
    }
}

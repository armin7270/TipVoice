package ir.tipstopnetwork.tipvoice

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.runtime.saveable.rememberSaveable
import ir.tipstopnetwork.tipvoice.ui.BubbleAppearanceScreen
import ir.tipstopnetwork.tipvoice.data.LastDictationDebugStore
import ir.tipstopnetwork.tipvoice.ui.CleanupRulesScreen
import ir.tipstopnetwork.tipvoice.ui.StylesScreen
import ir.tipstopnetwork.tipvoice.ui.HistoryScreen
import ir.tipstopnetwork.tipvoice.ui.BackupScreen
import ir.tipstopnetwork.tipvoice.ui.LanguagesScreen
import ir.tipstopnetwork.tipvoice.ui.DictionaryScreen
import ir.tipstopnetwork.tipvoice.ui.Route
import ir.tipstopnetwork.tipvoice.ui.TipScreen
import ir.tipstopnetwork.tipvoice.ui.SnippetsScreen
import ir.tipstopnetwork.tipvoice.ui.PacksScreen
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import ir.tipstopnetwork.tipvoice.ui.theme.HdMotion
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import ir.tipstopnetwork.tipvoice.data.AppSettings
import ir.tipstopnetwork.tipvoice.ui.OnboardingScreen
import ir.tipstopnetwork.tipvoice.ui.SettingsScreen
import ir.tipstopnetwork.tipvoice.ui.theme.TipVoiceTheme
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    override fun attachBaseContext(newBase: android.content.Context) {
        val code = newBase.getSharedPreferences("ui_lang", android.content.Context.MODE_PRIVATE)
            .getString("code", "fa") ?: "fa"
        val locale = java.util.Locale(code)
        java.util.Locale.setDefault(locale)
        val config = android.content.res.Configuration(newBase.resources.configuration)
        config.setLocale(locale)
        config.setLayoutDirection(locale)
        super.attachBaseContext(newBase.createConfigurationContext(config))
    }

    /** Recordings shared to TipVoice (Files tab), waiting to be offered in the new-job dialog. */
    private val incomingFiles = mutableStateOf<List<android.net.Uri>?>(null)
    /** A job to open, from a file transcription notification. */
    private val openJobRequest = mutableStateOf<String?>(null)
    /** Open the language packs screen (from the bubble, when nothing usable is set up). */
    private val openPacksRequest = mutableStateOf(false)

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: android.content.Intent?) {
        when (intent?.action) {
            android.content.Intent.ACTION_SEND -> {
                @Suppress("DEPRECATION")
                val uri = intent.getParcelableExtra<android.net.Uri>(android.content.Intent.EXTRA_STREAM) ?: intent.data
                if (uri != null) incomingFiles.value = listOf(uri)
            }
            android.content.Intent.ACTION_SEND_MULTIPLE -> {
                @Suppress("DEPRECATION")
                val list = intent.getParcelableArrayListExtra<android.net.Uri>(android.content.Intent.EXTRA_STREAM)
                if (!list.isNullOrEmpty()) incomingFiles.value = list
            }
            ir.tipstopnetwork.tipvoice.files.FileTranscriptionService.ACTION_OPEN_JOB ->
                openJobRequest.value = intent.getStringExtra(ir.tipstopnetwork.tipvoice.files.FileTranscriptionService.EXTRA_JOB_ID)
            ir.tipstopnetwork.tipvoice.data.DictationStart.ACTION_OPEN_PACKS ->
                openPacksRequest.value = true
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) handleIntent(intent)

        val repository = (application as TipVoiceApp).settingsRepository
        val packStore = (application as TipVoiceApp).packStore

        setContent {
            val uiLanguageState by ir.tipstopnetwork.tipvoice.ui.UiLang.language.collectAsStateWithLifecycle()
            TipVoiceTheme {
              androidx.compose.runtime.CompositionLocalProvider(
                androidx.compose.ui.platform.LocalLayoutDirection provides
                    if (uiLanguageState == "en") androidx.compose.ui.unit.LayoutDirection.Ltr
                    else androidx.compose.ui.unit.LayoutDirection.Rtl
              ) {
               androidx.compose.runtime.key(uiLanguageState) {
                val settings by repository.settingsFlow.collectAsStateWithLifecycle(initialValue = AppSettings())
                val scope = rememberCoroutineScope()
                var forceOnboarding by remember { mutableStateOf(false) }

                val showOnboarding = forceOnboarding || !settings.onboardingCompleted
                var route by rememberSaveable { mutableStateOf(Route.HOME) }
                var languagesProfileId by rememberSaveable { mutableStateOf<String?>(null) }
                var packsProfileId by rememberSaveable { mutableStateOf<String?>(null) }
                var homeTab by rememberSaveable { mutableStateOf(ir.tipstopnetwork.tipvoice.ui.HomeTab.DICTATION) }
                var fileJobId by rememberSaveable { mutableStateOf<String?>(null) }
                val incoming by incomingFiles
                val jobRequest by openJobRequest
                val packsRequest by openPacksRequest
                androidx.compose.runtime.LaunchedEffect(incoming) {
                    if (!incoming.isNullOrEmpty()) { homeTab = ir.tipstopnetwork.tipvoice.ui.HomeTab.FILES; route = Route.HOME }
                }
                androidx.compose.runtime.LaunchedEffect(jobRequest) {
                    jobRequest?.let { fileJobId = it; homeTab = ir.tipstopnetwork.tipvoice.ui.HomeTab.FILES; route = Route.FILE_JOB; openJobRequest.value = null }
                }
                androidx.compose.runtime.LaunchedEffect(packsRequest) {
                    if (packsRequest) {
                        homeTab = ir.tipstopnetwork.tipvoice.ui.HomeTab.DICTATION
                        packsProfileId = null
                        route = Route.PACKS
                        openPacksRequest.value = false
                    }
                }
                val packStatus by packStore.status.collectAsStateWithLifecycle()
                androidx.compose.runtime.LaunchedEffect(settings.uiLanguage) {
                    ir.tipstopnetwork.tipvoice.ui.UiLang.set(settings.uiLanguage)
                }
                // Bubble auto-start: the 0.1.0 gap was that nothing started the service
                // unless the user found the Settings switch.
                val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
                androidx.compose.runtime.DisposableEffect(lifecycleOwner, settings.bubbleEnabled, settings.onboardingCompleted) {
                    val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
                        if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME &&
                            settings.bubbleEnabled && settings.onboardingCompleted
                        ) {
                            ir.tipstopnetwork.tipvoice.service.FloatingBubbleService
                                .startIfReady(this@MainActivity, "app-resume")
                        }
                    }
                    lifecycleOwner.lifecycle.addObserver(observer)
                    onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
                }
                BackHandler(enabled = !showOnboarding && route != Route.HOME) { route = Route.HOME }

                AnimatedContent(
                    targetState = if (showOnboarding) null else route,
                    transitionSpec = {
                        (fadeIn(tween(220, delayMillis = 60)) + scaleIn(HdMotion.gentle(), initialScale = 0.97f))
                            .togetherWith(fadeOut(tween(120)))
                    },
                    label = "screen"
                ) { target ->
                    if (target == null) {
                        OnboardingScreen(
                            profiles = settings.profiles,
                            packStatus = packStatus,
                            onDownloadLanguages = { codes ->
                                scope.launch {
                                    val plan = ir.tipstopnetwork.tipvoice.engine.ModelPacks.plan(codes)
                                    repository.addOnDeviceProfiles(plan)
                                    plan.forEach { packStore.download(it.first) }
                                }
                            },
                            onFinished = {
                                forceOnboarding = false
                                if (settings.bubbleEnabled) {
                                    ir.tipstopnetwork.tipvoice.service.FloatingBubbleService
                                        .startIfReady(this@MainActivity, "onboarding-finished")
                                }
                                if (!settings.tipShown) route = Route.TIP
                                scope.launch { repository.setOnboardingCompleted(true) }
                            }
                        )
                    } else when (target) {
                        Route.BUBBLE -> BubbleAppearanceScreen(
                            appearance = settings.bubble,
                            onChange = { scope.launch { repository.setBubbleAppearance(it) } },
                            onBack = { route = Route.HOME }
                        )
                        Route.LANGUAGES -> {
                            val profile = settings.profiles.firstOrNull { it.id == languagesProfileId }
                                ?: settings.activeProfile
                            val pack = profile?.takeIf { it.isOnDevice }?.let { ir.tipstopnetwork.tipvoice.engine.ModelPacks.find(it.packId) }
                            LanguagesScreen(
                                options = pack?.let { p -> ir.tipstopnetwork.tipvoice.data.Languages.all.filter { it.code in p.codes } }
                                    ?: if (profile?.isOnDevice == true) ir.tipstopnetwork.tipvoice.data.Languages.all.filter { it.code in ir.tipstopnetwork.tipvoice.engine.ModelPacks.languageCodes }
                                    else ir.tipstopnetwork.tipvoice.data.Languages.all,
                                onDevice = profile?.isOnDevice == true,
                                selected = profile?.languageCodes ?: emptySet(),
                                onSave = { chosen ->
                                    scope.launch { profile?.let { repository.setProfileLanguages(it.id, chosen) } }
                                    route = Route.HOME
                                },
                                onBack = { route = Route.HOME }
                            )
                        }
                        Route.PACKS -> {
                            val profile = settings.profiles.firstOrNull { it.id == packsProfileId }
                            var used by remember { mutableStateOf(packStore.usedBytes()) }
                            androidx.compose.runtime.LaunchedEffect(packStatus) { used = packStore.usedBytes() }
                            PacksScreen(
                                status = packStatus,
                                usedBytes = used,
                                onDownload = { pack ->
                                    packStore.download(pack)
                                    if (profile == null) {
                                        scope.launch {
                                            val have = repository.getSettings().profiles.any { it.isOnDevice && it.packId == pack.id }
                                            if (!have) repository.addOnDeviceProfiles(listOf(pack to emptySet()))
                                        }
                                    }
                                },
                                onCancel = { packStore.cancel(it) },
                                onDelete = { pack ->
                                    packStore.delete(pack)
                                    scope.launch { (application as TipVoiceApp).onDeviceEngine.release() }
                                },
                                onBack = { route = Route.HOME },
                                selectedPackId = profile?.packId,
                                onSelect = profile?.let { p -> { pack -> scope.launch { repository.setProfilePack(p.id, pack.id) } } },
                            )
                        }
                        Route.BACKUP -> {
                            val context = androidx.compose.ui.platform.LocalContext.current
                            var message by remember { mutableStateOf<String?>(null) }
                            var pendingSecrets by remember { mutableStateOf(false) }
                            val exportLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
                                androidx.activity.result.contract.ActivityResultContracts.CreateDocument("application/json")
                            ) { uri ->
                                if (uri != null) scope.launch {
                                    message = runCatching {
                                        val text = repository.exportBackup(pendingSecrets)
                                        context.contentResolver.openOutputStream(uri)?.use { it.write(text.toByteArray()) }
                                        ir.tipstopnetwork.tipvoice.ui.t("خروجی گرفته شد", "Exported") + if (pendingSecrets) ir.tipstopnetwork.tipvoice.ui.t(" با کلیدها و رمزها؛ فایل را خصوصی نگه دار.", " with keys and passwords. Keep the file private.") else ir.tipstopnetwork.tipvoice.ui.t(" بدون کلید و رمز.", " without keys or passwords.")
                                    }.getOrElse { ir.tipstopnetwork.tipvoice.ui.t("نوشتن فایل ممکن نشد.", "Could not write the file.") }
                                }
                            }
                            val importLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
                                androidx.activity.result.contract.ActivityResultContracts.OpenDocument()
                            ) { uri ->
                                if (uri != null) scope.launch {
                                    val text = runCatching {
                                        context.contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) }
                                    }.getOrNull()
                                    message = if (text == null) ir.tipstopnetwork.tipvoice.ui.t("خواندن فایل ممکن نشد.", "Could not read the file.") else repository.importBackup(text, restoreSecrets = true)
                                        .fold({ it.describe() }, { it.message ?: ir.tipstopnetwork.tipvoice.ui.t("ورودی ناموفق بود.", "Import failed.") })
                                }
                            }
                            BackupScreen(
                                message = message,
                                onExport = { pendingSecrets = it; exportLauncher.launch("tipvoice-backup.json") },
                                onImport = { importLauncher.launch(arrayOf("application/json", "text/plain", "*/*")) },
                                onBack = { route = Route.HOME }
                            )
                        }
                        Route.HISTORY -> {
                            val app = application as TipVoiceApp
                            val entries by app.historyStore.entries.collectAsStateWithLifecycle()
                            val context = androidx.compose.ui.platform.LocalContext.current
                            HistoryScreen(
                                enabled = settings.historyEnabled,
                                entries = entries,
                                onEnabledChange = { scope.launch { repository.setHistoryEnabled(it) } },
                                onCopy = {
                                    val cm = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                                    cm.setPrimaryClip(android.content.ClipData.newPlainText("TipVoice dictation", it.text))
                                },
                                onDelete = { app.historyStore.remove(it) },
                                onClear = { app.historyStore.clear() },
                                onBack = { route = Route.HOME }
                            )
                        }
                        Route.STYLES -> {
                            val lastDebug by LastDictationDebugStore.lastDebug.collectAsStateWithLifecycle()
                            StylesScreen(
                                styles = settings.styles,
                                lastDictatedApp = lastDebug?.nodeInfo?.packageName,
                                onChange = { scope.launch { repository.setStyles(it) } },
                                onBack = { route = Route.HOME }
                            )
                        }
                        Route.CLEANUP -> CleanupRulesScreen(
                            options = settings.cleanup,
                            onChange = { scope.launch { repository.setCleanupOptions(it) } },
                            onBack = { route = Route.HOME }
                        )
                        Route.TIP -> TipScreen(onDone = {
                            route = Route.HOME
                            scope.launch { repository.setTipShown(true) }
                        })
                        Route.DICTIONARY -> DictionaryScreen(
                            terms = settings.dictionaryTerms,
                            onTermsChange = { scope.launch { repository.saveDictionaryTerms(it) } },
                            onBack = { route = Route.HOME }
                        )
                        Route.SNIPPETS -> SnippetsScreen(
                            snippets = settings.snippets,
                            onSnippetsChange = { scope.launch { repository.saveSnippets(it) } },
                            onBack = { route = Route.HOME }
                        )
                        Route.FILE_JOB -> ir.tipstopnetwork.tipvoice.ui.FileJobRoute(
                            jobId = fileJobId.orEmpty(),
                            onBack = { route = Route.HOME }
                        )
                        else -> androidx.compose.foundation.layout.Column {
                            androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.weight(1f)) {
                                if (homeTab == ir.tipstopnetwork.tipvoice.ui.HomeTab.FILES) {
                                    ir.tipstopnetwork.tipvoice.ui.FilesTabRoute(
                                        settings = settings,
                                        incoming = incoming,
                                        onIncomingConsumed = { incomingFiles.value = null },
                                        onOpenJob = { id -> fileJobId = id; route = Route.FILE_JOB }
                                    )
                                } else {
                                    SettingsScreen(
                                        repository = repository,
                                        onOpenOnboarding = { forceOnboarding = true },
                                        onNavigate = { route = it },
                                        onEditLanguages = { id -> languagesProfileId = id; route = Route.LANGUAGES },
                                        onOpenPacks = { id -> packsProfileId = id; route = Route.PACKS }
                                    )
                                }
                            }
                            ir.tipstopnetwork.tipvoice.ui.HomeTabsBar(tab = homeTab, onTab = { homeTab = it })
                        }
                    }
                }
               }
              }
            }
        }
    }
}

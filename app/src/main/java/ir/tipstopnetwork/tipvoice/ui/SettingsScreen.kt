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
import ir.tipstopnetwork.tipvoice.data.LastDictationDebugStore
import ir.tipstopnetwork.tipvoice.data.AuthType
import ir.tipstopnetwork.tipvoice.data.LanguageOption
import ir.tipstopnetwork.tipvoice.data.Languages
import ir.tipstopnetwork.tipvoice.data.ProfileRouting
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
    var a11yEnabled by remember { mutableStateOf(AccessibilityStatus.isEnabled(context) || a11yLive) }
    DisposableEffect(lifecycleOwner, a11yLive) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                a11yEnabled = AccessibilityStatus.isEnabled(context) || TipVoiceAccessibilityService.isConnected.value
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        a11yEnabled = AccessibilityStatus.isEnabled(context) || a11yLive
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    val a11yConnected = a11yEnabled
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
            baseUrl.isBlank() -> "Enter your server URL."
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
            title = { Text("New profile") },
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
                            Text("On this phone", style = MaterialTheme.typography.titleSmall)
                            Text("Download a language pack. Works offline.", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    Text(
                        "Or your own server:",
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
                    Text("Cancel")
                }
            }
        )
    }

    GlassScreen(
        title = "TipVoice",
        actions = {
            TextButton(onClick = onOpenOnboarding) {
                Text("Permissions")
            }
        }
    ) {
            SectionHeader("Profiles", "Each profile runs on this phone or on your own server, with its own languages and cleanup.")

            if (settings.profiles.none { it.isOnDevice }) {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text("Download a language", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "Dictate on this phone, with no server. Pick a language pack and TipVoice recognises speech offline.",
                            style = MaterialTheme.typography.bodySmall,
                            color = Hd.colors.textSecondary,
                        )
                        Button(onClick = { onOpenPacks(null) }, modifier = Modifier.fillMaxWidth()) {
                            Text("Download a language")
                        }
                        TextButton(onClick = onOpenOnboarding) {
                            Text("Show setup again")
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
                            Toast.makeText(context, "Exported profiles JSON (no secrets) to clipboard.", Toast.LENGTH_SHORT).show()
                        }) {
                            Text("Export")
                        }
                    }
                    Button(onClick = { showPresetDialog = true }) {
                        Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Text(" New")
                    }
                }
            }

            if (settings.profiles.isEmpty()) {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text("No profiles yet", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "Download a language pack to dictate on this phone, or add your own server.",
                            style = MaterialTheme.typography.bodySmall
                        )
                        Button(onClick = { showPresetDialog = true }) {
                            Text("Create First Profile")
                        }
                    }
                }
            } else {
                ProfilesSection(
                    profiles = settings.profiles,
                    activeId = settings.activeProfile?.id,
                    expandedId = editingProfileId,
                    autoSummary = ProfileRouting.autoSummary(settings),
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
                                Toast.makeText(context, "Keep at least one profile on.", Toast.LENGTH_SHORT).show()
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
                        Text("Languages", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "Lock this profile to one language for the most accurate results, or leave on auto-detect.",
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
                    label = { Text("Profile Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                if (!onDevice) {
                OutlinedTextField(
                    value = baseUrl,
                    onValueChange = { baseUrl = it },
                    label = { Text("Server URL (${profilePreset.urlPlaceholder})") },
                    singleLine = true,
                    isError = urlValidationError != null,
                    supportingText = urlValidationError?.let { err -> { Text(err) } },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    modifier = Modifier.fillMaxWidth()
                )

                Text("Authentication", style = MaterialTheme.typography.labelLarge)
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
                            label = { Text("Bearer API Key (stored encrypted)") },
                            singleLine = true,
                            visualTransformation = if (showSecret) VisualTransformation.None else PasswordVisualTransformation(),
                            trailingIcon = {
                                IconButton(onClick = { showSecret = !showSecret }) {
                                    Icon(
                                        imageVector = if (showSecret) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                        contentDescription = "Toggle secret visibility"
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
                            label = { Text("HTTP Basic Username") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = basicPassword,
                            onValueChange = { basicPassword = it },
                            label = { Text("HTTP Basic Password (stored encrypted)") },
                            singleLine = true,
                            visualTransformation = if (showSecret) VisualTransformation.None else PasswordVisualTransformation(),
                            trailingIcon = {
                                IconButton(onClick = { showSecret = !showSecret }) {
                                    Icon(
                                        imageVector = if (showSecret) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                        contentDescription = "Toggle password visibility"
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
                            label = { Text("Header Name (e.g. X-API-Key)") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = customHeaderValue,
                            onValueChange = { customHeaderValue = it },
                            label = { Text("Header Value (stored encrypted)") },
                            singleLine = true,
                            visualTransformation = if (showSecret) VisualTransformation.None else PasswordVisualTransformation(),
                            trailingIcon = {
                                IconButton(onClick = { showSecret = !showSecret }) {
                                    Icon(
                                        imageVector = if (showSecret) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                        contentDescription = "Toggle header value visibility"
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
                    label = { Text("STT Model (e.g. whisper-large-v3-turbo)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Trust my own CA (user-added TLS certificates)", style = MaterialTheme.typography.bodyMedium)
                        Text(
                            "Off by default. Enable only for private HTTPS servers signed by your own CA.",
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
                        Text("AI Cleanup (Optional)", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "Calls /v1/chat/completions. Falls back to raw text on error or after 3 s.",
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
                        label = { Text("LLM Server URL (e.g. http://100.x.y.z:11434)") },
                        singleLine = true,
                        isError = llmUrlValidationError != null,
                        supportingText = llmUrlValidationError?.let { err -> { Text(err) } },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                        modifier = Modifier.fillMaxWidth()
                    )

                    OutlinedTextField(
                        value = llmApiKey,
                        onValueChange = { llmApiKey = it },
                        label = { Text("LLM API Key (optional, stored encrypted)") },
                        singleLine = true,
                        visualTransformation = if (showLlmKey) VisualTransformation.None else PasswordVisualTransformation(),
                        trailingIcon = {
                            IconButton(onClick = { showLlmKey = !showLlmKey }) {
                                Icon(
                                    imageVector = if (showLlmKey) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                    contentDescription = "Toggle LLM key visibility"
                                )
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    )

                    OutlinedTextField(
                        value = llmModel,
                        onValueChange = { llmModel = it },
                        label = { Text("LLM Model (e.g. qwen2.5:7b)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    OutlinedTextField(
                        value = llmPrompt,
                        onValueChange = { llmPrompt = it },
                        label = { Text("Cleanup System Prompt") },
                        minLines = 3,
                        modifier = Modifier.fillMaxWidth()
                    )

                    TextButton(onClick = { llmPrompt = AppSettings.DEFAULT_CLEANUP_PROMPT }) {
                        Text("Reset prompt to default")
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
                        Text("Save Profile")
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
                            Text("Test connection")
                        }
                    }

                    Spacer(modifier = Modifier.weight(1f))

                    editingProfileId?.let { idToDelete ->
                        IconButton(onClick = {
                            scope.launch {
                                repository.deleteProfile(idToDelete)
                                testResult = null
                                statusBanner = "Profile deleted."
                            }
                        }) {
                            Icon(Icons.Default.Delete, contentDescription = "Delete profile")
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


            SectionHeader("General", "The floating droplet, history and your word lists.")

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
                            Text("Floating Dictation Bubble", style = MaterialTheme.typography.titleMedium)
                            Text(
                                text = if (a11yConnected) {
                                    "Tap bubble to dictate; long-press bubble to switch profile."
                                } else {
                                    "Accessibility not enabled — tap Permissions to set up."
                                },
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                        Switch(
                            checked = bubbleRunning,
                            onCheckedChange = { enable ->
                                if (enable) FloatingBubbleService.start(context)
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
                            "Show bubble only when the keyboard is open",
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
                            "Auto-stop recording on silence (VAD)",
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.weight(1f)
                        )
                        Switch(
                            checked = settings.vadAutoStopEnabled,
                            onCheckedChange = { scope.launch { repository.setVadAutoStopEnabled(it) } }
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
                        Text("Hold to talk", style = MaterialTheme.typography.titleMedium)
                        Text(
                            if (settings.holdToTalk) "Press and hold the droplet to dictate, release to insert. Tap still toggles hands-free. Switch profiles from the notification or the Quick Settings tile."
                            else "Tap the droplet to start and stop. Turn on to also press and hold for push-to-talk.",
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
                    title = "Check and cancel buttons",
                    subtitle = "While recording in tap mode, show a check to insert and an X to discard. Off by default; not shown with Hold to talk.",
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
                    title = "Language packs",
                    subtitle = "Download or delete the packs that recognise speech on this phone.",
                    trailing = packStatus.values.count { it is ir.tipstopnetwork.tipvoice.engine.PackStatus.Installed }.let { if (it == 0) "None" else "$it" },
                    onClick = { onOpenPacks(null) }
                )
            }

            Card(modifier = Modifier.fillMaxWidth()) {
                NavRow(
                    title = "Export and import",
                    subtitle = "Back up or move dictionary, snippets, profiles and settings.",
                    onClick = { onNavigate(Route.BACKUP) }
                )
            }

            Card(modifier = Modifier.fillMaxWidth()) {
                NavRow(
                    title = "History",
                    subtitle = "Optional local list of what you dictated, with a word count.",
                    trailing = if (settings.historyEnabled) "On" else "Off",
                    onClick = { onNavigate(Route.HISTORY) }
                )
            }

            Card(modifier = Modifier.fillMaxWidth()) {
                NavRow(
                    title = "Writing style",
                    subtitle = "Personal, Work, Email and Other, each with its own tone.",
                    onClick = { onNavigate(Route.STYLES) }
                )
            }

            Card(modifier = Modifier.fillMaxWidth()) {
                NavRow(
                    title = "Cleanup rules",
                    subtitle = "Self-correction, spoken punctuation and lists, per language.",
                    trailing = settings.cleanup.languages.sorted().joinToString(" ") { it.uppercase() }.ifEmpty { "Off" },
                    onClick = { onNavigate(Route.CLEANUP) }
                )
            }

            Card(modifier = Modifier.fillMaxWidth()) {
                NavRow(
                    title = "Bubble appearance",
                    subtitle = "Size, opacity and shrink to a dot, with a live preview.",
                    trailing = "${settings.bubble.sizePercent}%",
                    onClick = { onNavigate(Route.BUBBLE) }
                )
            }

            // --- Dictionary and snippets live on their own screens ---
            Card(modifier = Modifier.fillMaxWidth()) {
                NavRow(
                    title = "Dictionary",
                    subtitle = "Names and jargon to spell correctly.",
                    trailing = settings.dictionaryTerms.size.toString(),
                    onClick = { onNavigate(Route.DICTIONARY) }
                )
                HorizontalDivider(color = Hd.colors.divider, modifier = Modifier.padding(horizontal = 16.dp))
                NavRow(
                    title = "Snippets",
                    subtitle = "Short trigger phrases that expand to saved text.",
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
                        Text("Filter bad transcripts", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "Collapse runaway repeats (\"that that that\", looping syllables) and drop words in a script outside your selected languages. Short repeats like \"very very\" are kept.",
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

            SectionHeader("Privacy", "TipVoice has no cloud account, analytics or tracking. On-device profiles keep audio on this phone; own-server profiles send it only to your server.")

            Card(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                        Text("Protect sensitive fields", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "Hide the droplet and never record, insert or read text in password, card, PIN and one-time-code fields. Needs the accessibility service.",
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

            // --- Last Dictation Debug (in-memory only) ---
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Diagnostics (no user text)", style = MaterialTheme.typography.titleLarge)
                    Text(
                        "Counts and insertion path only. Your dictated text is never stored here.",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
                if (lastDebug != null) {
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        TextButton(onClick = {
                            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                            clipboard?.setPrimaryClip(
                                ClipData.newPlainText("TipVoice diagnostics", lastDebug!!.formatForClipboard())
                            )
                            Toast.makeText(context, "Copied diagnostics to clipboard.", Toast.LENGTH_SHORT).show()
                        }) {
                            Text("Copy")
                        }
                        TextButton(onClick = { LastDictationDebugStore.clear() }) {
                            Text("Clear")
                        }
                    }
                }
            }

            Card(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    val dbg = lastDebug
                    if (dbg == null) {
                        Text(
                            "No dictation yet in this session.",
                            style = MaterialTheme.typography.bodySmall
                        )
                    } else {
                        Text(
                            text = dbg.formatForClipboard(),
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
            }

            SectionHeader("به‌روزرسانی · Update", "نسخه تازه از ریلیز رسمی TipVoice با بررسی SHA-256 نصب می‌شود.")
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
                                updateBusy = true
                                scope.launch {
                                    runCatching {
                                        ir.tipstopnetwork.tipvoice.update.AppUpdater.downloadAndInstall(context, info) { pct ->
                                            updateStatus = "در حال دانلود… $pct٪"
                                        }
                                    }.onSuccess { updateStatus = "نصب‌کننده سیستم باز شد." }
                                        .onFailure { updateStatus = "خطا: ${it.message}" }
                                    updateBusy = false
                                }
                            },
                            enabled = !updateBusy,
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("دانلود و نصب ${info.versionName}") }
                    } else {
                        OutlinedButton(
                            onClick = {
                                updateBusy = true
                                updateStatus = "در حال بررسی…"
                                scope.launch {
                                    runCatching { ir.tipstopnetwork.tipvoice.update.AppUpdater.check() }
                                        .onSuccess {
                                            updateInfo = it
                                            updateStatus = if (it.isNewer) "نسخه ${it.versionName} آماده است."
                                                else "همین نسخه، تازه‌ترین است."
                                        }
                                        .onFailure { updateStatus = "بررسی ناموفق: ${it.message}" }
                                    updateBusy = false
                                }
                            },
                            enabled = !updateBusy,
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("بررسی به‌روزرسانی") }
                    }
                }
            }

            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = "${AppVersion(BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE).footerPrefix()} — Pipeline design inspired by cjpais/Handy (MIT). No cloud SDKs, no analytics.",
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
@Composable
fun SessionLimitRow(seconds: Int, onCommit: (Int) -> Unit) {
    var draft by remember(seconds) { mutableStateOf(seconds.toFloat()) }
    val steps = (SessionLimit.MAX_SECONDS - SessionLimit.MIN_SECONDS) / SessionLimit.STEP_SECONDS - 1
    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("Session limit", style = MaterialTheme.typography.titleMedium)
            Text(SessionLimit.format(draft.toInt()), style = MaterialTheme.typography.bodyMedium, color = Hd.colors.accent)
        }
        Text(
            "TipVoice warns a minute before the limit, then stops and still transcribes what you recorded.",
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
        Text("Quiet speech", style = MaterialTheme.typography.titleMedium)
        Text(
            "If TipVoice cuts you off or misses soft speech, raise the gain and the sensitivity.",
            style = MaterialTheme.typography.bodySmall,
            color = Hd.colors.textSecondary
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("Input gain", style = MaterialTheme.typography.bodyMedium)
            Text("${gain.toInt()}%", style = MaterialTheme.typography.bodyMedium, color = Hd.colors.accent)
        }
        ir.tipstopnetwork.tipvoice.ui.components.Slider(
            value = gain, onValueChange = { gain = it },
            valueRange = AudioTuning.MIN_GAIN.toFloat()..AudioTuning.MAX_GAIN.toFloat(),
            onValueChangeFinished = { onCommit(AudioTuning(gain.toInt(), sens.toInt())) }
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("Speech sensitivity", style = MaterialTheme.typography.bodyMedium)
            Text("${sens.toInt()}%", style = MaterialTheme.typography.bodyMedium, color = Hd.colors.accent)
        }
        ir.tipstopnetwork.tipvoice.ui.components.Slider(
            value = sens, onValueChange = { sens = it },
            valueRange = 0f..100f,
            onValueChangeFinished = { onCommit(AudioTuning(gain.toInt(), sens.toInt())) }
        )
    }
}

package ir.tipstopnetwork.tipvoice.data

import android.content.Context
import android.content.SharedPreferences
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import ir.tipstopnetwork.tipvoice.audio.AudioTuning
import ir.tipstopnetwork.tipvoice.audio.SessionLimit
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(
    name = "tipvoice_settings",
    produceMigrations = { listOf(AutoHideKeyboardMigration) }
)

class SettingsRepository(
    context: Context,
    /** Overridable so JVM tests can use plain preferences; production always uses encrypted storage. */
    secretPrefsFactory: ((Context) -> SharedPreferences)? = null
) {

    private val appContext = context.applicationContext
    private val json = Json {
        ignoreUnknownKeys = true
        prettyPrint = true
        encodeDefaults = true
    }

    private val secretPrefs: SharedPreferences by lazy {
        secretPrefsFactory?.let { return@lazy it(appContext) }
        val masterKey = MasterKey.Builder(appContext)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()
        EncryptedSharedPreferences.create(
            appContext,
            SECRET_PREFS_NAME,
            masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
        )
    }

    private val secretsRevision = MutableStateFlow(0)

    val settingsFlow: Flow<AppSettings> = combine(
        appContext.dataStore.data,
        secretsRevision
    ) { prefs, _ ->
        val storedProfiles = decodeProfiles(prefs[KEY_PROFILES])
        val rawProfiles = if (storedProfiles.isNotEmpty()) {
            storedProfiles
        } else {
            migrateLegacyProfile(prefs)
        }
        val globalLangs = selectedLanguages(prefs)
        val langsMigrated = prefs[KEY_PROFILE_LANGS_MIGRATED] ?: false
        val profiles = applyLanguageMigration(rawProfiles, globalLangs, langsMigrated)
            .ifEmpty { listOf(defaultPersianProfile()) }

        val requestedActiveId = prefs[KEY_ACTIVE_PROFILE_ID]
        val activeProfile = profiles.firstOrNull { it.id == requestedActiveId && it.enabled }
            ?: profiles.firstOrNull { it.enabled }
            ?: profiles.firstOrNull { it.id == requestedActiveId }
            ?: profiles.firstOrNull()
        val activeSecrets = activeProfile?.takeUnless { it.isOnDevice }?.let { loadSecrets(it.id) } ?: ProfileSecrets()

        AppSettings(
            profiles = profiles,
            activeProfileId = activeProfile?.id,
            activeSecrets = activeSecrets,
            language = selectedLanguages(prefs).let { sel ->
                if (sel.isEmpty()) LanguageOption.PERSIAN else Languages.optionFor(sel)
            },
            languages = selectedLanguages(prefs).ifEmpty { setOf("fa") },
            bubbleControls = prefs[KEY_BUBBLE_CONTROLS] ?: false,
            dictionaryTerms = decodeDictionary(prefs[KEY_DICTIONARY]),
            snippets = decodeSnippets(prefs[KEY_SNIPPETS]),
            autoHideBubble = AutoHideBubblePreference.resolve(
                stored = prefs[AutoHideBubblePreference.KEY_AUTO_HIDE_BUBBLE],
                migrated = prefs[AutoHideBubblePreference.KEY_MIGRATED] ?: false
            ),
            vadAutoStopEnabled = prefs[KEY_VAD_AUTO_STOP] ?: true,
            // Migration: installs before 0.1.15 have no mode key; derive it from the locked
            // dedicated profile so their manual language is kept exactly.
            dictationLanguageMode = DictationLanguageMode.fromStored(prefs[KEY_DICTATION_MODE])
                ?: when (DictationLanguageSwitch.currentCode(profiles, activeProfile?.id)) {
                    "az" -> DictationLanguageMode.AZERBAIJANI
                    else -> DictationLanguageMode.PERSIAN
                },
            autoLanguagePrior = prefs[KEY_AUTO_PRIOR]?.takeIf { DictationLanguageSwitch.isSupported(it) }
                ?: DictationLanguageSwitch.currentCode(profiles, activeProfile?.id) ?: "fa",
            adaptiveEndpointEnabled = prefs[KEY_ADAPTIVE_ENDPOINT] ?: true,
            trailingSilenceMs = ir.tipstopnetwork.tipvoice.audio.EnergyVad.resolveTrailingSilenceMs(
                storedMs = prefs[KEY_TRAILING_SILENCE_MS],
                defaultMigrated = prefs[KEY_TRAILING_SILENCE_DEFAULT_MIGRATED] ?: false
            ),
            autoStartOnKeyboard = prefs[KEY_AUTO_START_KEYBOARD] ?: false,
            bubbleEnabled = prefs[KEY_BUBBLE_ENABLED] ?: true,
            uiLanguage = prefs[KEY_UI_LANGUAGE] ?: "fa",
            bubble = BubbleAppearance(
                sizePercent = prefs[KEY_BUBBLE_SIZE] ?: BubbleAppearance.DEFAULT_SIZE,
                opacityPercent = prefs[KEY_BUBBLE_OPACITY] ?: BubbleAppearance.MAX_OPACITY,
                shrinkWhenIdle = prefs[KEY_BUBBLE_SHRINK] ?: false
            ).sanitized(),
            onboardingCompleted = prefs[KEY_ONBOARDING_COMPLETED] ?: false,
            tipShown = prefs[KEY_TIP_SHOWN] ?: false,
            holdToTalk = prefs[KEY_HOLD_TO_TALK] ?: false,
            protectSensitiveFields = prefs[KEY_PROTECT_SENSITIVE] ?: true,
            transcriptGuard = prefs[KEY_TRANSCRIPT_GUARD] ?: true,
            sessionLimitSeconds = SessionLimit.sanitize(prefs[KEY_SESSION_LIMIT] ?: SessionLimit.DEFAULT_SECONDS),
            cleanup = CleanupOptions(
                languages = CleanupOptions.decodeLanguages(prefs[KEY_CLEANUP_LANGS]),
                selfCorrection = prefs[KEY_CLEANUP_SELF] ?: true,
                spokenPunctuation = prefs[KEY_CLEANUP_PUNCT] ?: true,
                numberedLists = prefs[KEY_CLEANUP_LISTS] ?: true
            ),
            historyEnabled = prefs[KEY_HISTORY] ?: false,
            audio = AudioTuning(
                prefs[KEY_GAIN] ?: AudioTuning.DEFAULT_GAIN,
                prefs[KEY_SENSITIVITY] ?: AudioTuning.DEFAULT_SENSITIVITY
            ).sanitized(),
            styles = runCatching { prefs[KEY_STYLES]?.let { json.decodeFromString<StyleSettings>(it) } }.getOrNull() ?: StyleSettings()
        )
    }

    suspend fun getSettings(): AppSettings = settingsFlow.first()

    fun loadSecrets(profileId: String): ProfileSecrets {
        val legacySttKey = secretPrefs.getString(LEGACY_KEY_STT_API_KEY, "") ?: ""
        val legacyLlmKey = secretPrefs.getString(LEGACY_KEY_LLM_API_KEY, "") ?: ""
        return ProfileSecrets(
            bearerToken = secretPrefs.getString(secretKey(profileId, "bearer"), null)
                ?: if (profileId == LEGACY_PROFILE_ID) legacySttKey else "",
            basicUsername = secretPrefs.getString(secretKey(profileId, "basic_user"), "") ?: "",
            basicPassword = secretPrefs.getString(secretKey(profileId, "basic_pass"), "") ?: "",
            customHeaderValue = secretPrefs.getString(secretKey(profileId, "custom_val"), "") ?: "",
            llmApiKey = secretPrefs.getString(secretKey(profileId, "llm_key"), null)
                ?: if (profileId == LEGACY_PROFILE_ID) legacyLlmKey else ""
        )
    }

    fun saveSecrets(profileId: String, secrets: ProfileSecrets) {
        secretPrefs.edit()
            .putString(secretKey(profileId, "bearer"), secrets.bearerToken.trim())
            .putString(secretKey(profileId, "basic_user"), secrets.basicUsername.trim())
            .putString(secretKey(profileId, "basic_pass"), secrets.basicPassword)
            .putString(secretKey(profileId, "custom_val"), secrets.customHeaderValue.trim())
            .putString(secretKey(profileId, "llm_key"), secrets.llmApiKey.trim())
            .apply()
        secretsRevision.value++
    }

    private fun deleteSecrets(profileId: String) {
        secretPrefs.edit()
            .remove(secretKey(profileId, "bearer"))
            .remove(secretKey(profileId, "basic_user"))
            .remove(secretKey(profileId, "basic_pass"))
            .remove(secretKey(profileId, "custom_val"))
            .remove(secretKey(profileId, "llm_key"))
            .apply()
        secretsRevision.value++
    }

    suspend fun saveProfile(profile: ServerProfile, secrets: ProfileSecrets, setActive: Boolean = true) {
        val cleaned = profile.copy(
            name = profile.name.trim().ifEmpty { profile.preset.label },
            baseUrl = profile.baseUrl.trim(),
            customHeaderName = profile.customHeaderName.trim(),
            sttModel = profile.sttModel.trim().ifEmpty { AppSettings.DEFAULT_STT_MODEL },
            llmUrl = profile.llmUrl.trim(),
            llmModel = profile.llmModel.trim(),
            llmPrompt = profile.llmPrompt.trim().ifEmpty { AppSettings.DEFAULT_CLEANUP_PROMPT },
            languages = Languages.all.map { it.code }.filter { it in Languages.sanitize(profile.languages) },
            enabled = profile.enabled
        )
        saveSecrets(cleaned.id, secrets)
        appContext.dataStore.edit { prefs ->
            val current = decodeProfiles(prefs[KEY_PROFILES]).ifEmpty { migrateLegacyProfile(prefs) }
            val updated = if (current.any { it.id == cleaned.id }) {
                current.map { if (it.id == cleaned.id) cleaned else it }
            } else {
                current + cleaned
            }
            prefs[KEY_PROFILES] = json.encodeToString(updated)
            prefs[KEY_PROFILE_LANGS_MIGRATED] = true
            if (setActive || prefs[KEY_ACTIVE_PROFILE_ID].isNullOrBlank()) {
                prefs[KEY_ACTIVE_PROFILE_ID] = cleaned.id
            }
        }
    }

    suspend fun deleteProfile(profileId: String) {
        deleteSecrets(profileId)
        appContext.dataStore.edit { prefs ->
            val current = decodeProfiles(prefs[KEY_PROFILES])
            var remaining = current.filterNot { it.id == profileId }
            if (remaining.isNotEmpty() && remaining.none { it.enabled }) {
                remaining = remaining.mapIndexed { i, p -> if (i == 0) p.copy(enabled = true) else p }
            }
            prefs[KEY_PROFILES] = json.encodeToString(remaining)
            val nextActive = remaining.firstOrNull { it.enabled } ?: remaining.firstOrNull()
            if (prefs[KEY_ACTIVE_PROFILE_ID] == profileId || remaining.none { it.id == prefs[KEY_ACTIVE_PROFILE_ID] }) {
                prefs[KEY_ACTIVE_PROFILE_ID] = nextActive?.id ?: ""
            }
        }
    }

    suspend fun setActiveProfile(profileId: String) {
        appContext.dataStore.edit { prefs ->
            val current = decodeProfiles(prefs[KEY_PROFILES])
            val target = current.firstOrNull { it.id == profileId } ?: return@edit
            val updated = if (!target.enabled) {
                current.map { if (it.id == profileId) it.copy(enabled = true) else it }
            } else current
            if (updated !== current) prefs[KEY_PROFILES] = json.encodeToString(updated)
            prefs[KEY_ACTIVE_PROFILE_ID] = profileId
        }
    }

    /**
     * One-tap dictation language: "fa" (Persian, default) or "az" (Azerbaijani Turkish,
     * Perso-Arabic script). Creates/enables the dedicated on-device profile, disables the
     * other of the pair so dictation locks to one model, and makes it active. The pack
     * itself is downloaded separately, only when the user asks (Settings / pack screen).
     * Returns the active profile, or null for an unsupported code.
     */
    suspend fun setDictationLanguage(code: String): ServerProfile? {
        if (!DictationLanguageSwitch.isSupported(code)) return null
        var result: DictationLanguageSwitch.Result? = null
        appContext.dataStore.edit { prefs ->
            val current = decodeProfiles(prefs[KEY_PROFILES])
                .ifEmpty { listOf(defaultPersianProfile()) }
            val switched = DictationLanguageSwitch.switch(current, code)
            result = switched
            prefs[KEY_PROFILES] = json.encodeToString(switched.profiles)
            prefs[KEY_ACTIVE_PROFILE_ID] = switched.activeProfileId
            prefs[KEY_LANGUAGES] = Languages.encode(setOf(code))
            prefs[KEY_LANGUAGE] = Languages.optionFor(setOf(code)).code
            prefs[KEY_PROFILE_LANGS_MIGRATED] = true
            prefs[KEY_DICTATION_MODE] = code
            // A manual choice is also the prior for automatic mode / live preview.
            prefs[KEY_AUTO_PRIOR] = code
        }
        return result?.let { r -> r.profiles.firstOrNull { it.id == r.activeProfileId } }
    }

    /**
     * Three-way dictation language (0.1.15): locked fa, locked az, or automatic fa/az.
     * Automatic keeps both dedicated profiles enabled and the prior language active for the
     * provisional live preview. Callers must check both packs are installed first and tell
     * the user transparently when one is missing.
     */
    suspend fun setDictationLanguageMode(mode: DictationLanguageMode): ServerProfile? {
        if (mode != DictationLanguageMode.AUTO_FA_AZ) return setDictationLanguage(mode.stored)
        var result: DictationLanguageSwitch.Result? = null
        appContext.dataStore.edit { prefs ->
            val current = decodeProfiles(prefs[KEY_PROFILES])
                .ifEmpty { listOf(defaultPersianProfile()) }
            val prior = prefs[KEY_AUTO_PRIOR]?.takeIf { DictationLanguageSwitch.isSupported(it) }
                ?: DictationLanguageSwitch.currentCode(current, prefs[KEY_ACTIVE_PROFILE_ID]) ?: "fa"
            val switched = DictationLanguageSwitch.switchAuto(current, prior)
            result = switched
            prefs[KEY_PROFILES] = json.encodeToString(switched.profiles)
            prefs[KEY_ACTIVE_PROFILE_ID] = switched.activeProfileId
            prefs[KEY_LANGUAGES] = Languages.encode(setOf("fa", "az"))
            prefs[KEY_LANGUAGE] = LanguageOption.AUTO.code
            prefs[KEY_PROFILE_LANGS_MIGRATED] = true
            prefs[KEY_DICTATION_MODE] = DictationLanguageMode.AUTO_FA_AZ.stored
            prefs[KEY_AUTO_PRIOR] = prior
        }
        return result?.let { r -> r.profiles.firstOrNull { it.id == r.activeProfileId } }
    }

    /** Remember the detected language as next time's live-preview prior (automatic mode only). */
    suspend fun setAutoLanguagePrior(code: String) {
        if (!DictationLanguageSwitch.isSupported(code)) return
        appContext.dataStore.edit { prefs ->
            if (prefs[KEY_DICTATION_MODE] != DictationLanguageMode.AUTO_FA_AZ.stored) return@edit
            prefs[KEY_AUTO_PRIOR] = code
            val current = decodeProfiles(prefs[KEY_PROFILES])
            DictationLanguageSwitch.profileFor(current, code)?.let { profile ->
                if (profile.enabled) prefs[KEY_ACTIVE_PROFILE_ID] = profile.id
            }
        }
    }

    suspend fun setAdaptiveEndpointEnabled(enabled: Boolean) {
        appContext.dataStore.edit { it[KEY_ADAPTIVE_ENDPOINT] = enabled }
    }

    /**
     * Enables or disables a profile. The last enabled profile cannot be turned off.
     * Disabling the active profile moves the active marker to the next enabled one.
     * @return false if the change was refused (would leave zero enabled profiles).
     */
    suspend fun setProfileEnabled(profileId: String, enabled: Boolean): Boolean {
        var accepted = true
        appContext.dataStore.edit { prefs ->
            val current = decodeProfiles(prefs[KEY_PROFILES])
            val target = current.firstOrNull { it.id == profileId }
            if (target == null) {
                accepted = false
                return@edit
            }
            if (target.enabled == enabled) return@edit
            if (!enabled && current.count { it.enabled } <= 1) {
                accepted = false
                return@edit
            }
            val updated = current.map { if (it.id == profileId) it.copy(enabled = enabled) else it }
            prefs[KEY_PROFILES] = json.encodeToString(updated)
            val activeId = prefs[KEY_ACTIVE_PROFILE_ID]
            val activeStillEnabled = updated.any { it.id == activeId && it.enabled }
            if (!activeStillEnabled) {
                val next = updated.firstOrNull { it.enabled }
                if (next != null) prefs[KEY_ACTIVE_PROFILE_ID] = next.id
            }
        }
        return accepted
    }

    suspend fun setProfileLanguages(profileId: String, selected: Set<String>) {
        val clean = Languages.all.map { it.code }.filter { it in Languages.sanitize(selected) }
        appContext.dataStore.edit { prefs ->
            val current = decodeProfiles(prefs[KEY_PROFILES])
            val updated = current.map { if (it.id == profileId) it.copy(languages = clean) else it }
            prefs[KEY_PROFILES] = json.encodeToString(updated)
            prefs[KEY_PROFILE_LANGS_MIGRATED] = true
        }
    }

    /** Switches a profile between the on-device engine and its own server. */
    suspend fun setProfileEngine(profileId: String, engine: SpeechEngine) {
        appContext.dataStore.edit { prefs ->
            val current = decodeProfiles(prefs[KEY_PROFILES])
            prefs[KEY_PROFILES] = json.encodeToString(current.map { if (it.id == profileId) it.copy(engine = engine) else it })
        }
    }

    /** Picks the pack an on-device profile uses, keeping only the languages that pack has. */
    suspend fun setProfilePack(profileId: String, packId: String) {
        val pack = ir.tipstopnetwork.tipvoice.engine.ModelPacks.find(packId) ?: return
        appContext.dataStore.edit { prefs ->
            val current = decodeProfiles(prefs[KEY_PROFILES])
            prefs[KEY_PROFILES] = json.encodeToString(current.map {
                if (it.id == profileId) it.copy(engine = SpeechEngine.ON_DEVICE, packId = pack.id, languages = it.languages.filter { c -> c in pack.codes })
                else it
            })
            prefs[KEY_PROFILE_LANGS_MIGRATED] = true
        }
    }

    /**
     * First run: one enabled on-device profile per pack in [plan], serving the languages chosen for it.
     * With two or more packs, auto-detect routes each dictation between them. Returns the new profiles.
     */
    suspend fun addOnDeviceProfiles(plan: List<Pair<ir.tipstopnetwork.tipvoice.engine.ModelPack, Set<String>>>): List<ServerProfile> {
        val created = plan.map { (pack, codes) ->
            ServerProfile.onDevice(
                packId = pack.id,
                languages = Languages.all.map { it.code }.filter { it in codes },
                name = Languages.all.filter { it.code in codes }.joinToString(" · ") { it.name }.ifEmpty { pack.id }
            )
        }
        if (created.isEmpty()) return created
        appContext.dataStore.edit { prefs ->
            val current = decodeProfiles(prefs[KEY_PROFILES]).ifEmpty { migrateLegacyProfile(prefs) }
            prefs[KEY_PROFILES] = json.encodeToString(current + created)
            prefs[KEY_PROFILE_LANGS_MIGRATED] = true
            prefs[KEY_ACTIVE_PROFILE_ID] = created.first().id
        }
        return created
    }

    /** Cycles to the next enabled profile and returns it (or the only enabled profile if fewer than two). */
    suspend fun cycleActiveProfile(): ServerProfile? {
        val settings = getSettings()
        val enabled = settings.enabledProfiles
        if (enabled.size < 2) return settings.activeProfile
        val currentIdx = enabled.indexOfFirst { it.id == settings.activeProfileId }.let { if (it < 0) 0 else it }
        val next = enabled[(currentIdx + 1) % enabled.size]
        setActiveProfile(next.id)
        return next
    }

    /** Exports all saved profiles as JSON without any secrets (API keys/passwords/header values). */
    fun exportProfilesWithoutSecrets(profiles: List<ServerProfile>): String {
        return json.encodeToString(profiles)
    }

    /** Builds a backup JSON. Secrets are included only when [includeSecrets] is true. */
    suspend fun exportBackup(includeSecrets: Boolean): String {
        val settings = getSettings()
        return BackupCodec.encode(BackupCodec.build(settings, ::loadSecrets, includeSecrets))
    }

    /** Merges a backup into the current settings. Returns what was imported, or the reason it was refused. */
    suspend fun importBackup(text: String, restoreSecrets: Boolean): Result<ImportSummary> {
        val file = when (val parsed = BackupCodec.parse(text)) {
            is ImportParse.Rejected -> return Result.failure(IllegalArgumentException(parsed.reason))
            is ImportParse.Ok -> parsed.file
        }
        val current = getSettings()
        saveDictionaryTerms(BackupCodec.mergeDictionary(current.dictionaryTerms, file.dictionary))
        saveSnippets(BackupCodec.mergeSnippets(current.snippets, file.snippets))

        var secretsRestored = false
        file.profiles.forEach { incoming ->
            val known = current.profiles.firstOrNull { it.id == incoming.id }
            val secrets = if (restoreSecrets) file.secrets?.get(incoming.id)?.toProfileSecrets() else null
            if (secrets != null) secretsRestored = true
            // Without secrets in the file, an existing profile keeps its stored keys.
            saveProfile(incoming, secrets ?: if (known != null) loadSecrets(known.id) else ProfileSecrets(), setActive = false)
        }

        file.preferences?.let { p ->
            appContext.dataStore.edit { prefs ->
                val langs = if (p.languages.isNotEmpty()) Languages.sanitize(p.languages) else Languages.sanitize(listOf(p.language))
                prefs[KEY_LANGUAGES] = Languages.encode(langs)
                prefs[KEY_LANGUAGE] = Languages.optionFor(langs).code
                val current = decodeProfiles(prefs[KEY_PROFILES])
                if (current.any { it.languages.isEmpty() } && langs.isNotEmpty()) {
                    val list = Languages.all.map { it.code }.filter { it in langs }
                    prefs[KEY_PROFILES] = json.encodeToString(
                        current.map { prof -> if (prof.languages.isEmpty()) prof.copy(languages = list) else prof }
                    )
                }
                prefs[KEY_PROFILE_LANGS_MIGRATED] = true
                prefs[AutoHideBubblePreference.KEY_AUTO_HIDE_BUBBLE] = p.autoHideBubble
                prefs[AutoHideBubblePreference.KEY_MIGRATED] = true
                prefs[KEY_VAD_AUTO_STOP] = p.vadAutoStop
                prefs[KEY_HOLD_TO_TALK] = p.holdToTalk
                prefs[KEY_PROTECT_SENSITIVE] = p.protectSensitiveFields
                prefs[KEY_HISTORY] = p.historyEnabled
                prefs[KEY_STYLES] = json.encodeToString(p.styles)
            }
            setBubbleAppearance(BubbleAppearance(p.bubbleSizePercent, p.bubbleOpacityPercent, p.bubbleShrinkWhenIdle))
            setSessionLimitSeconds(p.sessionLimitSeconds)
            setCleanupOptions(CleanupOptions(p.cleanupLanguages.toSet(), p.cleanupSelfCorrection, p.cleanupSpokenPunctuation, p.cleanupNumberedLists))
            setAudioTuning(AudioTuning(p.inputGainPercent, p.speechSensitivityPercent))
        }
        return Result.success(
            ImportSummary(file.dictionary.size, file.snippets.size, file.profiles.size, secretsRestored, file.preferences != null)
        )
    }

    /** TipVoice default: one enabled offline Persian profile; no server profile is created. */
    private fun defaultPersianProfile() = ServerProfile(
        id = DEFAULT_PROFILE_ID,
        name = "فارسی آفلاین",
        authType = AuthType.NONE,
        languages = listOf("fa"),
        enabled = true,
        engine = SpeechEngine.ON_DEVICE,
        packId = "en-fa",
    )

    private fun selectedLanguages(prefs: Preferences): Set<String> {
        val raw = prefs[KEY_LANGUAGES]
        if (raw != null) return Languages.decode(raw)
        // Migrate the old single choice.
        return Languages.sanitize(listOfNotNull(prefs[KEY_LANGUAGE]?.takeIf { it.isNotBlank() }))
    }

    suspend fun setLanguages(selected: Set<String>) {
        val clean = Languages.sanitize(selected)
        val encoded = Languages.encode(clean)
        val list = if (encoded.isEmpty()) emptyList() else encoded.split(",")
        appContext.dataStore.edit {
            it[KEY_LANGUAGES] = encoded
            it[KEY_LANGUAGE] = Languages.optionFor(clean).code
            // Older backups still write the global list; copy it onto profiles that have none.
            if (it[KEY_PROFILE_LANGS_MIGRATED] != true && list.isNotEmpty()) {
                val current = decodeProfiles(it[KEY_PROFILES])
                if (current.isNotEmpty()) {
                    it[KEY_PROFILES] = json.encodeToString(
                        current.map { p -> if (p.languages.isEmpty()) p.copy(languages = list) else p }
                    )
                    it[KEY_PROFILE_LANGS_MIGRATED] = true
                }
            }
        }
    }

    suspend fun setLanguage(language: LanguageOption) {
        appContext.dataStore.edit { it[KEY_LANGUAGE] = language.code }
    }

    suspend fun saveDictionaryTerms(terms: List<String>) {
        val cleaned = terms.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        appContext.dataStore.edit { prefs ->
            prefs[KEY_DICTIONARY] = json.encodeToString(cleaned)
        }
    }

    suspend fun saveSnippets(snippets: List<Snippet>) {
        val cleaned = snippets
            .map { Snippet(it.trigger.trim(), it.expansion.trim()) }
            .filter { it.trigger.isNotEmpty() && it.expansion.isNotEmpty() }
        appContext.dataStore.edit { prefs ->
            prefs[KEY_SNIPPETS] = json.encodeToString(cleaned)
        }
    }

    suspend fun setAutoHideBubble(autoHide: Boolean) {
        appContext.dataStore.edit {
            it[AutoHideBubblePreference.KEY_AUTO_HIDE_BUBBLE] = autoHide
            it[AutoHideBubblePreference.KEY_MIGRATED] = true
        }
    }

    suspend fun setBubbleEnabled(enabled: Boolean) {
        appContext.dataStore.edit { it[KEY_BUBBLE_ENABLED] = enabled }
    }

    suspend fun setUiLanguage(code: String) {
        val clean = if (code == "en") "en" else "fa"
        appContext.dataStore.edit { it[KEY_UI_LANGUAGE] = clean }
        // Mirror for attachBaseContext locale before DataStore loads.
        appContext.getSharedPreferences("ui_lang", android.content.Context.MODE_PRIVATE)
            .edit().putString("code", clean).apply()
    }

    suspend fun setVadAutoStopEnabled(enabled: Boolean) {
        appContext.dataStore.edit { it[KEY_VAD_AUTO_STOP] = enabled }
    }

    suspend fun setTrailingSilenceMs(ms: Int) {
        appContext.dataStore.edit {
            it[KEY_TRAILING_SILENCE_MS] =
                ir.tipstopnetwork.tipvoice.audio.EnergyVad.sanitizeTrailingSilenceMs(ms)
            it[KEY_TRAILING_SILENCE_DEFAULT_MIGRATED] = true
        }
    }

    suspend fun setAutoStartOnKeyboard(enabled: Boolean) {
        appContext.dataStore.edit { it[KEY_AUTO_START_KEYBOARD] = enabled }
    }

    suspend fun setBubbleAppearance(appearance: BubbleAppearance) {
        val clean = appearance.sanitized()
        appContext.dataStore.edit {
            it[KEY_BUBBLE_SIZE] = clean.sizePercent
            it[KEY_BUBBLE_OPACITY] = clean.opacityPercent
            it[KEY_BUBBLE_SHRINK] = clean.shrinkWhenIdle
        }
    }

    suspend fun setHoldToTalk(enabled: Boolean) {
        appContext.dataStore.edit { it[KEY_HOLD_TO_TALK] = enabled }
    }

    suspend fun setProtectSensitiveFields(enabled: Boolean) {
        appContext.dataStore.edit { it[KEY_PROTECT_SENSITIVE] = enabled }
    }

    suspend fun setTranscriptGuard(enabled: Boolean) {
        appContext.dataStore.edit { it[KEY_TRANSCRIPT_GUARD] = enabled }
    }

    suspend fun setSessionLimitSeconds(seconds: Int) {
        appContext.dataStore.edit { it[KEY_SESSION_LIMIT] = SessionLimit.sanitize(seconds) }
    }

    suspend fun setCleanupOptions(options: CleanupOptions) {
        appContext.dataStore.edit {
            it[KEY_CLEANUP_LANGS] = options.encodeLanguages()
            it[KEY_CLEANUP_SELF] = options.selfCorrection
            it[KEY_CLEANUP_PUNCT] = options.spokenPunctuation
            it[KEY_CLEANUP_LISTS] = options.numberedLists
        }
    }

    suspend fun setStyles(styles: StyleSettings) {
        appContext.dataStore.edit { it[KEY_STYLES] = json.encodeToString(styles) }
    }

    suspend fun setHistoryEnabled(enabled: Boolean) {
        appContext.dataStore.edit { it[KEY_HISTORY] = enabled }
    }

    suspend fun setAudioTuning(tuning: AudioTuning) {
        val t = tuning.sanitized()
        appContext.dataStore.edit {
            it[KEY_GAIN] = t.gainPercent
            it[KEY_SENSITIVITY] = t.sensitivityPercent
        }
    }

    suspend fun setBubbleControls(enabled: Boolean) {
        appContext.dataStore.edit { it[KEY_BUBBLE_CONTROLS] = enabled }
    }

    suspend fun setTipShown(shown: Boolean) {
        appContext.dataStore.edit { it[KEY_TIP_SHOWN] = shown }
    }

    suspend fun setOnboardingCompleted(completed: Boolean) {
        appContext.dataStore.edit { it[KEY_ONBOARDING_COMPLETED] = completed }
    }

    private fun migrateLegacyProfile(prefs: Preferences): List<ServerProfile> {
        val legacyUrl = prefs[LEGACY_KEY_SERVER_URL].orEmpty().trim()
        if (legacyUrl.isEmpty()) return emptyList()
        val preset = when {
            legacyUrl.startsWith("https://", ignoreCase = true) -> ProfilePreset.PUBLIC_HTTPS
            legacyUrl.contains("100.") || legacyUrl.contains(".ts.net") -> ProfilePreset.TAILSCALE_HTTP
            else -> ProfilePreset.LOCAL_NETWORK_HTTP
        }
        return listOf(
            ServerProfile(
                id = LEGACY_PROFILE_ID,
                name = "Default",
                preset = preset,
                baseUrl = legacyUrl,
                authType = AuthType.BEARER,
                sttModel = prefs[LEGACY_KEY_STT_MODEL] ?: AppSettings.DEFAULT_STT_MODEL,
                cleanupEnabled = prefs[LEGACY_KEY_CLEANUP_ENABLED] ?: false,
                llmUrl = prefs[LEGACY_KEY_LLM_URL] ?: "",
                llmModel = prefs[LEGACY_KEY_LLM_MODEL] ?: "",
                llmPrompt = prefs[LEGACY_KEY_LLM_PROMPT] ?: AppSettings.DEFAULT_CLEANUP_PROMPT
            )
        )
    }

    private fun secretKey(profileId: String, field: String) = "profile_${profileId}_$field"

    private fun applyLanguageMigration(
        profiles: List<ServerProfile>,
        global: Set<String>,
        migrated: Boolean
    ): List<ServerProfile> {
        if (migrated || global.isEmpty()) return profiles
        val list = Languages.all.map { it.code }.filter { it in global }
        if (list.isEmpty()) return profiles
        return profiles.map { if (it.languages.isEmpty()) it.copy(languages = list) else it }
    }

    private fun decodeProfiles(raw: String?): List<ServerProfile> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching { json.decodeFromString<List<ServerProfile>>(raw) }.getOrDefault(emptyList())
    }

    private fun decodeDictionary(raw: String?): List<String> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching { json.decodeFromString<List<String>>(raw) }.getOrDefault(emptyList())
    }

    private fun decodeSnippets(raw: String?): List<Snippet> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching { json.decodeFromString<List<Snippet>>(raw) }.getOrDefault(emptyList())
    }

    companion object {
        private const val SECRET_PREFS_NAME = "tipvoice_secret_prefs"
        private const val LEGACY_PROFILE_ID = "legacy-default-profile"
        private const val DEFAULT_PROFILE_ID = "tipvoice-fa-offline"
        private const val LEGACY_KEY_STT_API_KEY = "stt_api_key"
        private const val LEGACY_KEY_LLM_API_KEY = "llm_api_key"

        private val KEY_PROFILES = stringPreferencesKey("server_profiles")
        private val KEY_ACTIVE_PROFILE_ID = stringPreferencesKey("active_profile_id")
        private val KEY_LANGUAGES = stringPreferencesKey("languages")
        private val KEY_PROFILE_LANGS_MIGRATED = booleanPreferencesKey("profile_langs_migrated")
        private val KEY_LANGUAGE = stringPreferencesKey("language")
        private val KEY_DICTIONARY = stringPreferencesKey("dictionary_terms")
        private val KEY_SNIPPETS = stringPreferencesKey("snippets")
        private val KEY_VAD_AUTO_STOP = booleanPreferencesKey("vad_auto_stop")
        private val KEY_DICTATION_MODE = stringPreferencesKey("dictation_language_mode")
        private val KEY_AUTO_PRIOR = stringPreferencesKey("auto_language_prior")
        private val KEY_ADAPTIVE_ENDPOINT = booleanPreferencesKey("adaptive_endpoint")
        private val KEY_TRAILING_SILENCE_MS = intPreferencesKey("trailing_silence_ms")
        private val KEY_TRAILING_SILENCE_DEFAULT_MIGRATED =
            booleanPreferencesKey("trailing_silence_default_migrated_v2")
        private val KEY_AUTO_START_KEYBOARD = booleanPreferencesKey("auto_start_keyboard")
        private val KEY_BUBBLE_SIZE = intPreferencesKey("bubble_size_percent")
        private val KEY_BUBBLE_OPACITY = intPreferencesKey("bubble_opacity_percent")
        private val KEY_BUBBLE_SHRINK = booleanPreferencesKey("bubble_shrink_idle")
        private val KEY_HOLD_TO_TALK = booleanPreferencesKey("hold_to_talk")
        private val KEY_TRANSCRIPT_GUARD = booleanPreferencesKey("transcript_guard")
        private val KEY_PROTECT_SENSITIVE = booleanPreferencesKey("protect_sensitive_fields")
        private val KEY_SESSION_LIMIT = intPreferencesKey("session_limit_seconds")
        private val KEY_CLEANUP_LANGS = stringPreferencesKey("cleanup_languages")
        private val KEY_CLEANUP_SELF = booleanPreferencesKey("cleanup_self_correction")
        private val KEY_CLEANUP_PUNCT = booleanPreferencesKey("cleanup_spoken_punctuation")
        private val KEY_CLEANUP_LISTS = booleanPreferencesKey("cleanup_numbered_lists")
        private val KEY_STYLES = stringPreferencesKey("writing_styles")
        private val KEY_HISTORY = booleanPreferencesKey("history_enabled")
        private val KEY_GAIN = intPreferencesKey("input_gain_percent")
        private val KEY_SENSITIVITY = intPreferencesKey("vad_sensitivity_percent")
        private val KEY_BUBBLE_CONTROLS = booleanPreferencesKey("bubble_controls")
        private val KEY_BUBBLE_ENABLED = booleanPreferencesKey("bubble_enabled")
        private val KEY_UI_LANGUAGE = stringPreferencesKey("ui_language")
        private val KEY_TIP_SHOWN = booleanPreferencesKey("tip_shown")
        private val KEY_ONBOARDING_COMPLETED = booleanPreferencesKey("onboarding_completed")

        // Legacy v0.1 keys for automatic migration
        private val LEGACY_KEY_SERVER_URL = stringPreferencesKey("server_url")
        private val LEGACY_KEY_STT_MODEL = stringPreferencesKey("stt_model")
        private val LEGACY_KEY_CLEANUP_ENABLED = booleanPreferencesKey("cleanup_enabled")
        private val LEGACY_KEY_LLM_URL = stringPreferencesKey("llm_url")
        private val LEGACY_KEY_LLM_MODEL = stringPreferencesKey("llm_model")
        private val LEGACY_KEY_LLM_PROMPT = stringPreferencesKey("llm_prompt")
    }
}

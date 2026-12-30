package ir.tipstopnetwork.tipvoice.data

/**
 * «گزارش تشخیصی برای آنا» — one-tap diagnostic report (0.1.27).
 *
 * Privacy contract: the report contains versions, states, counts, paths and
 * timestamps only. Dictated/user text is never an input. Server URLs are
 * masked to their scheme, secrets are reported as present/absent booleans,
 * and every known secret value plus URL/bearer-like patterns are scrubbed
 * from the assembled text (including log lines) before it can be copied,
 * shared or saved. Copy, share and save all use this exact same string.
 */
data class DiagnosticInput(
    val generatedAt: String,
    val versionName: String,
    val versionCode: Int,
    val deviceManufacturer: String,
    val deviceModel: String,
    val androidRelease: String,
    val androidSdk: Int,
    val uiLanguage: String,
    val dictationLanguageMode: String,
    val autoDetectLanguage: Boolean = false,
    val profileName: String,
    val engine: String,
    val packId: String,
    val packStatuses: Map<String, String>,
    val profileCount: Int,
    val enabledProfileCount: Int,
    val authType: String,
    val baseUrl: String,
    val llmUrl: String,
    val sttModel: String,
    val llmModel: String,
    val cleanupEnabled: Boolean,
    val trustUserCa: Boolean,
    /** Secret values, used ONLY to scrub them out and report presence. Never printed. */
    val secretValues: List<String>,
    val bubbleEnabled: Boolean,
    val bubbleRunning: Boolean,
    val overlayGranted: Boolean,
    val microphoneGranted: Boolean,
    /** Accessibility turned on in system settings. */
    val accessibilityEnabled: Boolean,
    /** Accessibility service actually bound/connected in this process (0.1.25 lesson). */
    val accessibilityConnected: Boolean,
    /** Bind/unbind counts this process (0.1.29 lifecycle evidence). */
    val accessibilityConnects: Int = 0,
    val accessibilityDisconnects: Int = 0,
    /** Persisted across process restarts (0.1.36): totals + last health. */
    val accessibilityConnectsTotal: Int = 0,
    val accessibilityDisconnectsTotal: Int = 0,
    val accessibilityLastHealth: String = "unknown",
    val accessibilityLastChangeAtMs: Long = 0L,
    val accessibilityBrokenSinceMs: Long = 0L,
    val batteryExempt: Boolean,
    val keyboardVisible: Boolean,
    val sensitiveFieldFocused: Boolean,
    /** Best-effort network state without new permissions; "unknown" when unavailable. */
    val networkStatus: String,
    val vadAutoStopEnabled: Boolean,
    val adaptiveEndpointEnabled: Boolean,
    val trailingSilenceMs: Int,
    val autoStartOnKeyboard: Boolean,
    val holdToTalk: Boolean,
    val protectSensitiveFields: Boolean,
    val sessionLimitSeconds: Int,
    val transcriptGuard: Boolean,
    val historyEnabled: Boolean,
    val dictionaryTermCount: Int,
    val snippetCount: Int,
    val lastDebug: LastDictationDebug?,
    val logLines: List<String>,
)

object DiagnosticReport {

    const val FILE_NAME = "tipvoice-diagnostic-report.txt"
    private const val MAX_LOG_LINES = 120
    private const val MAX_LAST_ACTIONS = 10
    private const val MASK = "***"

    private val urlPattern = Regex("""(?i)\b[a-z][a-z0-9+.-]*://\S+""")
    // (?<![=\w]) keeps authType=BEARER (an enum label) intact; \b after the
    // keyword keeps words like secretsPresent intact.
    private val bearerPattern = Regex("""(?i)(?<![=\w])(bearer|token|password|api[_-]?key|secret)\b\s*[:=]?\s*\S+""")
    private val stuckMarkers = listOf(
        "failed", "failure", "error", "blocked", "pending", "not connected",
        "instance is null", "exception", "timeout", "denied"
    )

    /** Scheme only; host, port, path and query (which may carry tokens) are hidden. */
    fun maskUrl(url: String): String {
        val clean = url.trim()
        if (clean.isEmpty()) return "(empty)"
        val scheme = clean.substringBefore("://", missingDelimiterValue = "")
        return if (scheme.isNotEmpty() && scheme.length <= 12) "$scheme://$MASK" else MASK
    }

    /** Removes known secret values, URLs and bearer/token-like fragments from [text]. */
    fun scrub(text: String, secretValues: List<String>): String {
        var out = text
        secretValues.filter { it.length >= 4 }.sortedByDescending { it.length }
            .forEach { out = out.replace(it, MASK) }
        out = urlPattern.replace(out) { maskUrl(it.value) }
        out = bearerPattern.replace(out) { "${it.groupValues[1]}=$MASK" }
        return out
    }

    fun build(input: DiagnosticInput): String {
        val lines = input.logLines.takeLast(MAX_LOG_LINES)
        // 0.1.32: a step failure that a later fallback recovered from is not a
        // stuck point (0.1.31 log: paste step failed, set_text inserted 240
        // chars, report still showed stuckPoint/error). Only markers after the
        // last success line count as unresolved.
        val lastSuccess = lines.indexOfLast { line ->
            line.contains("inserted=true") || line.contains("outcome=success") ||
                line.contains("[insert] inserted")
        }
        val unresolved = if (lastSuccess >= 0) lines.drop(lastSuccess + 1) else lines
        val stuck = unresolved.lastOrNull { line ->
            stuckMarkers.any { line.contains(it, ignoreCase = true) }
        }
        val errorLines = unresolved.filter { line ->
            stuckMarkers.any { line.contains(it, ignoreCase = true) }
        }.takeLast(MAX_LAST_ACTIONS)
        val warmUp = lines.lastOrNull { it.contains("warmUp") }
        val activePackStatus = input.packStatuses[input.packId] ?: "none"
        val secretsPresent = input.secretValues.count { it.isNotBlank() }

        val report = buildString {
            appendLine("=== گزارش تشخیصی برای آنا / TipVoice diagnostic report (no user text) ===")
            appendLine("generatedAt: ${input.generatedAt}")
            appendLine()
            appendLine("[app/device]")
            appendLine("app: TipVoice ${input.versionName} (${input.versionCode})")
            appendLine("engine/core: ${input.engine} (tinyasr on-device pack=${input.packId.ifEmpty { "none" }})")
            appendLine("device: ${input.deviceManufacturer} ${input.deviceModel}")
            appendLine("android: ${input.androidRelease} (sdk=${input.androidSdk})")
            appendLine()
            appendLine("[language/profile/packs]")
            appendLine("uiLanguage=${input.uiLanguage} dictationLanguageMode=${input.dictationLanguageMode} autoDetectLanguage=${input.autoDetectLanguage} (manual default Persian; auto=opt-in tinylid fa/az)")
            appendLine("profile=${input.profileName} profiles=${input.profileCount} enabledProfiles=${input.enabledProfileCount}")
            appendLine("activePack=${input.packId.ifEmpty { "none" }} activePackStatus=$activePackStatus")
            if (input.packStatuses.isEmpty()) {
                appendLine("packs: none reported")
            } else {
                input.packStatuses.toSortedMap().forEach { (id, status) ->
                    appendLine("pack $id: $status")
                }
            }
            appendLine()
            appendLine("[permissions/state]")
            appendLine("microphone=${input.microphoneGranted} overlay=${input.overlayGranted} batteryExempt=${input.batteryExempt}")
            appendLine("accessibilityEnabled=${input.accessibilityEnabled} accessibilityServiceConnected=${input.accessibilityConnected}")
            appendLine("accessibilityConnects=${input.accessibilityConnects} accessibilityDisconnects=${input.accessibilityDisconnects}")
            appendLine("accessibilityHistoryTotal connects=${input.accessibilityConnectsTotal} disconnects=${input.accessibilityDisconnectsTotal} lastHealth=${input.accessibilityLastHealth} lastChangeAtMs=${input.accessibilityLastChangeAtMs} brokenSinceMs=${input.accessibilityBrokenSinceMs}")
            if (input.accessibilityEnabled && !input.accessibilityConnected) {
                appendLine("accessibilityWarning: enabled in settings but service NOT connected; toggle TipVoice accessibility off/on")
            }
            appendLine("bubbleEnabled=${input.bubbleEnabled} bubbleRunning=${input.bubbleRunning}")
            appendLine("keyboardVisible=${input.keyboardVisible} sensitiveFieldFocused=${input.sensitiveFieldFocused}")
            appendLine()
            appendLine("[network]")
            appendLine("networkStatus=${input.networkStatus}")
            appendLine("exitIp=n/a ping=n/a (offline dictation; no extra permission requested)")
            appendLine()
            appendLine("[settings masked]")
            // 0.1.31: an on-device profile has no server; don't print dead
            // whisper/LLM defaults that read like live configuration.
            val onDevice = input.engine.equals("ON_DEVICE", true) || input.packId.isNotEmpty()
            if (onDevice && input.baseUrl.isBlank() && !input.cleanupEnabled) {
                appendLine("serverProfile=none (on-device dictation) cleanupEnabled=false")
            } else {
                appendLine("authType=${input.authType} baseUrl=${maskUrl(input.baseUrl)} llmUrl=${maskUrl(input.llmUrl)}")
                appendLine("sttModel=${input.sttModel} llmModel=${input.llmModel} cleanupEnabled=${input.cleanupEnabled} trustUserCa=${input.trustUserCa}")
            }
            appendLine("secretsPresent=$secretsPresent (values never included)")
            appendLine(
                "vadAutoStop=${input.vadAutoStopEnabled} adaptiveEndpoint=${input.adaptiveEndpointEnabled} " +
                    "trailingSilenceMs=${input.trailingSilenceMs} autoStartOnKeyboard=${input.autoStartOnKeyboard} " +
                    "holdToTalk=${input.holdToTalk} protectSensitiveFields=${input.protectSensitiveFields} " +
                    "sessionLimitSeconds=${input.sessionLimitSeconds} transcriptGuard=${input.transcriptGuard} " +
                    "historyEnabled=${input.historyEnabled}"
            )
            appendLine("dictionaryTerms=${input.dictionaryTermCount} snippets=${input.snippetCount} (counts only)")
            appendLine()
            appendLine("[self-test]")
            appendLine("activePackReady=${activePackStatus == "Installed"}")
            appendLine("warmUpLast=${warmUp ?: "none recorded"}")
            appendLine("insertionServiceConnected=${input.accessibilityConnected}")
            val debug = input.lastDebug
            if (debug == null) {
                appendLine("lastInsert: none recorded")
            } else {
                appendLine(
                    "lastInsert: path=${debug.nodeInfo?.insertionPath ?: "failed"} " +
                        "rawChars=${debug.rawChars} cleanedChars=${debug.cleanedChars} insertedChars=${debug.insertedChars}"
                )
                debug.nodeInfo?.failureReason?.let { appendLine("lastInsertFailure: $it") }
            }
            appendLine()
            appendLine("[last actions / stuck point]")
            appendLine("stuckPoint: ${stuck ?: "none detected"}")
            if (errorLines.isEmpty()) {
                appendLine("errors: none recorded")
            } else {
                errorLines.forEach { appendLine("error: $it") }
            }
            appendLine("lastActions:")
            if (lines.isEmpty()) {
                appendLine("(no log lines)")
            } else {
                lines.takeLast(MAX_LAST_ACTIONS).forEach { appendLine(it) }
            }
            appendLine()
            appendLine("[recent log, timestamps, no user text]")
            if (lines.isEmpty()) {
                appendLine("(no log lines)")
            } else {
                lines.forEach { appendLine(it) }
            }
        }.trimEnd()
        // Final scrub over everything, so even a log line that somehow carried
        // a URL or secret can never leave the phone in this report.
        return scrub(report, input.secretValues)
    }
}

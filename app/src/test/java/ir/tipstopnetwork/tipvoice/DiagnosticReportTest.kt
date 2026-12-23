package ir.tipstopnetwork.tipvoice

import ir.tipstopnetwork.tipvoice.data.DiagnosticInput
import ir.tipstopnetwork.tipvoice.data.DiagnosticReport
import ir.tipstopnetwork.tipvoice.data.FocusedNodeDebugInfo
import ir.tipstopnetwork.tipvoice.data.LastDictationDebug
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DiagnosticReportTest {

    private fun input(
        accessibilityEnabled: Boolean = true,
        accessibilityConnected: Boolean = false,
        logLines: List<String> = listOf(
            "23:29:22 [insert] target capture skipped: accessibility not connected",
            "23:29:32 [dictation] inserted=false path=failed chars=85"
        )
    ) = DiagnosticInput(
        generatedAt = "2026-12-21 11:30:00",
        versionName = "0.1.27",
        versionCode = 127,
        deviceManufacturer = "Xiaomi",
        deviceModel = "21091116UG",
        androidRelease = "14",
        androidSdk = 34,
        uiLanguage = "fa",
        dictationLanguageMode = "fa",
        profileName = "فارسی آفلاین",
        engine = "ON_DEVICE",
        packId = "en-fa",
        packStatuses = mapOf("en-fa" to "Installed", "tr-az" to "Installed"),
        profileCount = 2,
        enabledProfileCount = 1,
        authType = "BEARER",
        baseUrl = "https://secret-host.example.com:8010/v1?key=URLSECRET123",
        llmUrl = "http://192.168.1.50:11434/private",
        sttModel = "whisper-large-v3-turbo",
        llmModel = "llama",
        cleanupEnabled = false,
        trustUserCa = false,
        secretValues = listOf("BEARERSECRET123", "armin-user", "PASSWORDSECRET123", "HEADERSECRET123", "LLMKEYSECRET123"),
        bubbleEnabled = true,
        bubbleRunning = true,
        overlayGranted = true,
        microphoneGranted = true,
        accessibilityEnabled = accessibilityEnabled,
        accessibilityConnected = accessibilityConnected,
        batteryExempt = true,
        keyboardVisible = false,
        sensitiveFieldFocused = false,
        networkStatus = "unknown (no network permission)",
        vadAutoStopEnabled = true,
        adaptiveEndpointEnabled = true,
        trailingSilenceMs = 3000,
        autoStartOnKeyboard = false,
        holdToTalk = false,
        protectSensitiveFields = true,
        sessionLimitSeconds = 120,
        transcriptGuard = true,
        historyEnabled = false,
        dictionaryTermCount = 3,
        snippetCount = 1,
        lastDebug = LastDictationDebug(
            rawChars = 89, cleanedChars = 89, insertedChars = 0,
            nodeInfo = FocusedNodeDebugInfo(
                insertionPath = "failed",
                failureReason = "AccessibilityService instance is null"
            )
        ),
        logLines = logLines
    )

    @Test fun reportContainsRequiredSections() {
        val report = DiagnosticReport.build(input())
        listOf(
            "گزارش تشخیصی برای آنا", "generatedAt: 2026-12-21 11:30:00",
            "[app/device]", "TipVoice 0.1.27 (127)", "tinyasr", "Xiaomi 21091116UG",
            "android: 14 (sdk=34)",
            "[language/profile/packs]", "dictationLanguageMode=fa",
            "pack en-fa: Installed", "pack tr-az: Installed",
            "[permissions/state]", "microphone=true", "overlay=true", "batteryExempt=true",
            "bubbleRunning=true",
            "[network]", "exitIp=n/a ping=n/a",
            "[settings masked]", "[self-test]", "activePackReady=true",
            "lastInsert: path=failed", "insertedChars=0",
            "[last actions / stuck point]", "stuckPoint:",
            "[recent log, timestamps, no user text]",
            "23:29:32 [dictation] inserted=false path=failed chars=85"
        ).forEach { assertTrue("missing: $it\n$report", report.contains(it)) }
    }

    @Test fun accessibilityEnabledVersusConnectedBothShown() {
        val report = DiagnosticReport.build(input(accessibilityEnabled = true, accessibilityConnected = false))
        assertTrue(report.contains("accessibilityEnabled=true accessibilityServiceConnected=false"))
        assertTrue(report.contains("accessibilityWarning:"))
        assertTrue(report.contains("insertionServiceConnected=false"))

        val connected = DiagnosticReport.build(input(accessibilityEnabled = true, accessibilityConnected = true))
        assertTrue(connected.contains("accessibilityEnabled=true accessibilityServiceConnected=true"))
        assertFalse(connected.contains("accessibilityWarning:"))
    }

    @Test fun secretsUrlsAndUserTextNeverAppear() {
        val dictated = "این متن دیکته کاربر است و نباید در گزارش باشد"
        val report = DiagnosticReport.build(
            input(
                logLines = listOf(
                    "11:00:00 [net] POST https://secret-host.example.com/v1?key=URLSECRET123 bearer BEARERSECRET123",
                    "11:00:01 [auth] password=PASSWORDSECRET123 token: HEADERSECRET123"
                )
            )
        )
        listOf(
            "BEARERSECRET123", "PASSWORDSECRET123", "HEADERSECRET123", "LLMKEYSECRET123",
            "URLSECRET123", "secret-host.example.com", "192.168.1.50", dictated
        ).forEach { assertFalse("leaked: $it\n$report", report.contains(it)) }
        assertTrue(report.contains("baseUrl=https://***"))
        assertTrue(report.contains("llmUrl=http://***"))
        assertTrue(report.contains("secretsPresent=5"))
    }

    @Test fun onDeviceProfileOmitsDeadServerDefaults() {
        val report = DiagnosticReport.build(input().copy(baseUrl = "", llmUrl = ""))
        assertTrue(report.contains("serverProfile=none (on-device dictation)"))
        assertFalse(report.contains("whisper-large-v3-turbo"))
        assertFalse(report.contains("sttModel="))
    }

    @Test fun copyShareSavePayloadIsIdenticalAndDeterministic() {
        // UI copy, share and save all use the single string from build();
        // rebuilding from the same state must produce byte-identical payload.
        val copyPayload = DiagnosticReport.build(input())
        val savePayload = DiagnosticReport.build(input())
        assertEquals(copyPayload, savePayload)
        assertEquals("tipvoice-diagnostic-report.txt", DiagnosticReport.FILE_NAME)
    }

    @Test fun stuckPointIsLastFailureLine() {
        val report = DiagnosticReport.build(input())
        assertTrue(
            report.contains(
                "stuckPoint: 23:29:32 [dictation] inserted=false path=failed chars=85"
            )
        )
        val clean = DiagnosticReport.build(
            input(logLines = listOf("11:00:00 [insert] path=paste chars=10 ok=true"))
        )
        assertTrue(clean.contains("stuckPoint: none detected"))
        assertTrue(clean.contains("errors: none recorded"))
    }

    @Test fun recoveredStepFailureIsNotStuckPoint() {
        // 0.1.31 device log: paste step failed, set_text fallback inserted.
        val report = DiagnosticReport.build(
            input(
                logLines = listOf(
                    "05:51:13 [insert] step failed step=paste reason=set_text and paste did not change the field",
                    "05:51:13 [insert] inserted source=focus path=set_text targetMs=237",
                    "05:51:13 [dictation] inserted=true path=set_text chars=240",
                )
            )
        )
        assertTrue(report.contains("stuckPoint: none detected"))
        assertTrue(report.contains("errors: none recorded"))
    }

    @Test fun maskUrlKeepsOnlyScheme() {
        assertEquals("https://***", DiagnosticReport.maskUrl("https://host.example/x?y=1"))
        assertEquals("(empty)", DiagnosticReport.maskUrl(""))
        assertEquals("***", DiagnosticReport.maskUrl("not a url with secret"))
    }
}

package ir.tipstopnetwork.tipvoice.screenshots

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.background
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import ir.tipstopnetwork.tipvoice.screenshots.ScreenshotSupport.shoot
import ir.tipstopnetwork.tipvoice.ui.SessionLimitRow
import ir.tipstopnetwork.tipvoice.ui.components.Card
import ir.tipstopnetwork.tipvoice.ui.theme.Hd
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Renders the batch-2 screens to PNG when `-Dtipvoice.screenshots.dir` is set; otherwise skipped. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi")
class Batch2Screenshots {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    @Before fun check() = ScreenshotSupport.assumeEnabled()

    @androidx.compose.runtime.Composable
    private fun Frame(content: @androidx.compose.runtime.Composable () -> Unit) {
        Column(Modifier.fillMaxSize().background(Hd.colors.background).padding(16.dp)) { content() }
    }

    @Test fun sessionLimitDark() = rule.shoot("20-session-limit", true) { Frame { Card { SessionLimitRow(300) {} } } }
    @Test fun sessionLimitLight() = rule.shoot("20-session-limit", false) { Frame { Card { SessionLimitRow(300) {} } } }

    @Test fun cleanupRulesDark() = rule.shoot("21-cleanup-rules", true) { ir.tipstopnetwork.tipvoice.ui.CleanupRulesScreen(ir.tipstopnetwork.tipvoice.data.CleanupOptions(), {}, {}) }
    @Test fun cleanupRulesLight() = rule.shoot("21-cleanup-rules", false) { ir.tipstopnetwork.tipvoice.ui.CleanupRulesScreen(ir.tipstopnetwork.tipvoice.data.CleanupOptions(), {}, {}) }

    private fun styles() = ir.tipstopnetwork.tipvoice.data.StyleSettings()
        .withStyle(ir.tipstopnetwork.tipvoice.data.AppCategory.PERSONAL, ir.tipstopnetwork.tipvoice.data.WritingStyle.VERY_CASUAL)
        .withStyle(ir.tipstopnetwork.tipvoice.data.AppCategory.WORK, ir.tipstopnetwork.tipvoice.data.WritingStyle.CASUAL)
        .withStyle(ir.tipstopnetwork.tipvoice.data.AppCategory.EMAIL, ir.tipstopnetwork.tipvoice.data.WritingStyle.FORMAL)
        .withApp("com.example.notes", ir.tipstopnetwork.tipvoice.data.AppCategory.WORK)

    @Test fun stylesDark() = rule.shoot("22-styles", true) { ir.tipstopnetwork.tipvoice.ui.StylesScreen(styles(), null, {}, {}) }
    @Test fun stylesLight() = rule.shoot("22-styles", false) { ir.tipstopnetwork.tipvoice.ui.StylesScreen(styles(), null, {}, {}) }
    @Test fun stylePickerDark() = rule.shoot("23-style-picker", true) { ir.tipstopnetwork.tipvoice.ui.StylesScreen(styles(), null, {}, {}, initialPicker = ir.tipstopnetwork.tipvoice.data.AppCategory.EMAIL) }
    @Test fun stylePickerLight() = rule.shoot("23-style-picker", false) { ir.tipstopnetwork.tipvoice.ui.StylesScreen(styles(), null, {}, {}, initialPicker = ir.tipstopnetwork.tipvoice.data.AppCategory.EMAIL) }
    @Test fun addAppLight() = rule.shoot("24-style-add-app", false) { ir.tipstopnetwork.tipvoice.ui.StylesScreen(styles(), "com.whatsapp", {}, {}, initialAddApp = ir.tipstopnetwork.tipvoice.data.AppCategory.WORK) }

    private val hist = listOf(
        ir.tipstopnetwork.tipvoice.data.HistoryEntry(1_764_000_000_000, "Hey, are we still on for lunch tomorrow? I can do noon."),
        ir.tipstopnetwork.tipvoice.data.HistoryEntry(1_763_990_000_000, "سلام، فردا ناهار با هم می‌ریم؟"),
        ir.tipstopnetwork.tipvoice.data.HistoryEntry(1_763_900_000_000, "Remind me to send the invoice on Monday."),
    )
    @Test fun historyDark() = rule.shoot("25-history", true) { ir.tipstopnetwork.tipvoice.ui.HistoryScreen(true, hist, {}, {}, {}, {}, {}) }
    @Test fun historyLight() = rule.shoot("25-history", false) { ir.tipstopnetwork.tipvoice.ui.HistoryScreen(true, hist, {}, {}, {}, {}, {}) }
    @Test fun historyOffLight() = rule.shoot("26-history-off", false) { ir.tipstopnetwork.tipvoice.ui.HistoryScreen(false, emptyList(), {}, {}, {}, {}, {}) }

    @Test fun quietDark() = rule.shoot("27-quiet-speech", true) { Frame { Card { ir.tipstopnetwork.tipvoice.ui.QuietSpeechRows(ir.tipstopnetwork.tipvoice.audio.AudioTuning(200, 70)) {} } } }
    @Test fun quietLight() = rule.shoot("27-quiet-speech", false) { Frame { Card { ir.tipstopnetwork.tipvoice.ui.QuietSpeechRows(ir.tipstopnetwork.tipvoice.audio.AudioTuning(200, 70)) {} } } }

    @Test fun backupDark() = rule.shoot("28-export-import", true) { ir.tipstopnetwork.tipvoice.ui.BackupScreen(null, {}, {}, {}) }
    @Test fun backupLight() = rule.shoot("28-export-import", false) { ir.tipstopnetwork.tipvoice.ui.BackupScreen("Imported 6 words, 3 snippets, 1 profiles, settings.", {}, {}, {}, initialSecrets = true) }

    @Test fun languagesDark() = rule.shoot("29-languages", true) { ir.tipstopnetwork.tipvoice.ui.LanguagesScreen(setOf("en", "fa"), {}, {}) }
    @Test fun languagesLight() = rule.shoot("29-languages", false) { ir.tipstopnetwork.tipvoice.ui.LanguagesScreen(setOf("en", "fa"), {}, {}) }

    @Test fun settingsProfilesDark() = rule.shoot("30-settings-profiles", true) { ir.tipstopnetwork.tipvoice.ui.SettingsProfilesPreview(expandedFirst = false) }
    @Test fun settingsProfilesLight() = rule.shoot("30-settings-profiles", false) { ir.tipstopnetwork.tipvoice.ui.SettingsProfilesPreview(expandedFirst = false) }
    @Test fun settingsProfileExpandedDark() = rule.shoot("31-settings-profile-expanded", true) { ir.tipstopnetwork.tipvoice.ui.SettingsProfilesPreview(expandedFirst = true) }
    @Test fun settingsProfileExpandedLight() = rule.shoot("31-settings-profile-expanded", false) { ir.tipstopnetwork.tipvoice.ui.SettingsProfilesPreview(expandedFirst = true) }
}

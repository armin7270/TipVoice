// SPDX-License-Identifier: GPL-3.0-or-later
package ir.tipstopnetwork.tipvoice.screenshots

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.LayoutDirection
import androidx.test.core.app.ApplicationProvider
import ir.tipstopnetwork.tipvoice.data.SettingsRepository
import ir.tipstopnetwork.tipvoice.engine.ModelPacks
import ir.tipstopnetwork.tipvoice.engine.PackStatus
import ir.tipstopnetwork.tipvoice.screenshots.ScreenshotSupport.shoot
import ir.tipstopnetwork.tipvoice.ui.AboutStitchScreen
import ir.tipstopnetwork.tipvoice.ui.AccessibilityStitchScreen
import ir.tipstopnetwork.tipvoice.ui.DiagnosticsStitchScreen
import ir.tipstopnetwork.tipvoice.ui.PacksScreen
import ir.tipstopnetwork.tipvoice.ui.SettingsScreen
import ir.tipstopnetwork.tipvoice.ui.UiLang
import ir.tipstopnetwork.tipvoice.ui.components.PrimaryTab
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Approved Stitch frames (0.1.30) rendered from the real screens at the
 * export's 390x884 viewport, Persian RTL and English LTR, light and dark.
 * Skipped unless `-Dtipvoice.screenshots.dir` is set.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w390dp-h884dp-xxhdpi")
class Batch5StitchScreenshots {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    @Before fun check() = ScreenshotSupport.assumeEnabled()

    @After fun resetLanguage() = UiLang.set("fa")

    private fun repository(): SettingsRepository {
        val context = ApplicationProvider.getApplicationContext<Context>()
        return SettingsRepository(context) { ctx ->
            ctx.getSharedPreferences("stitch-screenshots", Context.MODE_PRIVATE)
        }
    }

    @Composable
    private fun Localized(lang: String, content: @Composable () -> Unit) {
        UiLang.set(lang)
        CompositionLocalProvider(
            LocalLayoutDirection provides if (lang == "en") LayoutDirection.Ltr else LayoutDirection.Rtl,
        ) { content() }
    }

    private fun home(lang: String, dark: Boolean) = rule.shoot("60-stitch-home-$lang", dark) {
        Localized(lang) {
            SettingsScreen(
                repository = repository(),
                onOpenOnboarding = {},
                selectedTab = PrimaryTab.SETTINGS,
                onSelectTab = {},
            )
        }
    }

    private fun access(lang: String, dark: Boolean) = rule.shoot("61-stitch-access-$lang", dark) {
        Localized(lang) {
            AccessibilityStitchScreen(PrimaryTab.ACCESS, {}, {})
        }
    }

    private fun packs(lang: String, dark: Boolean) = rule.shoot("62-stitch-packs-$lang", dark) {
        Localized(lang) {
            val fa = ModelPacks.find("en-fa")!!
            val az = ModelPacks.find("tr-az")!!
            PacksScreen(
                status = mapOf(
                    fa.id to PackStatus.Installed,
                    az.id to PackStatus.Downloading(
                        doneBytes = (az.downloadBytes * 0.64).toLong(),
                        totalBytes = az.downloadBytes,
                    ),
                ),
                usedBytes = fa.installedBytes + ModelPacks.vad.installedBytes,
                onDownload = {},
                onCancel = {},
                onDelete = {},
                activePackId = fa.id,
                selectedTab = PrimaryTab.PACKS,
                onSelectTab = {},
            )
        }
    }

    private fun diagnostics(lang: String, dark: Boolean) = rule.shoot("63-stitch-diagnostics-$lang", dark) {
        Localized(lang) {
            DiagnosticsStitchScreen(repository(), PrimaryTab.DIAGNOSTICS, {})
        }
    }

    private fun about(lang: String, dark: Boolean) = rule.shoot("64-stitch-about-$lang", dark) {
        Localized(lang) {
            AboutStitchScreen(PrimaryTab.ABOUT, {}, {})
        }
    }

    @Test fun homeFaLight() = home("fa", false)
    @Test fun homeFaDark() = home("fa", true)
    @Test fun homeEnLight() = home("en", false)
    @Test fun homeEnDark() = home("en", true)

    @Test fun accessFaLight() = access("fa", false)
    @Test fun accessFaDark() = access("fa", true)
    @Test fun accessEnLight() = access("en", false)
    @Test fun accessEnDark() = access("en", true)

    @Test fun packsFaLight() = packs("fa", false)
    @Test fun packsFaDark() = packs("fa", true)
    @Test fun packsEnLight() = packs("en", false)
    @Test fun packsEnDark() = packs("en", true)

    @Test fun diagnosticsFaLight() = diagnostics("fa", false)
    @Test fun diagnosticsFaDark() = diagnostics("fa", true)
    @Test fun diagnosticsEnLight() = diagnostics("en", false)
    @Test fun diagnosticsEnDark() = diagnostics("en", true)

    @Test fun aboutFaLight() = about("fa", false)
    @Test fun aboutFaDark() = about("fa", true)
    @Test fun aboutEnLight() = about("en", false)
    @Test fun aboutEnDark() = about("en", true)
}

package ir.tipstopnetwork.tipvoice.screenshots

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import ir.tipstopnetwork.tipvoice.data.ServerProfile
import ir.tipstopnetwork.tipvoice.engine.PackStatus
import ir.tipstopnetwork.tipvoice.screenshots.ScreenshotSupport.shoot
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** On-device engine screens (0.5.0): onboarding language step and the pack manager. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi")
class Batch3Screenshots {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    @Before fun check() = ScreenshotSupport.assumeEnabled()

    private val status = mapOf(
        "en-ru-uk" to PackStatus.Installed,
        "en-es-it-pt" to PackStatus.Downloading(12_400_000, 34_138_702),
        "fr-de" to PackStatus.Failed("The download was corrupted (checksum mismatch). Try again."),
    )


    @Test fun onboardingDark() = rule.shoot("40-onboarding-languages", true) {
        ir.tipstopnetwork.tipvoice.ui.OnboardingScreen(onFinished = {}, initialLanguages = setOf("en", "es"), checkPermissions = false)
    }
    @Test fun onboardingLight() = rule.shoot("40-onboarding-languages", false) {
        ir.tipstopnetwork.tipvoice.ui.OnboardingScreen(onFinished = {}, initialLanguages = setOf("en", "es"), checkPermissions = false)
    }
    @Test fun onboardingDownloadingLight() = rule.shoot("41-onboarding-downloading", false) {
        ir.tipstopnetwork.tipvoice.ui.OnboardingScreen(
            onFinished = {},
            profiles = listOf(ServerProfile.onDevice("en-es-it-pt", listOf("en", "es"), "English · Spanish")),
            packStatus = status,
            checkPermissions = false,
        )
    }
    @Test fun packsDark() = rule.shoot("42-language-packs", true) {
        ir.tipstopnetwork.tipvoice.ui.PacksScreen(status, 38_257_705, {}, {}, {}, {})
    }
    @Test fun packsLight() = rule.shoot("42-language-packs", false) {
        ir.tipstopnetwork.tipvoice.ui.PacksScreen(status, 38_257_705, {}, {}, {}, {})
    }
    @Test fun packPickerLight() = rule.shoot("43-pack-picker", false) {
        ir.tipstopnetwork.tipvoice.ui.PacksScreen(status, 38_257_705, {}, {}, {}, {}, selectedPackId = "en-ru-uk", onSelect = {})
    }
}

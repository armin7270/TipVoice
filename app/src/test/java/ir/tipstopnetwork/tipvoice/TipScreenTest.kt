package ir.tipstopnetwork.tipvoice

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import ir.tipstopnetwork.tipvoice.data.SettingsRepository
import ir.tipstopnetwork.tipvoice.ui.TipScreen
import ir.tipstopnetwork.tipvoice.ui.theme.TipVoiceTheme
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi")
class TipScreenTest {
    @Before fun englishUi() { ir.tipstopnetwork.tipvoice.ui.UiLang.set(\"en\") }
    @After fun persianUi() { ir.tipstopnetwork.tipvoice.ui.UiLang.set(\"fa\") }
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    @Test fun tipExplainsFocusTapSpeakAndDismisses() {
        var done = false
        rule.setContent { TipVoiceTheme(true) { TipScreen { done = true } } }
        rule.onNodeWithText("Focus a field").assertIsDisplayed()
        rule.onNodeWithText("Tap the droplet").assertIsDisplayed()
        rule.onNodeWithText("Speak").assertIsDisplayed()
        rule.onNodeWithText("Got it").performClick()
        assertEquals(true, done)
    }

    @Test fun tipShownFlagPersists() = runBlocking {
        val repo = SettingsRepository(ApplicationProvider.getApplicationContext<Context>())
        assertEquals(false, repo.getSettings().tipShown)
        repo.setTipShown(true)
        assertEquals(true, repo.getSettings().tipShown)
    }

    @Test fun holdToTalkDefaultsOffAndPersists() = runBlocking {
        val repo = SettingsRepository(ApplicationProvider.getApplicationContext<Context>())
        assertEquals(false, repo.getSettings().holdToTalk)
        repo.setHoldToTalk(true)
        assertEquals(true, repo.getSettings().holdToTalk)
    }
}

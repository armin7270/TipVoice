package ir.tipstopnetwork.tipvoice

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import ir.tipstopnetwork.tipvoice.data.BubbleAppearance
import ir.tipstopnetwork.tipvoice.ui.BubbleAppearanceScreen
import ir.tipstopnetwork.tipvoice.ui.theme.TipVoiceTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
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
class BubbleAppearanceScreenTest {
    @Before fun englishUi() { ir.tipstopnetwork.tipvoice.ui.UiLang.set(\"en\") }
    @After fun persianUi() { ir.tipstopnetwork.tipvoice.ui.UiLang.set(\"fa\") }
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun showsSlidersAndPreviewLabels() {
        rule.setContent { TipVoiceTheme(true) { BubbleAppearanceScreen(BubbleAppearance(120, 60, false), {}, {}) } }
        rule.onNodeWithText("Size").assertIsDisplayed()
        rule.onNodeWithText("120%").assertIsDisplayed()
        rule.onNodeWithText("Opacity").assertIsDisplayed()
        rule.onNodeWithText("60%").assertIsDisplayed()
        rule.onNodeWithText("Active").assertIsDisplayed()
        rule.onNodeWithText("Idle").assertIsDisplayed()
    }

    @Test
    fun shrinkSwitchReportsChangeKeepingOtherValues() {
        var last: BubbleAppearance? = null
        rule.setContent {
            TipVoiceTheme(false) { BubbleAppearanceScreen(BubbleAppearance(90, 70, false), { last = it }, {}) }
        }
        rule.onNode(isToggleable()).performClick()
        assertEquals(BubbleAppearance(90, 70, true), last)
    }

    @Test
    fun resetRestoresDefaults() {
        var last: BubbleAppearance? = null
        rule.setContent {
            TipVoiceTheme(false) { BubbleAppearanceScreen(BubbleAppearance(140, 30, true), { last = it }, {}) }
        }
        rule.onNodeWithText("Reset").performClick()
        assertTrue(last == BubbleAppearance())
    }
}

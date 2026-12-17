package ir.tipstopnetwork.tipvoice

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import ir.tipstopnetwork.tipvoice.data.Snippet
import ir.tipstopnetwork.tipvoice.ui.DictionaryScreen
import ir.tipstopnetwork.tipvoice.ui.SnippetsScreen
import ir.tipstopnetwork.tipvoice.ui.theme.TipVoiceTheme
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
class DictionaryScreensTest {
    @Before fun englishUi() { ir.tipstopnetwork.tipvoice.ui.UiLang.set(\"en\") }
    @After fun persianUi() { ir.tipstopnetwork.tipvoice.ui.UiLang.set(\"fa\") }
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    @Test fun emptyDictionaryShowsEmptyStateAndNoSearchField() {
        rule.setContent { TipVoiceTheme(true) { DictionaryScreen(emptyList(), {}, {}) } }
        rule.onNodeWithText("No words yet").assertIsDisplayed()
        rule.onNodeWithText("Search words").assertDoesNotExistCompat()
        rule.onNodeWithContentDescription("Add word").assertIsDisplayed()
    }

    @Test fun searchFiltersTheList() {
        rule.setContent { TipVoiceTheme(false) { DictionaryScreen(listOf("Alpha", "Beta"), {}, {}) } }
        rule.onNodeWithText("Alpha").assertIsDisplayed()
        rule.onNode(hasSetTextAction()).performTextInput("bet")
        rule.onNodeWithText("Beta").assertIsDisplayed()
        rule.onNodeWithText("Alpha").assertDoesNotExistCompat()
        rule.onNode(hasSetTextAction()).performTextInput("zzz")
        rule.onNodeWithText("No matches").assertIsDisplayed()
    }

    @Test fun fabOpensCompactDialogAndAddAppendsWord() {
        var result: List<String>? = null
        rule.setContent { TipVoiceTheme(true) { DictionaryScreen(listOf("Alpha"), { result = it }, {}) } }
        rule.onNodeWithContentDescription("Add word").performClick()
        rule.onNodeWithText("Add word").assertIsDisplayed()
        rule.onNodeWithText("Add").assertIsNotEnabled()
        rule.onNodeWithText("Word or name").performTextInput("Gamma")
        rule.onNodeWithText("Add").assertIsEnabled().performClick()
        assertEquals(listOf("Alpha", "Gamma"), result)
    }

    @Test fun duplicateWordIsRejectedWithMessage() {
        rule.setContent { TipVoiceTheme(true) { DictionaryScreen(listOf("Alpha"), {}, {}, initialShowAdd = true) } }
        rule.onNodeWithText("Word or name").performTextInput("alpha")
        rule.onNodeWithText("\"alpha\" is already in your dictionary.").assertIsDisplayed()
        rule.onNodeWithText("Add").assertIsNotEnabled()
    }

    @Test fun cancelClosesDialogWithoutChange() {
        var called = false
        rule.setContent { TipVoiceTheme(true) { DictionaryScreen(listOf("Alpha"), { called = true }, {}, initialShowAdd = true) } }
        rule.onNodeWithText("Cancel").performClick()
        rule.onNodeWithText("Word or name").assertDoesNotExistCompat()
        assertEquals(false, called)
    }

    @Test fun snippetsEmptyStateAndAddFlow() {
        var result: List<Snippet>? = null
        rule.setContent { TipVoiceTheme(false) { SnippetsScreen(emptyList(), { result = it }, {}) } }
        rule.onNodeWithText("No snippets yet").assertIsDisplayed()
        rule.onNodeWithContentDescription("Add snippet").performClick()
        rule.onNodeWithText("Trigger phrase").performTextInput("sig")
        rule.onNodeWithText("Text to insert").performTextInput("Thanks")
        rule.onNodeWithText("Add").performClick()
        assertEquals(listOf(Snippet("sig", "Thanks")), result)
    }

    @Test fun tappingASnippetEditsIt() {
        var result: List<Snippet>? = null
        rule.setContent { TipVoiceTheme(false) { SnippetsScreen(listOf(Snippet("sig", "Thanks")), { result = it }, {}) } }
        rule.onNodeWithText("sig").performClick()
        rule.onNodeWithText("Edit snippet").assertIsDisplayed()
        rule.onNodeWithText("Text to insert").performTextInput("Many ")
        rule.onNodeWithText("Save").performClick()
        assertEquals(listOf(Snippet("sig", "Many Thanks")), result)
    }
}

private fun androidx.compose.ui.test.SemanticsNodeInteraction.assertDoesNotExistCompat() =
    this.assertDoesNotExist()

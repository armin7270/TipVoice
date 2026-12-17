package ir.tipstopnetwork.tipvoice

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import ir.tipstopnetwork.tipvoice.ui.components.CompactDialog
import ir.tipstopnetwork.tipvoice.ui.theme.TipVoiceTheme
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
class CompactDialogImeTest {
    @Before fun englishUi() { ir.tipstopnetwork.tipvoice.ui.UiLang.set(\"en\") }
    @After fun persianUi() { ir.tipstopnetwork.tipvoice.ui.UiLang.set(\"fa\") }
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun cancelAndAddStayAboveATallImeInset() {
        val imeBottomPx = 900
        rule.setContent {
            TipVoiceTheme(darkTheme = true) {
                CompactDialog(
                    title = "Add snippet",
                    confirmLabel = "Add",
                    confirmEnabled = true,
                    onConfirm = {},
                    onDismiss = {},
                    imeInsets = WindowInsets(0, 0, 0, imeBottomPx),
                ) {
                    OutlinedTextField("sig", {}, label = { Text("Trigger phrase") }, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField("Thanks", {}, label = { Text("Text to insert") }, minLines = 2, modifier = Modifier.fillMaxWidth())
                }
            }
        }
        rule.onNodeWithText("Cancel").assertIsDisplayed()
        val add = rule.onNodeWithText("Add")
        add.assertIsDisplayed()
        val addBottomPx = add.getUnclippedBoundsInRoot().bottom.value * rule.density.density
        val rootBottomPx = rule.onRoot().getUnclippedBoundsInRoot().bottom.value * rule.density.density
        assertTrue(
            "Add bottom ($addBottomPx) should sit above the IME (root $rootBottomPx minus $imeBottomPx px)",
            addBottomPx <= rootBottomPx - imeBottomPx + 2f
        )
    }
}

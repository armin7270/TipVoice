package ir.tipstopnetwork.tipvoice.screenshots

import androidx.compose.runtime.Composable
import com.github.takahirom.roborazzi.captureRoboImage
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.compose.ui.test.onRoot
import androidx.activity.ComponentActivity
import ir.tipstopnetwork.tipvoice.ui.theme.TipVoiceTheme
import org.junit.Assume
import java.io.File

/**
 * Renders real composables to PNG on the JVM (Robolectric native graphics). Skipped unless
 * `-Ptipvoice.screenshots.dir=/some/dir` is passed, so normal CI runs stay fast:
 *
 *     ./gradlew testDebugUnitTest -Dtipvoice.screenshots.dir=/tmp/shots --tests '*Screenshots*'
 */
object ScreenshotSupport {
    val dir: File? get() = System.getProperty("tipvoice.screenshots.dir")?.takeIf { it.isNotBlank() }?.let(::File)

    fun assumeEnabled() = Assume.assumeTrue("screenshots disabled", dir != null)

    fun AndroidComposeTestRule<*, ComponentActivity>.shoot(name: String, dark: Boolean, content: @Composable () -> Unit) {
        setContent { TipVoiceTheme(darkTheme = dark) { content() } }
        waitForIdle()
        val out = File(dir!!, "$name-${if (dark) "dark" else "light"}.png").also { it.parentFile?.mkdirs() }
        onRoot().captureRoboImage(out.path)
    }
}

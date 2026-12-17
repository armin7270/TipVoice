package ir.tipstopnetwork.tipvoice

import ir.tipstopnetwork.tipvoice.update.AppUpdater
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AppUpdaterTest {
    private val sha = "a".repeat(64)

    @Test fun parsesPublishedVersionJson() {
        val info = AppUpdater.parse(
            """{"versionName":"0.2.0","versionCode":200,"apkUrl":"https://github.com/armin7270/TipVoice/releases/download/latest/app-release.apk","sha256":"$sha","sizeBytes":12345}"""
        )
        assertEquals("0.2.0", info.versionName)
        assertEquals(200, info.versionCode)
        assertEquals(12345L, info.sizeBytes)
        assertTrue(info.isNewer)
    }

    @Test fun rejectsMissingOrBadSha() {
        assertThrows(Exception::class.java) {
            AppUpdater.parse("""{"versionName":"0.2.0","versionCode":200,"sha256":"xyz"}""")
        }
    }

    @Test fun autoCheckThrottle() {
        val now = 1_000_000_000L
        // Never checked: check on open.
        assertTrue(AppUpdater.shouldAutoCheck(0L, now))
        // Checked an hour ago (update may have shipped since): check again on open.
        assertTrue(AppUpdater.shouldAutoCheck(now - 60 * 60 * 1000L, now))
        // Checked 30 s ago in the same sitting: dedupe only.
        assertFalse(AppUpdater.shouldAutoCheck(now - 30_000L, now))
        // Interval elapsed: check again.
        assertTrue(AppUpdater.shouldAutoCheck(now - AppUpdater.AUTO_CHECK_INTERVAL_MS, now))
        assertFalse(AppUpdater.shouldAutoCheck(now - AppUpdater.AUTO_CHECK_INTERVAL_MS + 1, now))
    }

    @Test fun rejectsForeignApkUrl() {
        assertThrows(Exception::class.java) {
            AppUpdater.parse(
                """{"versionName":"0.2.0","versionCode":200,"apkUrl":"https://example.com/app.apk","sha256":"$sha"}"""
            )
        }
    }
}

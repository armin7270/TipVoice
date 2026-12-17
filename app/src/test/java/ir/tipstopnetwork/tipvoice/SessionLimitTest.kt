package ir.tipstopnetwork.tipvoice

import ir.tipstopnetwork.tipvoice.audio.SessionLimit
import ir.tipstopnetwork.tipvoice.audio.SessionLimit.Phase
import ir.tipstopnetwork.tipvoice.audio.WavEncoder
import ir.tipstopnetwork.tipvoice.data.SettingsRepository
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SessionLimitTest {
    @Test fun defaultIsFiveMinutesWarnAtFour() {
        assertEquals(300, SessionLimit.DEFAULT_SECONDS)
        assertEquals(240, SessionLimit.warnAtSeconds(300))
    }

    @Test fun phasesFollowElapsedTime() {
        assertEquals(Phase.OK, SessionLimit.phase(10, 300))
        assertEquals(Phase.OK, SessionLimit.phase(239, 300))
        assertEquals(Phase.WARN, SessionLimit.phase(240, 300))
        assertEquals(Phase.WARN, SessionLimit.phase(299, 300))
        assertEquals(Phase.STOP, SessionLimit.phase(300, 300))
        assertEquals(Phase.STOP, SessionLimit.phase(900, 300))
    }

    @Test fun shortLimitsWarnAtThreeQuarters() = assertEquals(45, SessionLimit.warnAtSeconds(60))

    @Test fun limitIsClamped() {
        assertEquals(SessionLimit.MIN_SECONDS, SessionLimit.sanitize(5))
        assertEquals(SessionLimit.MAX_SECONDS, SessionLimit.sanitize(10_000))
    }

    @Test fun formatsMinutesAndSeconds() {
        assertEquals("5:00", SessionLimit.format(300))
        assertEquals("0:45", SessionLimit.format(45))
        assertEquals("1:05", SessionLimit.format(65))
    }

    @Test fun readTimeoutGrowsWithAudioAndIsCapped() {
        val short = WavEncoder.createSilenceWav(1_000).size
        val long = WavEncoder.createSilenceWav(300_000).size
        assertEquals(45_000L + 1_500L, SessionLimit.readTimeoutMs(short))
        assertEquals(240_000L, SessionLimit.readTimeoutMs(long).coerceAtMost(240_000L))
        assert(SessionLimit.readTimeoutMs(long) > SessionLimit.readTimeoutMs(short))
        assertEquals(240_000L, SessionLimit.readTimeoutMs(10_000_000))
    }

    @Test fun settingPersistsAndIsClamped() = runBlocking {
        val repo = SettingsRepository(ApplicationProvider.getApplicationContext<Context>())
        assertEquals(300, repo.getSettings().sessionLimitSeconds)
        repo.setSessionLimitSeconds(120)
        assertEquals(120, repo.getSettings().sessionLimitSeconds)
        repo.setSessionLimitSeconds(99_999)
        assertEquals(600, repo.getSettings().sessionLimitSeconds)
    }
}

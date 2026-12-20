package ir.tipstopnetwork.tipvoice

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import ir.tipstopnetwork.tipvoice.data.AuthType
import ir.tipstopnetwork.tipvoice.data.ProfileSecrets
import ir.tipstopnetwork.tipvoice.data.ServerProfile
import ir.tipstopnetwork.tipvoice.data.SettingsRepository
import ir.tipstopnetwork.tipvoice.data.SpeechEngine
import ir.tipstopnetwork.tipvoice.engine.ModelPacks
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class OnDeviceProfilesRepoTest {
    private val repo get() = SettingsRepository(
        ApplicationProvider.getApplicationContext<Context>()
    ) { it.getSharedPreferences("test_secrets_ondevice", Context.MODE_PRIVATE) }

    @Before fun wipe() = runBlocking { val r = repo; r.getSettings().profiles.forEach { r.deleteProfile(it.id) } }
    @After fun cleanup() = wipe()

    @Test fun existingServerProfileKeepsWorking() = runBlocking {
        val r = repo
        r.saveProfile(ServerProfile(id = "s", name = "Home", baseUrl = "http://stt.example.test", authType = AuthType.NONE), ProfileSecrets())
        val p = r.getSettings().profiles.single()
        assertEquals(SpeechEngine.SERVER, p.engine)
        assertEquals("http://stt.example.test", p.baseUrl)
    }

    @Test fun firstRunCreatesOneEnabledOnDeviceProfilePerPack() = runBlocking {
        val r = repo
        r.addOnDeviceProfiles(ModelPacks.plan(setOf("en", "ru", "fa")))
        val s = r.getSettings()
        assertEquals(2, s.enabledProfiles.size)
        assertTrue(s.profiles.all { it.isOnDevice })
        assertEquals(setOf("en-ru-uk", "en-fa"), s.profiles.map { it.packId }.toSet())
        // Manual routing: only the active profile ever runs, never both.
        assertEquals(s.activeProfile?.id, ir.tipstopnetwork.tipvoice.data.ProfileRouting.plan(s).let { (it as ir.tipstopnetwork.tipvoice.data.RoutingPlan.Locked).profile.id })
    }

    @Test fun choosingAPackKeepsOnlyItsLanguages() = runBlocking {
        val r = repo
        r.saveProfile(ServerProfile(id = "x", name = "x", languages = listOf("en", "fa"), authType = AuthType.NONE), ProfileSecrets())
        r.setProfilePack("x", "en-ru-uk")
        val p = r.getSettings().profiles.single()
        assertEquals(SpeechEngine.ON_DEVICE, p.engine)
        assertEquals("en-ru-uk", p.packId)
        assertEquals(listOf("en"), p.languages)
        r.setProfileEngine("x", SpeechEngine.SERVER)
        assertEquals(SpeechEngine.SERVER, r.getSettings().profiles.single().engine)
    }
}

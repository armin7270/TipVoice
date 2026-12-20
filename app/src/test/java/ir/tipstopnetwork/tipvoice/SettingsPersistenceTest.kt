package ir.tipstopnetwork.tipvoice

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import ir.tipstopnetwork.tipvoice.data.BubbleAppearance
import ir.tipstopnetwork.tipvoice.data.DictationLanguageMode
import ir.tipstopnetwork.tipvoice.data.SettingsRepository
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SettingsPersistenceTest {
    private val repo get() = SettingsRepository(ApplicationProvider.getApplicationContext<Context>())

    @Test
    fun bubbleAppearanceDefaultsWhenNothingStored() = runBlocking {
        assertEquals(BubbleAppearance(), repo.getSettings().bubble)
    }

    @Test
    fun bubbleAppearanceRoundTripsAndIsClamped() = runBlocking {
        val r = repo
        r.setBubbleAppearance(BubbleAppearance(sizePercent = 130, opacityPercent = 55, shrinkWhenIdle = true))
        assertEquals(BubbleAppearance(130, 55, true), r.getSettings().bubble)
        r.setBubbleAppearance(BubbleAppearance(sizePercent = 400, opacityPercent = 1))
        val s = r.getSettings().bubble
        assertEquals(BubbleAppearance.MAX_SIZE, s.sizePercent)
        assertEquals(BubbleAppearance.MIN_OPACITY, s.opacityPercent)
    }

    @Test
    fun sensitiveFieldProtectionDefaultsOnAndPersists() = runBlocking {
        val r = repo
        assertEquals(true, r.getSettings().protectSensitiveFields)
        r.setProtectSensitiveFields(false)
        assertEquals(false, r.getSettings().protectSensitiveFields)
    }

    @Test
    fun historyIsOffByDefault() = runBlocking {
        val r = repo
        assertEquals(false, r.getSettings().historyEnabled)
        r.setHistoryEnabled(true)
        assertEquals(true, r.getSettings().historyEnabled)
    }

    @Test
    fun autoHideBubbleDefaultsOn() = runBlocking {
        assertEquals(true, repo.getSettings().autoHideBubble)
    }

    @Test
    fun dictationModeManualFaAzAndAdaptivePersist() = runBlocking {
        val r = repo
        // Default is manual Persian; Azerbaijani only by explicit switch.
        assertEquals(DictationLanguageMode.PERSIAN, r.getSettings().dictationLanguageMode)
        assertEquals(true, r.getSettings().adaptiveEndpointEnabled)
        r.setDictationLanguage("az")
        var s = r.getSettings()
        assertEquals(DictationLanguageMode.AZERBAIJANI, s.dictationLanguageMode)
        assertEquals(1, s.enabledProfiles.count { it.isOnDevice })
        assertEquals(setOf("az"), s.effectiveLanguages)
        r.setAdaptiveEndpointEnabled(false)
        assertEquals(false, r.getSettings().adaptiveEndpointEnabled)
        r.setDictationLanguageMode(DictationLanguageMode.PERSIAN)
        s = r.getSettings()
        assertEquals(DictationLanguageMode.PERSIAN, s.dictationLanguageMode)
        assertEquals(1, s.enabledProfiles.count { it.isOnDevice })
        assertEquals(setOf("fa"), s.effectiveLanguages)
    }

    @Test
    fun removedAutoModeMigratesToManualPersian() {
        assertEquals(DictationLanguageMode.PERSIAN, DictationLanguageMode.fromStored("auto"))
        val both = ir.tipstopnetwork.tipvoice.data.DictationLanguageSwitch
            .switch(emptyList(), "az").profiles
        val migrated = ir.tipstopnetwork.tipvoice.data.migrateAutoToPersian(both)
        assertEquals("fa", migrated.code)
        assertEquals(
            ir.tipstopnetwork.tipvoice.data.DictationLanguageSwitch.PERSIAN_PROFILE_ID,
            migrated.activeProfileId,
        )
        assertEquals(1, migrated.profiles.count { it.enabled })
        assertEquals(
            setOf("fa"),
            migrated.profiles.single { it.enabled }.languageCodes,
        )
    }

    @Test
    fun autoHideBubbleOffChoicePersists() = runBlocking {
        val r = repo
        assertEquals(true, r.getSettings().autoHideBubble)
        r.setAutoHideBubble(false)
        assertEquals(false, r.getSettings().autoHideBubble)
        // A second read must not remigrate the user's choice back to on.
        assertEquals(false, r.getSettings().autoHideBubble)
    }
}

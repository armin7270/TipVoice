package ir.tipstopnetwork.tipvoice

import ir.tipstopnetwork.tipvoice.data.AutoHideBubblePreference
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AutoHideBubblePreferenceTest {

    @Test
    fun newInstall_defaultsToOn() {
        assertTrue(AutoHideBubblePreference.resolve(stored = null, migrated = false))
        assertTrue(AutoHideBubblePreference.shouldMigrate(null))
        assertTrue(AutoHideBubblePreference.shouldMigrate(false))
    }

    @Test
    fun existingInstallWithOffStored_isFlippedOnUntilMigrated() {
        assertTrue(AutoHideBubblePreference.resolve(stored = false, migrated = false))
        assertTrue(AutoHideBubblePreference.resolve(stored = true, migrated = false))
    }

    @Test
    fun afterMigration_userOffChoiceIsKept() {
        assertFalse(AutoHideBubblePreference.resolve(stored = false, migrated = true))
        assertTrue(AutoHideBubblePreference.resolve(stored = true, migrated = true))
        assertEquals(true, AutoHideBubblePreference.resolve(stored = null, migrated = true))
        assertFalse(AutoHideBubblePreference.shouldMigrate(true))
    }
}

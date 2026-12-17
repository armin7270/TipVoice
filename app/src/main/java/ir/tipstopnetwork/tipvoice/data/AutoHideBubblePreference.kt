package ir.tipstopnetwork.tipvoice.data

import androidx.datastore.core.DataMigration
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey

/**
 * Keyboard-based bubble visibility is the default.
 *
 * Existing installs may already have [KEY_AUTO_HIDE_BUBBLE] stored as false
 * (the previous default). A one-time DataStore migration turns it on; a flag
 * then preserves any later choice to leave the bubble on screen.
 */
object AutoHideBubblePreference {

    val KEY_AUTO_HIDE_BUBBLE = booleanPreferencesKey("auto_hide_bubble")
    val KEY_MIGRATED = booleanPreferencesKey("auto_hide_keyboard_migrated")

    const val DEFAULT = true

    /**
     * @param stored the value in DataStore, or null if the key was never written
     * @param migrated true once the one-time flip-to-on (or a later user choice) has been recorded
     */
    fun resolve(stored: Boolean?, migrated: Boolean): Boolean {
        if (migrated) return stored ?: DEFAULT
        return DEFAULT
    }

    fun shouldMigrate(migrated: Boolean?): Boolean = migrated != true
}

internal object AutoHideKeyboardMigration : DataMigration<Preferences> {
    override suspend fun shouldMigrate(currentData: Preferences): Boolean =
        AutoHideBubblePreference.shouldMigrate(currentData[AutoHideBubblePreference.KEY_MIGRATED])

    override suspend fun migrate(currentData: Preferences): Preferences {
        val prefs = currentData.toMutablePreferences()
        prefs[AutoHideBubblePreference.KEY_AUTO_HIDE_BUBBLE] = AutoHideBubblePreference.DEFAULT
        prefs[AutoHideBubblePreference.KEY_MIGRATED] = true
        return prefs
    }

    override suspend fun cleanUp() = Unit
}

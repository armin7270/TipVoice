// SPDX-License-Identifier: GPL-3.0-or-later
package ir.tipstopnetwork.tipvoice.data

/**
 * Manual routing only (0.1.25): the active profile the user chose handles the
 * dictation. There is no language detection and no multi-profile/dual-pack
 * decode, so Persian and Azerbaijani can never be mixed by a guess.
 */
object ProfileRouting {

    fun plan(settings: AppSettings): RoutingPlan {
        val preferred = settings.enabledProfiles.firstOrNull { it.id == settings.activeProfile?.id }
            ?: settings.enabledProfiles.firstOrNull()
            ?: return RoutingPlan.None
        return RoutingPlan.Locked(preferred)
    }

    /** Short label for the notification, tile and settings banner: the active profile's language. */
    fun badge(settings: AppSettings): String {
        val codes = settings.activeProfile?.takeIf { it.enabled }?.languageCodes.orEmpty()
        return if (codes.isEmpty()) "" else Languages.shortCodes(codes)
    }

    fun notificationTitle(appName: String, settings: AppSettings): String {
        val badge = badge(settings)
        val name = settings.activeProfile?.name.orEmpty()
        return when {
            badge.isNotEmpty() && name.isNotEmpty() -> "$appName · $name · $badge"
            name.isNotEmpty() -> "$appName · $name"
            badge.isNotEmpty() -> "$appName · $badge"
            else -> appName
        }
    }
}

sealed class RoutingPlan {
    data object None : RoutingPlan()
    data class Locked(val profile: ServerProfile) : RoutingPlan()
}

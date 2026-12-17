// SPDX-License-Identifier: GPL-3.0-or-later
package ir.tipstopnetwork.tipvoice.data

/**
 * Whether the bubble (tap or hold) can start recording, and what to do when it cannot.
 *
 * An on-device profile is enough: no server URL is required, even if other enabled profiles are
 * "Own server" (auto-routing). A server profile is usable only when it has a URL. When nothing
 * usable is set up, the user is sent to download a language pack, not to configure a server.
 */
object DictationStart {
    const val ACTION_OPEN_PACKS = "ir.tipstopnetwork.tipvoice.OPEN_PACKS"

    const val DOWNLOAD_A_LANGUAGE = "Download a language pack in TipVoice to dictate on this phone."

    fun canStart(settings: AppSettings): Boolean = usable(settings).isNotEmpty()

    /** Enabled profiles that can transcribe right now: on-device, or own-server with a URL. */
    fun usable(settings: AppSettings): List<ServerProfile> = settings.enabledProfiles.filter { usable(it) }

    fun usable(profile: ServerProfile): Boolean =
        profile.isOnDevice || profile.baseUrl.isNotBlank()

    /** Why the bubble cannot start, or null if it can. Never asks for a server. */
    fun blockedReason(settings: AppSettings): String? = if (canStart(settings)) null else DOWNLOAD_A_LANGUAGE
}

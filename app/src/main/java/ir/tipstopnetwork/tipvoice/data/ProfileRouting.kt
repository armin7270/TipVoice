package ir.tipstopnetwork.tipvoice.data

/**
 * Decides which profile (on-device pack or own server) handles a dictation, based on which profiles are enabled:
 * - one enabled profile: lock to that profile and send its language, if it has exactly one;
 * - two or more enabled: first transcribe with no language hint, then route the result
 *   to the profile whose languages include the detected language.
 */
object ProfileRouting {

    fun plan(settings: AppSettings): RoutingPlan {
        val enabled = settings.enabledProfiles
        val preferred = enabled.firstOrNull { it.id == settings.activeProfile?.id } ?: enabled.firstOrNull()
        return when {
            enabled.isEmpty() -> RoutingPlan.None
            enabled.size == 1 -> RoutingPlan.Locked(enabled.first())
            preferred == null -> RoutingPlan.None
            else -> RoutingPlan.Auto(
                endpoint = endpointProfile(enabled, preferred),
                candidates = enabled,
                preferred = preferred
            )
        }
    }

    /** Shared endpoint when every enabled profile uses the same URL and model; otherwise the preferred profile. */
    fun endpointProfile(enabled: List<ServerProfile>, preferred: ServerProfile): ServerProfile {
        val keys = enabled.map { endpointKey(it) }.distinct()
        return if (keys.size == 1) enabled.first() else preferred
    }

    fun endpointKey(profile: ServerProfile): Pair<String, String> =
        if (profile.isOnDevice) "device" to profile.packId
        else profile.baseUrl.trim().trimEnd('/').lowercase() to profile.sttModel.trim()

    /** True when the enabled profiles do not share one engine, so no single first pass can hear every language. */
    fun mixedEngines(candidates: List<ServerProfile>): Boolean =
        candidates.any { it.isOnDevice } && candidates.map { endpointKey(it) }.distinct().size > 1

    /**
     * Picks the enabled profile whose languages include [detected].
     * A profile with no languages is a catch-all, used only when no specific profile matches.
     * Returns null when nothing matches (caller should run the locked-language fallback).
     */
    fun match(detected: String?, candidates: List<ServerProfile>, preferred: ServerProfile): ServerProfile? {
        val code = Languages.normalizeCode(detected) ?: return null
        val specific = candidates.filter { it.languageCodes.isNotEmpty() && code in it.languageCodes }
        if (specific.isNotEmpty()) {
            return specific.firstOrNull { it.id == preferred.id } ?: specific.first()
        }
        val catchAll = candidates.filter { it.languageCodes.isEmpty() }
        if (catchAll.isEmpty()) return null
        return catchAll.firstOrNull { it.id == preferred.id } ?: catchAll.first()
    }

    /** Short label for the notification, tile and settings banner. */
    fun badge(settings: AppSettings): String {
        val enabled = settings.enabledProfiles
        return when {
            enabled.isEmpty() -> ""
            enabled.size == 1 -> {
                val codes = enabled.first().languageCodes
                if (codes.isEmpty()) "Auto" else Languages.shortCodes(codes)
            }
            else -> "Auto"
        }
    }

    /** e.g. "Auto: English · فارسی" when two or more profiles are enabled. */
    fun autoSummary(settings: AppSettings): String? {
        val enabled = settings.enabledProfiles
        if (enabled.size < 2) return null
        val labels = enabled
            .flatMap { it.languageCodes }
            .distinct()
            .map { Languages.chipLabel(it) }
        return if (labels.isEmpty()) "Auto" else "Auto: ${labels.joinToString(" · ")}"
    }

    fun notificationTitle(appName: String, settings: AppSettings): String {
        val badge = badge(settings)
        val name = settings.activeProfile?.name.orEmpty()
        return when {
            badge.equals("Auto", ignoreCase = true) -> "$appName · Auto"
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
    data class Auto(
        val endpoint: ServerProfile,
        val candidates: List<ServerProfile>,
        val preferred: ServerProfile
    ) : RoutingPlan()
}

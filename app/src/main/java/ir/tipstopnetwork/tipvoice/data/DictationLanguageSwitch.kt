// SPDX-License-Identifier: GPL-3.0-or-later
package ir.tipstopnetwork.tipvoice.data

/**
 * The one-tap dictation-language switch Armin asked for (2026-12-18):
 * Persian (default, en-fa pack) <-> Azerbaijani Turkish (tr-az pack, written
 * in Perso-Arabic script). Pure and testable: given the current profiles it
 * returns the profile list and active id after switching.
 *
 * The two dedicated on-device profiles keep stable ids so switching back and
 * forth never duplicates them. Only the chosen one stays enabled among the
 * pair, so dictation locks to exactly one language/model instead of falling
 * into multi-profile auto-routing. Other profiles the user made are untouched.
 */
object DictationLanguageSwitch {
    const val PERSIAN_PROFILE_ID = "tipvoice-fa-offline"
    const val AZERBAIJANI_PROFILE_ID = "tipvoice-az-offline"
    const val PERSIAN_PACK_ID = "en-fa"
    const val AZERBAIJANI_PACK_ID = "tr-az"

    data class Result(val profiles: List<ServerProfile>, val activeProfileId: String, val code: String)

    fun isSupported(code: String): Boolean = code == "fa" || code == "az"

    /** The dedicated profile for [code], or null when it does not exist yet. */
    fun profileFor(profiles: List<ServerProfile>, code: String): ServerProfile? =
        profiles.firstOrNull { it.id == idFor(code) }
            ?: profiles.firstOrNull {
                it.isOnDevice && it.packId == packFor(code) && it.languageCodes == setOf(code)
            }

    /** Which of fa/az is currently selected, or null when neither dedicated profile is active. */
    fun currentCode(profiles: List<ServerProfile>, activeProfileId: String?): String? {
        val active = profiles.firstOrNull { it.id == activeProfileId && it.enabled }
            ?: profiles.firstOrNull { it.enabled && it.id in setOf(PERSIAN_PROFILE_ID, AZERBAIJANI_PROFILE_ID) }
            ?: return null
        return when (active.id) {
            PERSIAN_PROFILE_ID -> "fa"
            AZERBAIJANI_PROFILE_ID -> "az"
            else -> active.languageCodes.singleOrNull()?.takeIf { isSupported(it) }
        }
    }

    fun switch(profiles: List<ServerProfile>, code: String): Result {
        require(isSupported(code)) { "Unsupported dictation language: $code" }
        val targetId = idFor(code)
        val otherId = idFor(if (code == "fa") "az" else "fa")
        var found = false
        val updated = profiles.map { profile ->
            when {
                profile.id == targetId -> {
                    found = true
                    profile.copy(
                        name = nameFor(code),
                        engine = SpeechEngine.ON_DEVICE,
                        packId = packFor(code),
                        languages = listOf(code),
                        enabled = true,
                    )
                }
                profile.id == otherId -> profile.copy(enabled = false)
                else -> profile
            }
        }.toMutableList()
        if (!found) {
            // Adopt an equivalent profile the user already made instead of duplicating it.
            val adoptIndex = updated.indexOfFirst {
                it.isOnDevice && it.packId == packFor(code) && it.languageCodes == setOf(code)
            }
            if (adoptIndex >= 0) {
                updated[adoptIndex] = updated[adoptIndex].copy(enabled = true)
                return Result(updated, updated[adoptIndex].id, code)
            }
            updated += ServerProfile(
                id = targetId,
                name = nameFor(code),
                authType = AuthType.NONE,
                languages = listOf(code),
                enabled = true,
                engine = SpeechEngine.ON_DEVICE,
                packId = packFor(code),
            )
        }
        return Result(updated, targetId, code)
    }

    /**
     * Automatic fa/az (0.1.15): both dedicated profiles exist and stay enabled; the active one is
     * the [prior] language, whose pack drives the provisional live preview. The final decode runs
     * both packs sequentially (see DictationPipeline), never two live sessions at once.
     */
    fun switchAuto(profiles: List<ServerProfile>, prior: String): Result {
        val safePrior = if (isSupported(prior)) prior else "fa"
        val priorResult = switch(profiles, safePrior)
        val other = if (safePrior == "fa") "az" else "fa"
        // Ensure the other dedicated profile exists too, then re-enable both.
        val otherResult = switch(priorResult.profiles, other)
        val dedicatedIds = setOf(priorResult.activeProfileId, otherResult.activeProfileId)
        val both = otherResult.profiles.map { profile ->
            if (profile.id in dedicatedIds) profile.copy(enabled = true) else profile
        }
        return Result(both, priorResult.activeProfileId, "auto")
    }

    fun idFor(code: String): String = if (code == "az") AZERBAIJANI_PROFILE_ID else PERSIAN_PROFILE_ID
    fun packFor(code: String): String = if (code == "az") AZERBAIJANI_PACK_ID else PERSIAN_PACK_ID
    fun nameFor(code: String): String =
        if (code == "az") "ترکی آذربایجانی آفلاین" else "فارسی آفلاین"
}

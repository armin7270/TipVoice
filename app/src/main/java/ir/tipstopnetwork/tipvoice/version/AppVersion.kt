package ir.tipstopnetwork.tipvoice.version

/**
 * Single place that maps a release tag or a fallback to the Android `versionName` / `versionCode`.
 * Gradle uses the same rules (see `app/build.gradle.kts`) so a `vX.Y.Z` CI tag and the Settings
 * footer cannot drift.
 *
 * `versionCode` is `major * 10000 + minor * 100 + patch`, which stays above the v0.2.0 APK
 * (`versionCode` 1).
 */
data class AppVersion(val name: String, val code: Int) {
    /** Settings footer and other user-visible "TipVoice vX.Y.Z" labels. */
    fun footerPrefix(): String = "TipVoice v$name"

    companion object {
        private val TAG = Regex("""^v(\d+)\.(\d+)\.(\d+)$""")

        fun codeFor(major: Int, minor: Int, patch: Int): Int =
            major * 10_000 + minor * 100 + patch

        /**
         * @param tagName `GITHUB_REF_NAME` or any `vX.Y.Z` tag; ignored when it is not a version tag
         *                (for example a branch name on a pull request build).
         */
        fun resolve(tagName: String?, fallbackName: String, fallbackCode: Int): AppVersion {
            val match = tagName?.let { TAG.matchEntire(it) }
            if (match != null) {
                val (major, minor, patch) = match.destructured
                val name = "$major.$minor.$patch"
                return AppVersion(name, codeFor(major.toInt(), minor.toInt(), patch.toInt()))
            }
            return AppVersion(fallbackName, fallbackCode)
        }
    }
}

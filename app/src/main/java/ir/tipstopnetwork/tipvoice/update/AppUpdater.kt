package ir.tipstopnetwork.tipvoice.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import ir.tipstopnetwork.tipvoice.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/** One published TipVoice release, as described by version.json on the rolling `latest` release. */
data class UpdateInfo(
    val versionName: String,
    val versionCode: Int,
    val apkUrl: String,
    val sha256: String,
    val sizeBytes: Long,
) {
    val isNewer: Boolean get() = versionCode > BuildConfig.VERSION_CODE
}

object AppUpdater {
    const val VERSION_JSON_URL =
        "https://github.com/armin7270/TipVoice/releases/download/latest/version.json"
    const val LATEST_APK_URL =
        "https://github.com/armin7270/TipVoice/releases/download/latest/app-release.apk"

    /** Every app open checks the tiny version.json; this only dedupes repeat opens
     * within a minute (Armin missed an update announcement behind the old 6 h throttle,
     * 0.1.8 log: auto-check skipped reason=throttle). A dismissed update is announced
     * again on the next open; download/install still needs his tap. */
    const val AUTO_CHECK_INTERVAL_MS = 60L * 1000

    private const val PREFS = "update_check"
    private const val KEY_LAST_AUTO_CHECK_MS = "last_auto_check_ms"

    /** Pure throttle decision for the automatic on-open check (unit-tested). */
    fun shouldAutoCheck(lastCheckMs: Long, nowMs: Long): Boolean =
        lastCheckMs <= 0L || nowMs - lastCheckMs >= AUTO_CHECK_INTERVAL_MS

    fun lastAutoCheckMs(context: Context): Long =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getLong(KEY_LAST_AUTO_CHECK_MS, 0L)

    fun recordAutoCheck(context: Context, nowMs: Long) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putLong(KEY_LAST_AUTO_CHECK_MS, nowMs).apply()
    }

    /** Fetches and parses version.json. Throws on network or format errors. */
    suspend fun check(): UpdateInfo = withContext(Dispatchers.IO) {
        val text = fetchText(VERSION_JSON_URL)
        parse(text)
    }

    fun parse(json: String): UpdateInfo {
        val o = JSONObject(json)
        val info = UpdateInfo(
            versionName = o.getString("versionName"),
            versionCode = o.getInt("versionCode"),
            apkUrl = o.optString("apkUrl", LATEST_APK_URL),
            sha256 = o.getString("sha256").lowercase(),
            sizeBytes = o.optLong("sizeBytes", -1L),
        )
        require(info.sha256.matches(Regex("[0-9a-f]{64}"))) { "version.json has no valid sha256" }
        require(info.apkUrl.startsWith("https://github.com/armin7270/TipVoice/")) {
            "version.json apkUrl is not a TipVoice release asset"
        }
        return info
    }

    /**
     * Opens the official release APK in the browser for a user-driven download.
     * Play Protect audit (0.1.26): TipVoice no longer downloads an APK itself and
     * hands it to the installer — that download-and-install pattern is exactly what
     * Play Protect flags as dropper-like in sideloaded apps. The update check and
     * announcement stay; the download/install steps are the user's, in the browser
     * and system installer. parse() already pinned apkUrl to the official repo.
     */
    fun openDownload(context: Context, info: UpdateInfo) {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(info.apkUrl)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }

    private fun fetchText(url: String): String {
        val conn = open(url)
        try {
            check(conn.responseCode in 200..299) { "HTTP ${conn.responseCode}" }
            return conn.inputStream.bufferedReader().use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }

    private fun open(url: String): HttpURLConnection =
        (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 60_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "TipVoice/${BuildConfig.VERSION_NAME}")
        }
}

package ir.tipstopnetwork.tipvoice.update

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import ir.tipstopnetwork.tipvoice.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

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
     * Downloads the APK to cache, verifying size (when published) and SHA-256 before
     * handing it to the system installer. A mismatch deletes the file and throws:
     * an unverified APK is never installed.
     */
    suspend fun downloadAndInstall(context: Context, info: UpdateInfo, onProgress: (Int) -> Unit) {
        val file = withContext(Dispatchers.IO) {
            val dir = File(context.cacheDir, "updates").apply { mkdirs() }
            val target = File(dir, "TipVoice-${info.versionName}.apk")
            val tmp = File(dir, "TipVoice-${info.versionName}.apk.part")
            download(info.apkUrl, tmp, info.sizeBytes, onProgress)
            if (info.sizeBytes > 0 && tmp.length() != info.sizeBytes) {
                tmp.delete()
                throw IllegalStateException("Downloaded size ${tmp.length()} != published ${info.sizeBytes}")
            }
            val digest = sha256(tmp)
            if (digest != info.sha256) {
                tmp.delete()
                throw IllegalStateException("SHA-256 mismatch; update discarded")
            }
            if (target.exists()) target.delete()
            check(tmp.renameTo(target)) { "Could not finalize update file" }
            target
        }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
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

    private fun download(url: String, target: File, expectedBytes: Long, onProgress: (Int) -> Unit) {
        val conn = open(url)
        try {
            check(conn.responseCode in 200..299) { "HTTP ${conn.responseCode}" }
            val total = if (expectedBytes > 0) expectedBytes else conn.contentLengthLong
            var done = 0L
            conn.inputStream.use { input ->
                target.outputStream().use { output ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        output.write(buf, 0, n)
                        done += n
                        if (total > 0) onProgress(((done * 100) / total).toInt().coerceIn(0, 100))
                    }
                }
            }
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

    fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                digest.update(buf, 0, n)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}

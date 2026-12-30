// SPDX-License-Identifier: GPL-3.0-or-later
package ir.tipstopnetwork.tipvoice.engine

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.zip.GZIPInputStream

sealed class PackStatus {
    data object NotInstalled : PackStatus()
    data class Downloading(
        val doneBytes: Long,
        val totalBytes: Long,
        val sourceId: String = "",
        val sourceLabelFa: String = "",
        val sourceLabelEn: String = "",
        val bytesPerSecond: Long = 0,
    ) : PackStatus() {
        val fraction: Float get() = if (totalBytes <= 0) 0f else (doneBytes.toFloat() / totalBytes).coerceIn(0f, 1f)
    }
    /** Cancelled/interrupted with a partial file kept: downloading again resumes from it. */
    data class Paused(val doneBytes: Long, val totalBytes: Long) : PackStatus() {
        val fraction: Float get() = if (totalBytes <= 0) 0f else (doneBytes.toFloat() / totalBytes).coerceIn(0f, 1f)
    }
    data object Installed : PackStatus()
    data class Failed(val message: String) : PackStatus()
}

/** Raised when a download does not match its pinned SHA-256. */
class ChecksumMismatchException(val expected: String, val actual: String) :
    IOException("Checksum mismatch: expected $expected, got $actual")

/** Internal: a source is too slow; try the next one, resuming from the partial file. */
private class SlowSourceException : IOException("Source too slow")

/**
 * Downloads, verifies and stores tinyasr packs in app-private storage ([dir], e.g. filesDir/asr-packs).
 * A pack is downloaded only when the user asks. Files with a mirror download from Google Drive
 * first and fall back to GitHub (raw.githubusercontent.com is very slow on some networks, e.g.
 * Iran): a failed, stalled or very slow source is abandoned and the download resumes from the
 * partial file on the next source, with automatic retries. The .gz is checked against its pinned
 * SHA-256 before it is unpacked; a partial file is kept for resume but never activated, and a
 * checksum mismatch deletes it.
 */
class PackStore(
    private val dir: File,
    private val client: OkHttpClient = defaultClient(),
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
    private val catalog: List<ModelPack> = ModelPacks.all,
    private val vad: VadModel = ModelPacks.vad,
    private val lid: LidModel = ModelPacks.lid,
    /** Where a model file can be downloaded from, fastest first. Tests point this at local servers. */
    private val sourcesFor: (String) -> List<DownloadSource> = ModelPacks::sourcesFor,
    /** A source slower than this (bytes/second, sustained) is abandoned for the next one. */
    private val slowBytesPerSecond: Long = SLOW_BYTES_PER_SECOND,
    /** How long a source gets to prove its speed before the slow check applies. */
    private val slowGraceMs: Long = SLOW_GRACE_MS,
) {
    private val _status = MutableStateFlow(catalog.associate { it.id to initialStatus(it) })
    val status: StateFlow<Map<String, PackStatus>> = _status.asStateFlow()
    private val jobs = ConcurrentHashMap<String, Job>()

    fun packFile(pack: ModelPack) = File(dir, "${pack.id}.tzf")
    val vadFile: File get() = File(dir, "silero_vad.onnx")
    /** The tinylid language-identification model (0.1.38), next to the packs. */
    val lidFile: File get() = File(dir, "tinylid.bin")
    private fun marker(name: String) = File(dir, "$name.sha256")
    private fun partFile(target: File) = File(dir, "${target.name}.gz.part")

    fun isInstalled(pack: ModelPack): Boolean = installed(packFile(pack), pack.sha256) && vadInstalled()
    private fun vadInstalled() = installed(vadFile, vad.sha256)

    /** True when tinylid and the VAD it hears speech through are both downloaded. */
    fun lidInstalled(): Boolean = installed(lidFile, lid.sha256) && vadInstalled()

    private val _lidStatus = MutableStateFlow(
        if (lidInstalled()) PackStatus.Installed else PackStatus.NotInstalled
    )
    val lidStatus: StateFlow<PackStatus> = _lidStatus.asStateFlow()
    private var lidJob: Job? = null

    /**
     * Downloads tinylid (and the VAD if missing) for automatic fa/az detection.
     * Called only when the user turns that toggle on; progress lands in [lidStatus].
     */
    fun downloadLid(): Job? {
        if (lidInstalled()) { _lidStatus.value = PackStatus.Installed; return null }
        lidJob?.takeIf { it.isActive }?.let { return it }
        val job = scope.launch {
            try {
                installLid()
                _lidStatus.value = PackStatus.Installed
            } catch (e: CancellationException) {
                _lidStatus.value = PackStatus.NotInstalled
                throw e
            } catch (e: ChecksumMismatchException) {
                _lidStatus.value = PackStatus.Failed("The download was corrupted (checksum mismatch). Try again.")
            } catch (e: Exception) {
                _lidStatus.value = PackStatus.Failed(e.message ?: "Download failed.")
            } finally {
                lidJob = null
            }
        }
        lidJob = job
        return job
    }

    /** Downloads and installs tinylid synchronously (suspends). Visible for tests. */
    suspend fun installLid() = withContext(Dispatchers.IO) {
        dir.mkdirs()
        val total = lid.downloadBytes + if (vadInstalled()) 0 else vad.downloadBytes
        var base = 0L
        _lidStatus.value = PackStatus.Downloading(0, total)
        if (!vadInstalled()) {
            fetch(VAD_FILE, vad.sha256, vad.downloadBytes, vadFile) { done, source, speed ->
                _lidStatus.value = PackStatus.Downloading(done, total, source.id, source.labelFa, source.labelEn, speed)
            }
            base = vad.downloadBytes
        }
        fetch(LID_FILE, lid.sha256, lid.downloadBytes, lidFile) { done, source, speed ->
            _lidStatus.value = PackStatus.Downloading(base + done, total, source.id, source.labelFa, source.labelEn, speed)
        }
    }
    private fun installed(file: File, sha: String) =
        file.isFile && marker(file.name).let { it.isFile && it.readText().trim() == sha }

    private fun initialStatus(pack: ModelPack): PackStatus {
        if (isInstalled(pack)) return PackStatus.Installed
        val partial = partialBytes(pack)
        return if (partial > 0) PackStatus.Paused(partial, totalBytes(pack)) else PackStatus.NotInstalled
    }

    private fun totalBytes(pack: ModelPack) = pack.downloadBytes + if (vadInstalled()) 0 else vad.downloadBytes

    /** Bytes already on disk for this pack (VAD partial + pack partial), kept for resume. */
    private fun partialBytes(pack: ModelPack): Long {
        val vadPart = if (vadInstalled()) 0 else partFile(vadFile).let { if (it.isFile) it.length() else 0 }
        val packPart = partFile(packFile(pack)).let { if (it.isFile) it.length() else 0 }
        return vadPart + packPart
    }

    private fun pausedOrNotInstalled(pack: ModelPack): PackStatus {
        val partial = partialBytes(pack)
        return if (partial > 0) PackStatus.Paused(partial, totalBytes(pack)) else PackStatus.NotInstalled
    }

    fun statusOf(id: String): PackStatus = _status.value[id] ?: PackStatus.NotInstalled

    /** Bytes the installed packs (and the VAD) use on the phone. */
    fun usedBytes(): Long = dir.listFiles()?.sumOf { it.length() } ?: 0L

    /** Starts downloading [pack] (and the VAD if missing). Does nothing if it is installed or already running. */
    fun download(pack: ModelPack): Job? {
        if (isInstalled(pack)) { set(pack.id, PackStatus.Installed); return null }
        jobs[pack.id]?.takeIf { it.isActive }?.let { return it }
        val job = scope.launch {
            try {
                install(pack)
                set(pack.id, PackStatus.Installed)
            } catch (e: CancellationException) {
                set(pack.id, pausedOrNotInstalled(pack))
                throw e
            } catch (e: ChecksumMismatchException) {
                set(pack.id, PackStatus.Failed("The download was corrupted (checksum mismatch). Try again."))
            } catch (e: Exception) {
                val paused = pausedOrNotInstalled(pack)
                set(pack.id, if (paused is PackStatus.Paused) paused else PackStatus.Failed(e.message ?: "Download failed."))
            } finally {
                jobs.remove(pack.id)
            }
        }
        jobs[pack.id] = job
        return job
    }

    /** Cancels the running download; the partial file stays so the next download resumes. */
    fun cancel(pack: ModelPack) {
        jobs.remove(pack.id)?.cancel()
        set(pack.id, pausedOrNotInstalled(pack))
    }

    /** Deletes an installed pack. The VAD goes too once no pack is left. */
    fun delete(pack: ModelPack) {
        jobs.remove(pack.id)?.cancel()
        packFile(pack).delete()
        marker(packFile(pack).name).delete()
        partFile(packFile(pack)).delete()
        if (catalog.none { isInstalled(it) } && !installed(lidFile, lid.sha256)) {
            vadFile.delete()
            marker(vadFile.name).delete()
            partFile(vadFile).delete()
        }
        set(pack.id, PackStatus.NotInstalled)
    }

    /** Downloads and installs synchronously (suspends). Visible for tests. */
    suspend fun install(pack: ModelPack) = withContext(Dispatchers.IO) {
        dir.mkdirs()
        val total = totalBytes(pack)
        var base = 0L
        set(pack.id, PackStatus.Downloading(partialBytes(pack).coerceAtMost(total), total))
        if (!vadInstalled()) {
            fetch(VAD_FILE, vad.sha256, vad.downloadBytes, vadFile) { done, source, speed ->
                set(pack.id, PackStatus.Downloading(done, total, source.id, source.labelFa, source.labelEn, speed))
            }
            base = vad.downloadBytes
        }
        fetch("${pack.id}.tzf.gz", pack.sha256, pack.downloadBytes, packFile(pack)) { done, source, speed ->
            set(pack.id, PackStatus.Downloading(base + done, total, source.id, source.labelFa, source.labelEn, speed))
        }
    }

    /**
     * Downloads [file] from its sources into the partial file, resuming what is already there,
     * switching source when one fails, stalls or is too slow, retrying whole rounds with backoff.
     * Only a complete file whose SHA-256 matches is unpacked onto [target].
     */
    private suspend fun fetch(
        file: String,
        sha256: String,
        expectedBytes: Long,
        target: File,
        progress: (done: Long, source: DownloadSource, bytesPerSecond: Long) -> Unit,
    ) {
        val part = partFile(target)
        val unpacked = File(dir, "${target.name}.tmp")
        val sources = sourcesFor(file)
        require(sources.isNotEmpty()) { "No download source for $file" }
        try {
            if (part.isFile && part.length() > expectedBytes) part.delete()
            var corruptRetries = 0
            var orderedSources = sources
            while (true) {
            var lastError: Exception? = null
            var round = 0
            while (part.length() < expectedBytes) {
                round++
                var progressed = false
                for (source in orderedSources) {
                    currentCoroutineContext().ensureActive()
                    if (part.length() >= expectedBytes) break
                    val before = if (part.isFile) part.length() else 0L
                    try {
                        downloadFrom(source, part, expectedBytes, progress)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        lastError = e
                    }
                    if ((if (part.isFile) part.length() else 0L) > before) progressed = true
                }
                if (part.length() >= expectedBytes) break
                if (round >= MAX_ROUNDS) throw lastError ?: IOException("Download failed.")
                if (!progressed) delay(RETRY_BACKOFF_MS * round)
            }
            currentCoroutineContext().ensureActive()
            val actual = sha256Hex(part)
            if (!actual.equals(sha256, ignoreCase = true)) {
                part.delete()
                // One corrupt copy must not doom the pack: fetch it once more from the sources.
                if (sources.size > 1 && corruptRetries++ < 1) {
                    orderedSources = orderedSources.drop(1) + orderedSources.first()
                    continue
                }
                throw ChecksumMismatchException(sha256, actual)
            }
            break
            }
            GZIPInputStream(part.inputStream().buffered()).use { input ->
                unpacked.outputStream().use { out ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                    }
                }
            }
            if (target.exists()) target.delete()
            if (!unpacked.renameTo(target)) throw IOException("Could not store the pack")
            marker(target.name).writeText(sha256)
            part.delete()
        } finally {
            unpacked.delete()
        }
    }

    /** One attempt against one source, resuming from the partial file with a Range request. */
    private suspend fun downloadFrom(
        source: DownloadSource,
        part: File,
        expectedBytes: Long,
        progress: (done: Long, source: DownloadSource, bytesPerSecond: Long) -> Unit,
    ) {
        var offset = if (part.isFile) part.length() else 0L
        val request = Request.Builder().url(source.url)
            .apply { if (offset > 0) header("Range", "bytes=$offset-") }
            .build()
        client.newCall(request).execute().use { response ->
            if (response.code == 416 && offset >= expectedBytes) return
            if (!response.isSuccessful) throw IOException("Download failed: HTTP ${response.code} (${source.id})")
            val body = response.body ?: throw IOException("Download failed: empty response (${source.id})")
            // A server that ignores Range sends the whole file: start over from its first byte.
            val append = offset > 0 && response.code == 206
            if (!append) offset = 0
            val startedAt = System.nanoTime()
            var windowStart = startedAt
            var windowBytes = 0L
            var speed = 0L
            var done = offset
            progress(done, source, 0)
            FileOutputStream(part, append).use { out ->
                val input = body.byteStream()
                val buf = ByteArray(64 * 1024)
                var lastReport = done
                while (done < expectedBytes) {
                    currentCoroutineContext().ensureActive()
                    val n = input.read(buf, 0, minOf(buf.size.toLong(), expectedBytes - done).toInt())
                    if (n < 0) break
                    out.write(buf, 0, n)
                    done += n
                    windowBytes += n
                    val now = System.nanoTime()
                    val windowMs = (now - windowStart) / 1_000_000
                    if (windowMs >= SPEED_WINDOW_MS) {
                        speed = windowBytes * 1000 / windowMs
                        windowStart = now
                        windowBytes = 0
                        val elapsedMs = (now - startedAt) / 1_000_000
                        if (elapsedMs >= slowGraceMs && speed in 1 until slowBytesPerSecond) {
                            out.flush()
                            throw SlowSourceException()
                        }
                    }
                    if (done - lastReport >= 256 * 1024) {
                        progress(done, source, speed)
                        lastReport = done
                    }
                }
                out.flush()
            }
            progress(done, source, speed)
            if (done < expectedBytes) throw IOException("Download interrupted at $done of $expectedBytes bytes (${source.id})")
        }
    }

    private fun set(id: String, status: PackStatus) = _status.update { it + (id to status) }

    companion object {
        const val VAD_FILE = "silero_vad.onnx.gz"
        const val LID_FILE = "tinylid.bin.gz"
        /** Below this sustained speed a source is abandoned for the next one (~48 KiB/s). */
        const val SLOW_BYTES_PER_SECOND = 48L * 1024
        const val SLOW_GRACE_MS = 8_000L
        private const val SPEED_WINDOW_MS = 1_000L
        private const val MAX_ROUNDS = 4
        private const val RETRY_BACKOFF_MS = 1_500L

        fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .build()

        /** Copies [input] to [out] and returns the SHA-256 of what was copied, as lowercase hex. */
        suspend fun copyHashing(input: InputStream, out: java.io.OutputStream, progress: (Long) -> Unit = {}): String {
            val digest = MessageDigest.getInstance("SHA-256")
            val buf = ByteArray(64 * 1024)
            var total = 0L
            var lastReport = 0L
            while (true) {
                currentCoroutineContext().ensureActive()
                val n = input.read(buf)
                if (n < 0) break
                digest.update(buf, 0, n)
                out.write(buf, 0, n)
                total += n
                if (total - lastReport >= 256 * 1024) { progress(total); lastReport = total }
            }
            progress(total)
            return digest.digest().joinToString("") { "%02x".format(it) }
        }

        fun sha256Hex(bytes: ByteArray): String =
            MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

        fun sha256Hex(file: File): String {
            val digest = MessageDigest.getInstance("SHA-256")
            file.inputStream().buffered().use { input ->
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
}

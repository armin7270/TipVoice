// SPDX-License-Identifier: GPL-3.0-or-later
package ir.tipstopnetwork.tipvoice.files

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.Json
import java.io.File
import java.util.UUID

/**
 * Keeps file jobs in [dir]: `<id>.json` for the job and `<id>.pcm` for the decoded 16 kHz audio.
 * Every change is written straight away (temp file and rename), so a killed process loses at most the piece
 * that was being transcribed.
 */
class FileJobStore(private val dir: File, private val clock: () -> Long = System::currentTimeMillis) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val lock = Any()
    private val _jobs = MutableStateFlow<List<FileJob>>(emptyList())
    val jobs: StateFlow<List<FileJob>> = _jobs.asStateFlow()

    init {
        dir.mkdirs()
        val loaded = dir.listFiles { f -> f.name.endsWith(".json") }.orEmpty().mapNotNull { f ->
            runCatching { json.decodeFromString(FileJob.serializer(), f.readText()) }.getOrNull()
        }
        // Anything mid-run when the process died is now interrupted; queued jobs stay queued.
        val fixed = loaded.map { job ->
            if (job.status.isActive && job.status != JobStatus.QUEUED) job.copy(status = JobStatus.INTERRUPTED).also(::write) else job
        }
        _jobs.value = fixed.sortedByDescending { it.createdAt }
    }

    fun get(id: String): FileJob? = _jobs.value.firstOrNull { it.id == id }

    fun pcmFile(id: String) = File(dir, "$id.pcm")

    /** Copies of shared files, whose read grant ends with the sharing activity; see [SourceStaging]. */
    val sourcesDir = File(dir, "sources")

    /** Removes the staged copy of [job]'s source, if it has one. */
    fun releaseSource(job: FileJob) = SourceStaging.release(sourcesDir, job.sourceUri)

    fun create(
        sourceName: String, sourceUri: String, profileId: String, profileName: String, onDevice: Boolean,
        language: String?, guardLanguages: Collection<String>, cleanup: Boolean, title: String = defaultTitle(sourceName)
    ): FileJob {
        val now = clock()
        val job = FileJob(
            id = UUID.randomUUID().toString(), title = title, sourceName = sourceName, sourceUri = sourceUri,
            createdAt = now, profileId = profileId, profileName = profileName, onDevice = onDevice,
            language = language, guardLanguages = guardLanguages.toList(), cleanup = cleanup,
        )
        synchronized(lock) {
            write(job)
            _jobs.value = (listOf(job) + _jobs.value).sortedByDescending { it.createdAt }
        }
        return job
    }

    /** Applies [change] to the job and saves it. Returns the new job, or null if it was deleted. */
    fun update(id: String, change: (FileJob) -> FileJob): FileJob? = synchronized(lock) {
        val current = get(id) ?: return null
        val next = change(current).copy(updatedAt = clock())
        write(next)
        _jobs.value = _jobs.value.map { if (it.id == id) next else it }
        next
    }

    fun rename(id: String, title: String) = update(id) { it.copy(title = title.trim().ifEmpty { it.title }) }

    fun setSegmentText(id: String, index: Int, text: String) = update(id) { job ->
        job.copy(segments = job.segments.mapIndexed { i, s -> if (i == index) s.copy(text = text) else s })
    }

    fun delete(id: String) = synchronized(lock) {
        get(id)?.let(::releaseSource)
        File(dir, "$id.json").delete()
        pcmFile(id).delete()
        _jobs.value = _jobs.value.filterNot { it.id == id }
    }

    private fun write(job: FileJob) {
        val f = File(dir, "${job.id}.json")
        val tmp = File(dir, "${job.id}.json.tmp")
        tmp.writeText(json.encodeToString(FileJob.serializer(), job))
        if (!tmp.renameTo(f)) { f.delete(); tmp.renameTo(f) }
    }

    companion object {
        fun defaultTitle(sourceName: String) = sourceName.substringBeforeLast('.').ifBlank { sourceName }.ifBlank { "Recording" }
    }
}

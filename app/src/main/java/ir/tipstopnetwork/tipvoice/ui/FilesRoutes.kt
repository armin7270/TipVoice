// SPDX-License-Identifier: GPL-3.0-or-later
package ir.tipstopnetwork.tipvoice.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import ir.tipstopnetwork.tipvoice.TipVoiceApp
import ir.tipstopnetwork.tipvoice.data.AppSettings
import ir.tipstopnetwork.tipvoice.files.ExportFormat
import ir.tipstopnetwork.tipvoice.files.FileJob
import ir.tipstopnetwork.tipvoice.files.FileTranscriptionService
import ir.tipstopnetwork.tipvoice.files.JobStatus
import ir.tipstopnetwork.tipvoice.files.MdTimestamps
import ir.tipstopnetwork.tipvoice.files.TranscriptDoc
import ir.tipstopnetwork.tipvoice.files.TranscriptExport
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** SAF "create document" with the MIME type chosen at launch time. */
private class CreateDocumentWithType : ActivityResultContracts.CreateDocument("*/*") {
    var mime: String = "*/*"
    override fun createIntent(context: Context, input: String): Intent = super.createIntent(context, input).setType(mime)
}

fun displayName(context: Context, uri: Uri): String =
    runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    }.getOrNull() ?: uri.lastPathSegment?.substringAfterLast('/') ?: t("فایل ضبط‌شده", "Recording")

/**
 * The URI a job reads its audio from. A file from the system picker keeps its persistable grant and is read in
 * place; a shared file's grant ends with the sharing activity, so it is copied into app storage first.
 */
private fun stagedSource(context: Context, dir: java.io.File, uri: Uri, name: String): String {
    val persisted = context.contentResolver.persistedUriPermissions.any { it.uri == uri && it.isReadPermission }
    if (persisted || uri.scheme == "file") return uri.toString()
    return try {
        val input = context.contentResolver.openInputStream(uri) ?: return uri.toString()
        input.use { ir.tipstopnetwork.tipvoice.files.SourceStaging.stage(dir, it, name.substringAfterLast('.', "")) }
    } catch (e: java.io.IOException) {
        uri.toString() // the job will report the problem when it runs
    } catch (e: SecurityException) {
        uri.toString()
    }
}

/** Files tab with its picker and new-job dialog. [incoming] are files shared to TipVoice. */
@Composable
fun FilesTabRoute(
    settings: AppSettings,
    incoming: List<Uri>?,
    onIncomingConsumed: () -> Unit,
    onOpenJob: (String) -> Unit,
) {
    val context = LocalContext.current
    val app = context.applicationContext as TipVoiceApp
    val store = app.fileJobStore
    val jobs by store.jobs.collectAsStateWithLifecycle()
    // Branch 7 is offline file transcription on this phone; a server profile is a later, separate choice.
    // The dedicated Persian/Azerbaijani profiles stay selectable here even when the other
    // language is the active dictation language, so files get the same language choice.
    val profiles = (settings.enabledProfiles.filter { it.isOnDevice } +
        settings.profiles.filter {
            it.id == ir.tipstopnetwork.tipvoice.data.DictationLanguageSwitch.PERSIAN_PROFILE_ID ||
                it.id == ir.tipstopnetwork.tipvoice.data.DictationLanguageSwitch.AZERBAIJANI_PROFILE_ID
        }).distinctBy { it.id }
    var uris by remember { mutableStateOf<List<Uri>>(emptyList()) }
    var draft by remember { mutableStateOf<NewJobDraft?>(null) }
    val scope = rememberCoroutineScope()

    fun offer(list: List<Uri>) {
        if (list.isEmpty()) return
        uris = list
        val active = settings.activeProfile?.takeIf { it.enabled && it.isOnDevice } ?: profiles.firstOrNull()
        val choices = active?.let { jobLanguageChoices(it) }.orEmpty()
        val language = choices.singleOrNull() ?: if ("fa" in choices) "fa" else null
        draft = NewJobDraft(fileNames = list.map { displayName(context, it) }, profileId = active?.id, language = language, cleanup = false)
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { picked ->
        picked.forEach { uri -> runCatching { context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) } }
        offer(picked)
    }
    // Jobs queued before the app was stopped start again when the tab opens.
    LaunchedEffect(Unit) {
        if (store.jobs.value.any { it.status == JobStatus.QUEUED }) FileTranscriptionService.start(context)
    }
    LaunchedEffect(incoming) {
        if (!incoming.isNullOrEmpty()) { offer(incoming); onIncomingConsumed() }
    }

    FilesScreen(
        jobs = jobs,
        profiles = profiles,
        draft = draft,
        onAdd = { picker.launch(arrayOf("audio/*", "application/ogg")) },
        onOpen = { onOpenJob(it.id) },
        onDraftChange = { draft = it },
        onDraftDismiss = { draft = null },
        onDraftConfirm = {
            val d = draft ?: return@FilesScreen
            val profile = profiles.firstOrNull { it.id == d.profileId } ?: return@FilesScreen
            val sources = uris
            scope.launch {
                val created = withContext(Dispatchers.IO) {
                    sources.mapIndexed { i, uri ->
                        val name = d.fileNames.getOrElse(i) { t("فایل ضبط‌شده", "Recording") }
                        store.create(
                            sourceName = name,
                            sourceUri = stagedSource(context, store.sourcesDir, uri, name),
                            profileId = profile.id,
                            profileName = profile.name,
                            onDevice = profile.isOnDevice,
                            language = d.language,
                            guardLanguages = d.language?.let { setOf(it) } ?: profile.languageCodes.ifEmpty { settings.effectiveLanguages },
                            cleanup = false, // offline branch: no cleanup model, nothing leaves the phone
                        )
                    }
                }
                FileTranscriptionService.start(context)
                created.singleOrNull()?.let { onOpenJob(it.id) }
            }
            draft = null
        },
    )
}

/** One job's screen with copy, share, export, rename and delete wired up. */
@Composable
fun FileJobRoute(jobId: String, onBack: () -> Unit) {
    val context = LocalContext.current
    val app = context.applicationContext as TipVoiceApp
    val store = app.fileJobStore
    val jobs by store.jobs.collectAsStateWithLifecycle()
    val job = jobs.firstOrNull { it.id == jobId }
    var timestamps by rememberSaveable { mutableStateOf(true) }
    var editing by rememberSaveable { mutableStateOf(false) }
    var pendingExport by remember { mutableStateOf<Pair<ExportFormat, MdTimestamps>?>(null) }
    val scope = rememberCoroutineScope()
    val contract = remember { CreateDocumentWithType() }
    val exporter = rememberLauncherForActivityResult(contract) { uri ->
        val (format, md) = pendingExport ?: return@rememberLauncherForActivityResult
        val current = store.get(jobId) ?: return@rememberLauncherForActivityResult
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    val bytes = exportBytes(current, format, md, timestamps)
                    context.contentResolver.openOutputStream(uri, "wt")?.use { it.write(bytes) } ?: error("no stream")
                }.isSuccess
            }
            Toast.makeText(context, if (ok) t("ذخیره شد", "Saved") else t("ذخیرهٔ فایل ممکن نشد", "Could not save the file"), Toast.LENGTH_SHORT).show()
        }
    }

    if (job == null) {
        LaunchedEffect(Unit) { onBack() }
        return
    }
    FileJobScreen(
        job = job,
        timestamps = timestamps,
        editing = editing,
        onTimestampsChange = { timestamps = it },
        onEditingChange = { editing = it },
        onSegmentTextChange = { i, t -> store.setSegmentText(jobId, i, t) },
        onCopy = {
            val text = TranscriptExport.plainText(TranscriptDoc.of(job), timestamps)
            context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText(job.title, text))
            Toast.makeText(context, t("کپی شد", "Copied"), Toast.LENGTH_SHORT).show()
        },
        onShare = {
            val text = TranscriptExport.plainText(TranscriptDoc.of(job), timestamps)
            if (text.length > 200_000) {
                Toast.makeText(context, t("برای اشتراک‌گذاری به‌صورت متن خیلی طولانی است. به‌جایش به‌صورت فایل خروجی بگیر.", "Too long to share as text. Export it as a file instead."), Toast.LENGTH_LONG).show()
            } else {
                val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_SUBJECT, job.title).putExtra(Intent.EXTRA_TEXT, text)
                context.startActivity(Intent.createChooser(send, t("اشتراک‌گذاری رونویسی", "Share transcript")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
        },
        onExport = { format, md ->
            pendingExport = format to md
            contract.mime = format.mime
            exporter.launch(safeFileName(job.title) + "." + format.extension)
        },
        onRename = { store.rename(jobId, it) },
        onDelete = {
            if (job.status.isActive) FileTranscriptionService.cancel(context, jobId)
            store.delete(jobId)
            onBack()
        },
        onCancel = {
            if (job.status == JobStatus.QUEUED) store.update(jobId) { it.copy(status = JobStatus.CANCELLED) }
            else FileTranscriptionService.cancel(context, jobId)
        },
        onResume = {
            store.update(jobId) { it.copy(status = JobStatus.QUEUED, error = null) }
            FileTranscriptionService.start(context)
        },
        onBack = onBack,
    )
}

fun exportBytes(job: FileJob, format: ExportFormat, md: MdTimestamps, timestamps: Boolean): ByteArray {
    val doc = TranscriptDoc.of(job)
    return when (format) {
        ExportFormat.TXT -> TranscriptExport.txt(doc, timestamps).toByteArray(Charsets.UTF_8)
        ExportFormat.MARKDOWN -> TranscriptExport.markdown(doc, timestamps, md).toByteArray(Charsets.UTF_8)
        ExportFormat.DOCX -> TranscriptExport.docx(doc, timestamps)
    }
}

fun safeFileName(title: String): String = title.replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), "_").trim().take(80).ifBlank { t("رونویسی", "Transcript") }

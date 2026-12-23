// SPDX-License-Identifier: GPL-3.0-or-later
package ir.tipstopnetwork.tipvoice.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AudioFile
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import ir.tipstopnetwork.tipvoice.data.Languages
import ir.tipstopnetwork.tipvoice.data.ServerProfile
import ir.tipstopnetwork.tipvoice.engine.ModelPacks
import ir.tipstopnetwork.tipvoice.files.FileJob
import ir.tipstopnetwork.tipvoice.files.JobStatus
import ir.tipstopnetwork.tipvoice.files.TranscriptExport
import ir.tipstopnetwork.tipvoice.ui.components.Button
import ir.tipstopnetwork.tipvoice.ui.components.Card
import ir.tipstopnetwork.tipvoice.ui.components.CompactDialog
import ir.tipstopnetwork.tipvoice.ui.components.EmptyState
import ir.tipstopnetwork.tipvoice.ui.components.FilterChip
import ir.tipstopnetwork.tipvoice.ui.components.GlassScreen
import ir.tipstopnetwork.tipvoice.ui.components.chromeGlass
import ir.tipstopnetwork.tipvoice.ui.components.pressable
import ir.tipstopnetwork.tipvoice.ui.theme.Hd
import java.text.DateFormat
import java.util.Date

/** The two top-level tabs. */
enum class HomeTab { DICTATION, FILES }

/** Bottom tab bar under the home screens. */
@Composable
fun HomeTabsBar(tab: HomeTab, onTab: (HomeTab) -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier.fillMaxWidth()
            .chromeGlass(androidx.compose.ui.graphics.RectangleShape, elevation = 6.dp)
            .windowInsetsPadding(WindowInsets.navigationBars)
            .height(64.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TabItem(t("دیکته", "Dictation"), Icons.Default.Mic, tab == HomeTab.DICTATION, Modifier.weight(1f)) { onTab(HomeTab.DICTATION) }
        TabItem(t("فایل‌ها", "Files"), Icons.Default.AudioFile, tab == HomeTab.FILES, Modifier.weight(1f)) { onTab(HomeTab.FILES) }
    }
}

@Composable
private fun TabItem(label: String, icon: ImageVector, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val interaction = androidx.compose.runtime.remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    Column(
        modifier.fillMaxSize().pressable(interaction).clickable(interaction, null, onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        val tint = if (selected) Hd.colors.primary else Hd.colors.textSecondary
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(24.dp))
        Text(label, style = MaterialTheme.typography.labelMedium, color = tint)
    }
}

/** What the "new transcription" dialog is set to. */
data class NewJobDraft(
    val fileNames: List<String>,
    val profileId: String?,
    val language: String? = null,
    val cleanup: Boolean = false,
)

/** Files tab: transcribe recordings (meetings, lectures, voice notes) and keep the results. Stateless. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FilesScreen(
    jobs: List<FileJob>,
    profiles: List<ServerProfile>,
    draft: NewJobDraft?,
    onAdd: () -> Unit,
    onOpen: (FileJob) -> Unit,
    onDraftChange: (NewJobDraft) -> Unit,
    onDraftConfirm: () -> Unit,
    onDraftDismiss: () -> Unit,
    onBack: (() -> Unit)? = null,
) {
    Box(Modifier.fillMaxSize()) {
        GlassScreen(title = t("فایل‌ها", "Files"), onBack = onBack) {
            Text(
                t("ویس، جلسه یا سخنرانی آماده را همین‌جا روی گوشی و آفلاین به متن تبدیل کن؛ چیزی آپلود نمی‌شود. فرمت‌ها: m4a، mp3، ogg، opus، wav، aac و flac. فایل را انتخاب کن یا از برنامهٔ ضبط صدا به TipVoice اشتراک بگذار.", "Turn a voice note, meeting or lecture into text on this phone, offline; nothing is uploaded. Formats: m4a, mp3, ogg, opus, wav, aac and flac. Pick a file here, or share one to TipVoice."),
                style = MaterialTheme.typography.bodyMedium,
                color = Hd.colors.textSecondary,
            )
            Button(onClick = onAdd, enabled = profiles.isNotEmpty(), modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Default.GraphicEq, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text(t("رونویسی فایل صوتی", "Transcribe an audio file"))
            }
            if (profiles.isEmpty()) {
                Text(
                    t("اول بستهٔ فارسی آفلاین را در تب دیکته فعال کن؛ رونویسی فایل روی همین گوشی و بدون سرور انجام می‌شود.", "Enable the offline Persian pack on the Dictation tab first; file transcription runs on this phone, with no server."),
                    style = MaterialTheme.typography.bodySmall,
                    color = Hd.colors.danger,
                )
            }
            if (jobs.isEmpty()) {
                EmptyState(t("هنوز رونویسی‌ای نیست", "No transcripts yet"), t("پشتیبانی می‌شود: m4a، mp3، ogg، opus، wav، aac و flac؛ برای ویس، جلسه و سخنرانی، با متن زنده، پیشرفت، لغو و خروجی متن.", "Supported: m4a, mp3, ogg, opus, wav, aac and flac, with live text, progress, cancel and text export."))
            } else {
                Card(Modifier.fillMaxWidth()) {
                    jobs.forEachIndexed { i, job ->
                        if (i > 0) HorizontalDivider(color = Hd.colors.divider, modifier = Modifier.padding(horizontal = 16.dp))
                        JobRow(job) { onOpen(job) }
                    }
                }
            }
        }
        if (draft != null) {
            NewJobDialog(draft, profiles, onDraftChange, onDraftConfirm, onDraftDismiss)
        }
    }
}

@Composable
private fun JobRow(job: FileJob, onClick: () -> Unit) {
    val fmt = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT)
    Column(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(job.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(
            listOfNotNull(
                fmt.format(Date(job.createdAt)),
                job.durationMs.takeIf { it > 0 }?.let { TranscriptExport.stamp(it) },
                statusLabel(job),
            ).joinToString(" · "),
            style = MaterialTheme.typography.labelSmall,
            color = if (job.status == JobStatus.FAILED) Hd.colors.danger else Hd.colors.textSecondary,
        )
        if (job.status.isActive) {
            LinearProgressIndicator(
                progress = { job.progress },
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                color = Hd.colors.primary,
                trackColor = Hd.colors.surfaceHigh,
            )
        } else if (job.status == JobStatus.DONE) {
            val preview = job.paragraphs.firstOrNull()?.text.orEmpty()
            if (preview.isNotEmpty()) Text(preview, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis, color = Hd.colors.textSecondary)
        }
    }
}

fun statusLabel(job: FileJob): String = when (job.status) {
    JobStatus.QUEUED -> t("در انتظار", "Waiting")
    JobStatus.DECODING -> t("خواندن صدا ${(job.decodeProgress * 100).toInt()}٪", "Reading the audio ${(job.decodeProgress * 100).toInt()}%")
    JobStatus.TRANSCRIBING -> t("رونویسی ${job.doneSegments} از ${job.segments.size}", "Transcribing ${job.doneSegments} of ${job.segments.size}")
    JobStatus.CLEANING -> t("در حال پاک‌سازی متن", "Cleaning up")
    JobStatus.DONE -> t("${job.paragraphs.sumOf { p -> p.text.split(Regex("\\s+")).count { it.isNotBlank() } }} واژه", "${job.paragraphs.sumOf { p -> p.text.split(Regex("\\s+")).count { it.isNotBlank() } }} words")
    JobStatus.FAILED -> t("ناموفق", "Failed")
    JobStatus.CANCELLED -> t("لغوشده", "Cancelled")
    JobStatus.INTERRUPTED -> t("متوقف‌شده", "Interrupted")
}

/** Manual default for a file job: Persian when offered, else the first choice. Never auto. */
fun defaultJobLanguage(profile: ServerProfile?): String? {
    val choices = jobLanguageChoices(profile)
    return if ("fa" in choices) "fa" else choices.firstOrNull()
}

/** Languages a profile can be locked to for one job. */
fun jobLanguageChoices(profile: ServerProfile?): List<String> = when {
    profile == null -> emptyList()
    profile.languageCodes.isNotEmpty() -> Languages.all.map { it.code }.filter { it in profile.languageCodes }
    // Never Istanbul Turkish: the tr-az pack serves Azerbaijani only here.
    profile.isOnDevice -> ModelPacks.find(profile.packId)?.languages?.map { it.code }?.filter { it != "tr" }.orEmpty()
    else -> emptyList()
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun NewJobDialog(
    draft: NewJobDraft,
    profiles: List<ServerProfile>,
    onChange: (NewJobDraft) -> Unit,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    val profile = profiles.firstOrNull { it.id == draft.profileId }
    CompactDialog(
        title = if (draft.fileNames.size == 1) t("رونویسی فایل ضبط‌شده", "Transcribe recording") else t("رونویسی ${draft.fileNames.size} فایل ضبط‌شده", "Transcribe ${draft.fileNames.size} recordings"),
        confirmLabel = t("شروع", "Start"),
        confirmEnabled = profile != null,
        onConfirm = onConfirm,
        onDismiss = onDismiss,
    ) {
        Text(draft.fileNames.joinToString("\n"), style = MaterialTheme.typography.bodyMedium, color = Hd.colors.textSecondary, maxLines = 3, overflow = TextOverflow.Ellipsis)
        Text(t("پروفایل", "Profile"), style = MaterialTheme.typography.labelLarge)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            profiles.forEach { p ->
                FilterChip(selected = p.id == draft.profileId, onClick = { onChange(draft.copy(profileId = p.id, language = defaultJobLanguage(p))) }, label = {
                    Text(p.name + if (p.isOnDevice) t(" · روی این گوشی", " · on this phone") else t(" · سرور", " · server"))
                })
            }
        }
        val langs = jobLanguageChoices(profile)
        if (langs.isNotEmpty()) {
            Text(t("زبان", "Language"), style = MaterialTheme.typography.labelLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                langs.forEach { code ->
                    FilterChip(selected = draft.language == code, onClick = { onChange(draft.copy(language = code)) }, label = { Text(Languages.chipLabel(code)) })
                }
            }
        }
        val canClean = profile != null && !profile.isOnDevice && ir.tipstopnetwork.tipvoice.files.ProfileParagraphCleaner.canClean(profile)
        if (profile?.isOnDevice != true) Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(t("پاک‌سازی متن", "Clean up the text"), style = MaterialTheme.typography.bodyLarge)
                Text(
                    if (canClean) t("هر بند را با مدل پاک‌سازی این پروفایل مرتب می‌کند. در فایل‌های طولانی کندتر است.", "Runs each paragraph through this profile's cleanup model. Slower on long recordings.")
                    else t("به مدل پاک‌سازی در این پروفایل نیاز دارد.", "Needs a cleanup model in this profile."),
                    style = MaterialTheme.typography.bodySmall, color = Hd.colors.textSecondary,
                )
            }
            ir.tipstopnetwork.tipvoice.ui.components.Switch(checked = draft.cleanup && canClean, onCheckedChange = { onChange(draft.copy(cleanup = it)) }, enabled = canClean)
        }
        if (profile?.isOnDevice == true) {
            Text(t("روی همین گوشی اجرا می‌شود و چیزی آپلود نمی‌شود. می‌توانی از برنامه بیرون بروی؛ پیشرفت در اعلان دیده می‌شود.", "Runs on this phone; nothing is uploaded. You can leave the app: progress shows in a notification."), style = MaterialTheme.typography.bodySmall, color = Hd.colors.textSecondary)
        }
    }
}

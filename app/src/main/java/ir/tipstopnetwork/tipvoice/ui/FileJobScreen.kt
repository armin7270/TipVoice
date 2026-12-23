// SPDX-License-Identifier: GPL-3.0-or-later
package ir.tipstopnetwork.tipvoice.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DriveFileRenameOutline
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import ir.tipstopnetwork.tipvoice.files.ExportFormat
import ir.tipstopnetwork.tipvoice.files.FileJob
import ir.tipstopnetwork.tipvoice.files.JobStatus
import ir.tipstopnetwork.tipvoice.files.MdTimestamps
import ir.tipstopnetwork.tipvoice.files.TranscriptExport
import ir.tipstopnetwork.tipvoice.ui.components.Card
import ir.tipstopnetwork.tipvoice.ui.components.CompactDialog
import ir.tipstopnetwork.tipvoice.ui.components.FilterChip
import ir.tipstopnetwork.tipvoice.ui.components.GlassScreen
import ir.tipstopnetwork.tipvoice.ui.components.IconButton
import ir.tipstopnetwork.tipvoice.ui.components.OutlinedButton
import ir.tipstopnetwork.tipvoice.ui.components.TextButton
import ir.tipstopnetwork.tipvoice.ui.components.themedFieldColors
import ir.tipstopnetwork.tipvoice.ui.theme.Hd

/** One transcription: progress while it runs, then the editable transcript with copy, share and export. Stateless. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FileJobScreen(
    job: FileJob,
    timestamps: Boolean,
    editing: Boolean,
    onTimestampsChange: (Boolean) -> Unit,
    onEditingChange: (Boolean) -> Unit,
    onSegmentTextChange: (Int, String) -> Unit,
    onCopy: () -> Unit,
    onShare: () -> Unit,
    onExport: (ExportFormat, MdTimestamps) -> Unit,
    onRename: (String) -> Unit,
    onDelete: () -> Unit,
    onCancel: () -> Unit,
    onResume: () -> Unit,
    onBack: () -> Unit,
) {
    var renaming by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    val hasText = job.paragraphs.isNotEmpty()
    Box(Modifier.fillMaxSize()) {
        GlassScreen(
            title = job.title,
            onBack = onBack,
            actions = {
                IconButton(onClick = { renaming = true }) { Icon(Icons.Default.DriveFileRenameOutline, t("تغییر نام", "Rename"), tint = Hd.colors.textSecondary) }
                IconButton(onClick = { confirmDelete = true }) { Icon(Icons.Default.Delete, t("حذف", "Delete"), tint = Hd.colors.textSecondary) }
            },
        ) {
            Text(
                listOfNotNull(job.sourceName, job.durationMs.takeIf { it > 0 }?.let { TranscriptExport.stamp(it) }, job.profileName.ifBlank { null })
                    .joinToString(" · "),
                style = MaterialTheme.typography.bodyMedium,
                color = Hd.colors.textSecondary,
            )
            if (job.status != JobStatus.DONE) {
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(statusLabel(job), style = MaterialTheme.typography.titleMedium,
                            color = if (job.status == JobStatus.FAILED) Hd.colors.danger else Hd.colors.textPrimary)
                        if (job.status.isActive) {
                            LinearProgressIndicator(progress = { job.progress }, modifier = Modifier.fillMaxWidth(), color = Hd.colors.primary, trackColor = Hd.colors.surfaceHigh)
                        }
                        job.error?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = Hd.colors.textSecondary) }
                        if (job.status == JobStatus.INTERRUPTED) {
                            Text(t("TipVoice هنگام اجرا متوقف شد. ادامه از آخرین بخش تمام‌شده پیش می‌رود.", "TipVoice was stopped while this ran. Resume carries on from the last finished piece."), style = MaterialTheme.typography.bodySmall, color = Hd.colors.textSecondary)
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (job.status.isActive) OutlinedButton(onClick = onCancel) { Text(t("لغو", "Cancel")) }
                            if (job.status.canResume) ir.tipstopnetwork.tipvoice.ui.components.Button(onClick = onResume) { Text(t("ادامه", "Resume")) }
                        }
                    }
                }
            }
            if (hasText) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    FilterChip(selected = timestamps, onClick = { onTimestampsChange(!timestamps) }, label = { Text(t("برچسب زمانی", "Timestamps")) })
                    FilterChip(selected = editing, onClick = { onEditingChange(!editing) }, label = { Text(if (editing) t("پایان ویرایش", "Done editing") else t("ویرایش", "Edit")) })
                }
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = onCopy) { Icon(Icons.Default.ContentCopy, null); Text(t("  کپی", "  Copy")) }
                    TextButton(onClick = onShare) { Icon(Icons.Default.Share, null); Text(t("  اشتراک‌گذاری", "  Share")) }
                }
                Text(t("خروجی گرفتن", "Export"), style = MaterialTheme.typography.labelLarge, color = Hd.colors.textSecondary)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    OutlinedButton(onClick = { onExport(ExportFormat.TXT, MdTimestamps.HEADINGS) }) { Text("TXT") }
                    OutlinedButton(onClick = { onExport(ExportFormat.MARKDOWN, MdTimestamps.HEADINGS) }) { Text("Markdown") }
                    if (timestamps) OutlinedButton(onClick = { onExport(ExportFormat.MARKDOWN, MdTimestamps.INLINE) }) { Text(t("MD با زمان درون متن", "MD, inline times")) }
                    OutlinedButton(onClick = { onExport(ExportFormat.DOCX, MdTimestamps.HEADINGS) }) { Text("Word") }
                }
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(vertical = 8.dp)) {
                        var first = true
                        job.segments.forEachIndexed { index, seg ->
                            val text = seg.text ?: return@forEachIndexed
                            if (text.isBlank() && !editing) return@forEachIndexed
                            if (!first) HorizontalDivider(color = Hd.colors.divider, modifier = Modifier.padding(horizontal = 16.dp))
                            first = false
                            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                if (timestamps) {
                                    Text(TranscriptExport.stamp(seg.span.startMs), style = MaterialTheme.typography.labelMedium, color = Hd.colors.primary)
                                }
                                val style = MaterialTheme.typography.bodyLarge.copy(textDirection = TextDirection.Content)
                                if (editing) {
                                    OutlinedTextField(
                                        value = text,
                                        onValueChange = { onSegmentTextChange(index, it) },
                                        modifier = Modifier.fillMaxWidth(),
                                        textStyle = style,
                                        colors = themedFieldColors(),
                                    )
                                } else {
                                    SelectionContainer { Text(text, style = style) }
                                }
                            }
                        }
                    }
                }
            } else if (job.status == JobStatus.DONE) {
                Text(t("در این فایل ضبط‌شده گفتاری پیدا نشد.", "No speech was found in this recording."), style = MaterialTheme.typography.bodyMedium, color = Hd.colors.textSecondary)
            }
        }
        if (renaming) {
            var name by remember { mutableStateOf(job.title) }
            CompactDialog(t("تغییر نام", "Rename"), t("ذخیره", "Save"), name.isNotBlank(), { onRename(name); renaming = false }, { renaming = false }) {
                OutlinedTextField(value = name, onValueChange = { name = it }, singleLine = true, modifier = Modifier.fillMaxWidth(), colors = themedFieldColors())
            }
        }
        if (confirmDelete) {
            CompactDialog(t("این رونویسی حذف شود؟", "Delete this transcript?"), t("حذف", "Delete"), true, { confirmDelete = false; onDelete() }, { confirmDelete = false }) {
                Text(t("متن و صدای ذخیره‌شده از این گوشی حذف می‌شوند. فایل اصلی دست نمی‌خورد.", "The text and the stored audio are removed from this phone. The original recording is not touched."), style = MaterialTheme.typography.bodyMedium, color = Hd.colors.textSecondary)
            }
        }
    }
}

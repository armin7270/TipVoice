// SPDX-License-Identifier: GPL-3.0-or-later
package ir.tipstopnetwork.tipvoice.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import ir.tipstopnetwork.tipvoice.data.Languages
import ir.tipstopnetwork.tipvoice.data.ServerProfile
import ir.tipstopnetwork.tipvoice.engine.ModelPack
import ir.tipstopnetwork.tipvoice.engine.ModelPacks
import ir.tipstopnetwork.tipvoice.engine.PackLabels
import ir.tipstopnetwork.tipvoice.engine.PackStatus
import ir.tipstopnetwork.tipvoice.ui.components.Button
import ir.tipstopnetwork.tipvoice.ui.components.Card
import ir.tipstopnetwork.tipvoice.ui.components.FilterChip
import ir.tipstopnetwork.tipvoice.ui.components.GlassScreen
import ir.tipstopnetwork.tipvoice.ui.components.OutlinedButton
import ir.tipstopnetwork.tipvoice.ui.components.TextButton
import ir.tipstopnetwork.tipvoice.ui.theme.Hd

/**
 * Lists every downloadable language pack with its size and state, and downloads, cancels or deletes them.
 * With [selectedPackId] / [onSelect] it also picks the pack for one profile.
 */
@Composable
fun PacksScreen(
    status: Map<String, PackStatus>,
    usedBytes: Long,
    onDownload: (ModelPack) -> Unit,
    onCancel: (ModelPack) -> Unit,
    onDelete: (ModelPack) -> Unit,
    onBack: () -> Unit,
    selectedPackId: String? = null,
    onSelect: ((ModelPack) -> Unit)? = null,
) {
    GlassScreen(title = "Language packs", onBack = onBack) {
        Text(
            if (onSelect != null) "Pick the pack this profile uses. Speech is recognised on this phone; audio never leaves it."
            else "Speech is recognised on this phone with a downloaded pack. Audio never leaves it.",
            style = MaterialTheme.typography.bodyMedium,
            color = Hd.colors.textSecondary,
        )
        Card(Modifier.fillMaxWidth()) {
            ModelPacks.all.forEachIndexed { i, pack ->
                if (i > 0) HorizontalDivider(color = Hd.colors.divider, modifier = Modifier.padding(horizontal = 16.dp))
                PackRow(
                    pack = pack,
                    status = status[pack.id] ?: PackStatus.NotInstalled,
                    selected = pack.id == selectedPackId,
                    onDownload = { onDownload(pack) },
                    onCancel = { onCancel(pack) },
                    onDelete = { onDelete(pack) },
                    onSelect = onSelect?.let { { it(pack) } },
                )
            }
        }
        Text(
            "Using ${ModelPacks.formatMb(usedBytes)} on this phone. Packs are downloaded only when you tap Download, " +
                "checked against a fixed SHA-256 and kept in TipVoice's private storage. Models: tinyasr " +
                "(GPL-3.0-or-later) with Silero VAD (MIT).",
            style = MaterialTheme.typography.bodySmall,
            color = Hd.colors.textTertiary,
        )
    }
}

@Composable
private fun PackRow(
    pack: ModelPack,
    status: PackStatus,
    selected: Boolean,
    onDownload: () -> Unit,
    onCancel: () -> Unit,
    onDelete: () -> Unit,
    onSelect: (() -> Unit)?,
) {
    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(PackLabels.title(pack), style = MaterialTheme.typography.titleMedium)
                Text(PackLabels.subtitle(pack), style = MaterialTheme.typography.bodySmall, color = Hd.colors.textSecondary)
            }
            if (selected) StatusPill("In use")
            else if (status is PackStatus.Installed) StatusPill("Downloaded", accent = false)
        }
        when (status) {
            is PackStatus.Downloading -> {
                LinearProgressIndicator(
                    progress = { status.fraction },
                    modifier = Modifier.fillMaxWidth(),
                    color = Hd.colors.accent,
                    trackColor = Hd.colors.divider,
                )
                Text(
                    "${ModelPacks.formatMb(status.doneBytes)} of ${ModelPacks.formatMb(status.totalBytes)} · ${(status.fraction * 100).toInt()}%",
                    style = MaterialTheme.typography.bodySmall,
                    color = Hd.colors.textSecondary,
                )
            }
            is PackStatus.Failed -> Text(status.message, style = MaterialTheme.typography.bodySmall, color = Hd.colors.danger)
            else -> Unit
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            when (status) {
                is PackStatus.Downloading -> OutlinedButton(onClick = onCancel) { Text("Cancel") }
                is PackStatus.Installed -> {
                    if (onSelect != null && !selected) Button(onClick = onSelect) { Text("Use") }
                    TextButton(onClick = onDelete) { Text("Delete") }
                }
                else -> {
                    Button(onClick = { onDownload(); onSelect?.invoke() }) {
                        Text(if (onSelect != null) "Download and use" else "Download")
                    }
                }
            }
        }
    }
}

/**
 * First-run language step: the user ticks the languages they speak, TipVoice maps them to the fewest packs,
 * shows the download size, and downloads them when asked.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LanguageSetupCard(
    profiles: List<ServerProfile>,
    status: Map<String, PackStatus>,
    chosen: Set<String>,
    onChosenChange: (Set<String>) -> Unit,
    onDownload: (Set<String>) -> Unit,
) {
    val onDevice = profiles.filter { it.isOnDevice }
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Your languages", style = MaterialTheme.typography.titleMedium)
            if (onDevice.isNotEmpty() || profiles.isNotEmpty()) {
                if (onDevice.isEmpty()) {
                    Text(
                        "You use your own server. You can add a pack for this phone any time in Settings.",
                        style = MaterialTheme.typography.bodySmall,
                        color = Hd.colors.textSecondary,
                    )
                }
                onDevice.mapNotNull { ModelPacks.find(it.packId) }.distinct().forEach { pack ->
                    PackProgressLine(pack, status[pack.id] ?: PackStatus.NotInstalled)
                }
                return@Column
            }
            Text(
                "Pick the languages you dictate in. TipVoice downloads a pack for them and recognises speech on this phone. " +
                    "You can add your own server later in Settings.",
                style = MaterialTheme.typography.bodySmall,
                color = Hd.colors.textSecondary,
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                ModelPacks.languageCodes.forEach { code ->
                    val lang = Languages.find(code) ?: return@forEach
                    FilterChip(
                        selected = code in chosen,
                        onClick = { onChosenChange(if (code in chosen) chosen - code else chosen + code) },
                        label = { Text(if (lang.native == lang.name) lang.name else "${lang.name} · ${lang.native}") },
                    )
                }
            }
            val plan = ModelPacks.plan(chosen)
            if (plan.isNotEmpty()) {
                val bytes = plan.sumOf { it.first.downloadBytes } + ModelPacks.vad.downloadBytes
                Text(
                    "Downloads ${plan.joinToString(", ") { PackLabels.title(it.first) }}: ${ModelPacks.formatMb(bytes)}.",
                    style = MaterialTheme.typography.bodySmall,
                    color = Hd.colors.textSecondary,
                )
            }
            Button(onClick = { onDownload(chosen) }, enabled = plan.isNotEmpty(), modifier = Modifier.fillMaxWidth()) {
                Text("Download")
            }
        }
    }
}

@Composable
private fun PackProgressLine(pack: ModelPack, status: PackStatus) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(PackLabels.title(pack), style = MaterialTheme.typography.bodyMedium)
        when (status) {
            is PackStatus.Downloading -> {
                LinearProgressIndicator(
                    progress = { status.fraction },
                    modifier = Modifier.fillMaxWidth(),
                    color = Hd.colors.accent,
                    trackColor = Hd.colors.divider,
                )
                Text(
                    "${ModelPacks.formatMb(status.doneBytes)} of ${ModelPacks.formatMb(status.totalBytes)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = Hd.colors.textSecondary,
                )
            }
            PackStatus.Installed -> Text("Ready", style = MaterialTheme.typography.bodySmall, color = Hd.colors.success)
            is PackStatus.Failed -> Text(status.message, style = MaterialTheme.typography.bodySmall, color = Hd.colors.danger)
            PackStatus.NotInstalled -> Text("Not downloaded. Open Settings → Language packs.", style = MaterialTheme.typography.bodySmall, color = Hd.colors.textSecondary)
        }
    }
}

/** "On this phone / Own server" switch at the top of a profile. */
@Composable
fun EngineChooser(engine: ir.tipstopnetwork.tipvoice.data.SpeechEngine, onChange: (ir.tipstopnetwork.tipvoice.data.SpeechEngine) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Speech engine", style = MaterialTheme.typography.labelLarge)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ir.tipstopnetwork.tipvoice.data.SpeechEngine.entries.forEach { e ->
                FilterChip(selected = engine == e, onClick = { onChange(e) }, label = { Text(e.label) })
            }
        }
        Text(
            if (engine == ir.tipstopnetwork.tipvoice.data.SpeechEngine.ON_DEVICE) "Recognises speech on this phone with a downloaded language pack. Works offline."
            else "Sends audio to your own OpenAI-compatible speech server.",
            style = MaterialTheme.typography.bodySmall,
            color = Hd.colors.textSecondary,
        )
    }
}

/** The pack row inside an on-device profile: which pack, and whether it is downloaded. */
@Composable
fun ProfilePackRow(packId: String, status: PackStatus?, onClick: () -> Unit) {
    val pack = ModelPacks.find(packId)
    val state = when {
        pack == null -> "Choose"
        status is PackStatus.Downloading -> "${(status.fraction * 100).toInt()}%"
        status is PackStatus.Installed -> "Ready"
        status is PackStatus.Failed -> "Failed"
        else -> "Download"
    }
    Row(
        Modifier.fillMaxWidth().clickableRow(onClick),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text("Language pack", style = MaterialTheme.typography.titleMedium)
            Text(
                pack?.let { "${PackLabels.title(it)} · ${ModelPacks.formatMb(it.downloadBytes)}" } ?: "No pack chosen yet",
                style = MaterialTheme.typography.bodySmall,
                color = Hd.colors.textSecondary,
            )
        }
        Text(state, style = MaterialTheme.typography.bodyMedium, color = if (status is PackStatus.Failed) Hd.colors.danger else Hd.colors.accent)
    }
}

private fun Modifier.clickableRow(onClick: () -> Unit) = this.clickable(onClick = onClick)

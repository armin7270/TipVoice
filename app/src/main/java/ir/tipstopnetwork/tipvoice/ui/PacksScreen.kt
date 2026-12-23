// SPDX-License-Identifier: GPL-3.0-or-later
package ir.tipstopnetwork.tipvoice.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Downloading
import androidx.compose.material.icons.filled.OfflinePin
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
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
import ir.tipstopnetwork.tipvoice.ui.components.IconDisc
import ir.tipstopnetwork.tipvoice.ui.components.PrimaryTab
import ir.tipstopnetwork.tipvoice.ui.components.StatusPill
import ir.tipstopnetwork.tipvoice.ui.components.StitchPageHeader
import ir.tipstopnetwork.tipvoice.ui.components.StitchScaffold
import ir.tipstopnetwork.tipvoice.ui.components.TextButton
import ir.tipstopnetwork.tipvoice.ui.theme.Hd
import ir.tipstopnetwork.tipvoice.ui.theme.HdRadius

/**
 * Language packs tab. The Persian and Azerbaijani cards follow Armin's
 * approved Stitch frame with real pack state/size; every other downloadable
 * pack remains available below so no existing capability is removed.
 * With [selectedPackId] / [onSelect] it also picks the pack for one profile.
 */
@Composable
fun PacksScreen(
    status: Map<String, PackStatus>,
    usedBytes: Long,
    onDownload: (ModelPack) -> Unit,
    onCancel: (ModelPack) -> Unit,
    onDelete: (ModelPack) -> Unit,
    onBack: (() -> Unit)? = null,
    selectedPackId: String? = null,
    onSelect: ((ModelPack) -> Unit)? = null,
    activePackId: String? = null,
    selectedTab: PrimaryTab? = null,
    onSelectTab: ((PrimaryTab) -> Unit)? = null,
) {
    val content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit = {
        val featured = listOfNotNull(ModelPacks.find("en-fa"), ModelPacks.find("tr-az"))
        featured.forEach { pack ->
            FeaturedPackCard(
                pack = pack,
                status = status[pack.id] ?: PackStatus.NotInstalled,
                selected = pack.id == selectedPackId,
                active = pack.id == activePackId,
                onDownload = { onDownload(pack) },
                onCancel = { onCancel(pack) },
                onDelete = { onDelete(pack) },
                onSelect = onSelect?.let { { it(pack) } },
            )
        }

        Card(Modifier.fillMaxWidth()) {
            Row(
                Modifier.fillMaxWidth().padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    t("فضای استفاده‌شده روی گوشی", "On-device storage used"),
                    style = MaterialTheme.typography.bodyLarge,
                    color = Hd.colors.textSecondary,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    ModelPacks.formatMb(usedBytes),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = Hd.colors.textPrimary,
                )
            }
        }

        Text(
            if (onSelect != null) t("پکی را که این پروفایل استفاده می‌کند انتخاب کن. صدا روی همین گوشی و به‌صورت آفلاین شناخته می‌شود و هرگز از گوشی بیرون نمی‌رود؛ این حالت پیش‌فرض است.", "Pick the pack this profile uses. Speech is recognised on this phone; audio never leaves it.")
            else t("صدا با پک دانلودشده روی همین گوشی و به‌صورت آفلاین شناخته می‌شود و هرگز از گوشی بیرون نمی‌رود؛ این حالت پیش‌فرض است و به سرور نیازی ندارد.", "Speech is recognised on this phone with a downloaded pack. Audio never leaves it."),
            style = MaterialTheme.typography.bodyMedium,
            color = Hd.colors.textSecondary,
        )

        val others = ModelPacks.all.filter { it.id != "en-fa" && it.id != "tr-az" }
        if (others.isNotEmpty()) {
            Text(
                t("بسته‌های دیگر", "More packs"),
                style = MaterialTheme.typography.headlineSmall,
                color = Hd.colors.textPrimary,
            )
            Card(Modifier.fillMaxWidth()) {
                others.forEachIndexed { i, pack ->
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
        }
        Text(
            t(
                "پک‌ها فقط وقتی روی «دانلود» بزنی دانلود می‌شوند، با SHA-256 ثابت بررسی می‌شوند و در حافظهٔ خصوصی TipVoice می‌مانند. مدل‌ها: tinyasr " +
                    "(GPL-3.0-or-later) با Silero VAD (MIT).",
                "Packs are downloaded only when you tap Download, checked against a fixed SHA-256 and kept in TipVoice's private storage. Models: tinyasr " +
                    "(GPL-3.0-or-later) with Silero VAD (MIT).",
            ),
            style = MaterialTheme.typography.bodySmall,
            color = Hd.colors.textTertiary,
        )
    }

    if (selectedTab != null && onSelectTab != null) {
        StitchScaffold(
            selected = selectedTab,
            onSelect = onSelectTab,
            header = {
                StitchPageHeader(
                    title = t("بسته‌های زبان", "Language Packs"),
                    subtitle = t("مدل‌های گفتار کاملاً آفلاین", "100% offline speech models"),
                    pillText = t("آفلاین", "Offline"),
                )
            },
            content = content,
        )
    } else {
        GlassScreen(
            title = t("بسته‌های زبان", "Language Packs"),
            subtitle = t("مدل‌های گفتار کاملاً آفلاین", "100% offline speech models"),
            onBack = onBack,
            content = content,
        )
    }
}

@Composable
private fun FeaturedPackCard(
    pack: ModelPack,
    status: PackStatus,
    selected: Boolean,
    active: Boolean,
    onDownload: () -> Unit,
    onCancel: () -> Unit,
    onDelete: () -> Unit,
    onSelect: (() -> Unit)?,
) {
    val persian = pack.id == "en-fa"
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconDisc(
                    if (status is PackStatus.Downloading) Icons.Filled.Downloading else Icons.Filled.CheckCircle,
                    container = if (status is PackStatus.Installed) Hd.colors.successContainer else Hd.colors.secondaryContainer,
                    content = if (status is PackStatus.Installed) Hd.colors.success else Hd.colors.primary,
                )
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        if (persian) t("فارسی (پیش‌فرض)", "Persian (Default)") else "آذربایجان تورکجه‌سی",
                        style = MaterialTheme.typography.titleLarge,
                        color = Hd.colors.textPrimary,
                    )
                    Text(
                        "${ModelPacks.formatMb(pack.downloadBytes)} • " + when (status) {
                            is PackStatus.Installed -> t("نصب‌شده", "Installed")
                            is PackStatus.Downloading -> t("در حال دانلود", "Downloading")
                            is PackStatus.Paused -> t("دانلود نیمه‌کاره", "Partial download")
                            is PackStatus.Failed -> t("دانلود ناموفق", "Download failed")
                            else -> if (persian) t("آفلاین", "Offline") else t("خط فارسی", "Persian script")
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = Hd.colors.textSecondary,
                    )
                }
                if (active || selected) {
                    StatusPill(
                        t("فعال", "Active"),
                        Hd.colors.successContainer,
                        Hd.colors.onSuccessContainer,
                        Hd.colors.success,
                    )
                } else if (status is PackStatus.Downloading) {
                    IconDisc(
                        Icons.Filled.Close,
                        container = Hd.colors.surfaceHigh,
                        content = Hd.colors.textSecondary,
                        size = 40.dp,
                        modifier = Modifier.clickable(onClick = onCancel),
                    )
                }
            }
            Text(
                if (persian) {
                    t(
                        "مدل دقیق و سریع برای فارسی محاوره‌ای و رسمی بدون نیاز به اینترنت.",
                        "High-accuracy offline model for natural colloquial and formal Persian.",
                    )
                } else {
                    t(
                        "ترکی آذربایجانی آذربایجان و تبریز و ارومیه، فقط با خط فارسی و بدون نیاز به اینترنت.",
                        "Azerbaijani Turkish in Persian script only, fully offline.",
                    )
                },
                style = MaterialTheme.typography.bodyLarge,
                color = Hd.colors.textSecondary,
            )
            when (status) {
                is PackStatus.Downloading -> {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            t("در حال دانلود...", "Downloading..."),
                            style = MaterialTheme.typography.titleMedium,
                            color = Hd.colors.primary,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            "${(status.fraction * 100).toInt()}% (${ModelPacks.formatMb(status.doneBytes)} ${t("از", "of")} ${ModelPacks.formatMb(status.totalBytes)})",
                            style = MaterialTheme.typography.bodyMedium,
                            color = Hd.colors.textSecondary,
                        )
                    }
                    LinearProgressIndicator(
                        progress = { status.fraction },
                        modifier = Modifier.fillMaxWidth().height(8.dp).clip(HdRadius.Pill),
                        color = Hd.colors.primaryContainer,
                        trackColor = Hd.colors.surfaceHigh,
                    )
                    if (status.sourceLabelFa.isNotEmpty() || status.bytesPerSecond > 0) {
                        Text(
                            listOfNotNull(
                                (if (UiLang.isPersian) status.sourceLabelFa else status.sourceLabelEn).ifEmpty { null },
                                ModelPacks.formatSpeed(status.bytesPerSecond).ifEmpty { null },
                            ).joinToString(" · "),
                            style = MaterialTheme.typography.bodySmall,
                            color = Hd.colors.textTertiary,
                        )
                    }
                }
                is PackStatus.Paused -> {
                    Text(
                        t(
                            "دانلود نیمه‌کاره نگه داشته شده: ${(status.fraction * 100).toInt()}% — ادامه از همان‌جا می‌رود.",
                            "Partial download kept: ${(status.fraction * 100).toInt()}% — resuming continues from there.",
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        color = Hd.colors.textSecondary,
                    )
                    Button(onClick = { onDownload(); onSelect?.invoke() }, modifier = Modifier.fillMaxWidth()) {
                        Icon(Icons.Filled.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(t("ادامه دانلود", "Resume download"))
                    }
                }
                is PackStatus.Failed -> {
                    Text(status.message, style = MaterialTheme.typography.bodyMedium, color = Hd.colors.danger)
                    Button(onClick = { onDownload(); onSelect?.invoke() }, modifier = Modifier.fillMaxWidth()) {
                        Icon(Icons.Filled.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(t("تلاش دوباره", "Retry download"))
                    }
                }
                is PackStatus.Installed -> {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (onSelect != null && !selected) {
                            Button(onClick = onSelect) { Text(t("استفاده کن", "Use")) }
                        }
                        TextButton(onClick = onDelete) { Text(t("حذف", "Delete")) }
                    }
                }
                else -> Button(onClick = { onDownload(); onSelect?.invoke() }, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Filled.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(if (onSelect != null) t("دانلود و استفاده", "Download and use") else t("دانلود", "Download"))
                }
            }
        }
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
            if (selected) StatusPill(t("فعال", "Active"), Hd.colors.successContainer, Hd.colors.onSuccessContainer, Hd.colors.success)
            else if (status is PackStatus.Installed) StatusPill(t("نصب‌شده", "Installed"), Hd.colors.secondaryContainer, Hd.colors.onSecondaryContainer, Hd.colors.primary)
        }
        when (status) {
            is PackStatus.Downloading -> {
                LinearProgressIndicator(
                    progress = { status.fraction },
                    modifier = Modifier.fillMaxWidth().height(8.dp).clip(HdRadius.Pill),
                    color = Hd.colors.primaryContainer,
                    trackColor = Hd.colors.surfaceHigh,
                )
                Text(
                    t(
                        "${ModelPacks.formatMb(status.doneBytes)} از ${ModelPacks.formatMb(status.totalBytes)} · ${(status.fraction * 100).toInt()}%" +
                            (if (status.sourceLabelFa.isNotEmpty()) " · منبع: ${status.sourceLabelFa}" else "") +
                            (if (status.bytesPerSecond > 0) " · ${ModelPacks.formatSpeed(status.bytesPerSecond)}" else ""),
                        "${ModelPacks.formatMb(status.doneBytes)} of ${ModelPacks.formatMb(status.totalBytes)} · ${(status.fraction * 100).toInt()}%" +
                            (if (status.sourceLabelEn.isNotEmpty()) " · source: ${status.sourceLabelEn}" else "") +
                            (if (status.bytesPerSecond > 0) " · ${ModelPacks.formatSpeed(status.bytesPerSecond)}" else ""),
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = Hd.colors.textSecondary,
                )
            }
            is PackStatus.Paused -> Text(
                t("دانلود نیمه‌کاره نگه داشته شده: ${ModelPacks.formatMb(status.doneBytes)} از ${ModelPacks.formatMb(status.totalBytes)} · ${(status.fraction * 100).toInt()}% — ادامه از همان‌جا می‌رود.", "Partial download kept: ${ModelPacks.formatMb(status.doneBytes)} of ${ModelPacks.formatMb(status.totalBytes)} · ${(status.fraction * 100).toInt()}% — resuming continues from there."),
                style = MaterialTheme.typography.bodySmall, color = Hd.colors.textSecondary,
            )
            is PackStatus.Failed -> Text(status.message, style = MaterialTheme.typography.bodySmall, color = Hd.colors.danger)
            else -> Unit
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            when (status) {
                is PackStatus.Downloading -> OutlinedButton(onClick = onCancel) { Text(t("لغو", "Cancel")) }
                is PackStatus.Installed -> {
                    if (onSelect != null && !selected) Button(onClick = onSelect) { Text(t("استفاده کن", "Use")) }
                    TextButton(onClick = onDelete) { Text(t("حذف", "Delete")) }
                }
                else -> Button(onClick = { onDownload(); onSelect?.invoke() }) {
                    Text(
                        when {
                            status is PackStatus.Paused -> t("ادامه دانلود", "Resume download")
                            onSelect != null -> t("دانلود و استفاده", "Download and use")
                            else -> t("دانلود", "Download")
                        },
                    )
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
            Text(t("زبان‌های تو", "Your languages"), style = MaterialTheme.typography.titleMedium)
            if (onDevice.isNotEmpty() || profiles.isNotEmpty()) {
                if (onDevice.isEmpty()) {
                    Text(
                        t("الان از «سرور خودت» استفاده می‌کنی؛ این حالت اختیاری است. هر وقت خواستی می‌توانی در تنظیمات برای روی گوشی (آفلاین) هم پک اضافه کنی.", "You use your own server. You can add a pack for this phone any time in Settings."),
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
                t(
                    "زبان‌هایی را که با آن‌ها دیکته می‌کنی انتخاب کن. پروفایل فارسی آفلاین حالت پیش‌فرض است: برای فارسی (و انگلیسی) پک en-fa دانلود می‌شود و صدا روی همین گوشی و بدون اینترنت شناخته می‌شود. " +
                        "«سرور خودت» اختیاری و به‌صورت پیش‌فرض خاموش است؛ فقط اگر سرور خودت را داری، بعداً در تنظیمات می‌توانی اضافه‌اش کنی.",
                    "Pick the languages you dictate in. TipVoice downloads a pack for them and recognises speech on this phone. " +
                        "You can add your own server later in Settings."
                ),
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
                    t("دانلود ${plan.joinToString(", ") { PackLabels.title(it.first) }}: ${ModelPacks.formatMb(bytes)}.", "Downloads ${plan.joinToString(", ") { PackLabels.title(it.first) }}: ${ModelPacks.formatMb(bytes)}."),
                    style = MaterialTheme.typography.bodySmall,
                    color = Hd.colors.textSecondary,
                )
            }
            Button(onClick = { onDownload(chosen) }, enabled = plan.isNotEmpty(), modifier = Modifier.fillMaxWidth()) {
                Text(t("دانلود", "Download"))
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
                    color = Hd.colors.primary,
                    trackColor = Hd.colors.divider,
                )
                Text(
                    t(
                        "${ModelPacks.formatMb(status.doneBytes)} از ${ModelPacks.formatMb(status.totalBytes)}" +
                            (if (status.sourceLabelFa.isNotEmpty()) " · ${status.sourceLabelFa}" else "") +
                            (if (status.bytesPerSecond > 0) " · ${ModelPacks.formatSpeed(status.bytesPerSecond)}" else ""),
                        "${ModelPacks.formatMb(status.doneBytes)} of ${ModelPacks.formatMb(status.totalBytes)}" +
                            (if (status.sourceLabelEn.isNotEmpty()) " · ${status.sourceLabelEn}" else "") +
                            (if (status.bytesPerSecond > 0) " · ${ModelPacks.formatSpeed(status.bytesPerSecond)}" else ""),
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = Hd.colors.textSecondary,
                )
            }
            is PackStatus.Paused -> Text(t("دانلود نیمه‌کاره: ${(status.fraction * 100).toInt()}% — از تنظیمات ادامه‌اش بده.", "Partial download: ${(status.fraction * 100).toInt()}% — resume it in Settings."), style = MaterialTheme.typography.bodySmall, color = Hd.colors.textSecondary)
            PackStatus.Installed -> Text(t("آماده است", "Ready"), style = MaterialTheme.typography.bodySmall, color = Hd.colors.success)
            is PackStatus.Failed -> Text(status.message, style = MaterialTheme.typography.bodySmall, color = Hd.colors.danger)
            PackStatus.NotInstalled -> Text(t("دانلود نشده است. از تنظیمات، بخش «پک‌های زبان» را باز کن.", "Not downloaded. Open Settings → Language packs."), style = MaterialTheme.typography.bodySmall, color = Hd.colors.textSecondary)
        }
    }
}

/** "On this phone / Own server" switch at the top of a profile. */
@Composable
fun EngineChooser(engine: ir.tipstopnetwork.tipvoice.data.SpeechEngine, onChange: (ir.tipstopnetwork.tipvoice.data.SpeechEngine) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(t("موتور تشخیص صدا", "Speech engine"), style = MaterialTheme.typography.labelLarge)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ir.tipstopnetwork.tipvoice.data.SpeechEngine.entries.forEach { e ->
                FilterChip(selected = engine == e, onClick = { onChange(e) }, label = {
                    Text(
                        if (e == ir.tipstopnetwork.tipvoice.data.SpeechEngine.ON_DEVICE) t("روی گوشی (آفلاین، پیش‌فرض)", "On this phone")
                        else t("سرور خودت (اختیاری)", "Own server")
                    )
                })
            }
        }
        Text(
            if (engine == ir.tipstopnetwork.tipvoice.data.SpeechEngine.ON_DEVICE) t("صدا را با پک زبان دانلودشده روی همین گوشی می‌شناسد و آفلاین کار می‌کند؛ این حالت پیش‌فرض است.", "Recognises speech on this phone with a downloaded language pack. Works offline.")
            else t("صدا را به سرور تشخیص صدای خودت (سازگار با OpenAI) می‌فرستد. این حالت اختیاری و به‌صورت پیش‌فرض خاموش است و فقط اگر سرور خودت را داری لازم می‌شود.", "Sends audio to your own OpenAI-compatible speech server."),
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
        pack == null -> t("انتخاب کن", "Choose")
        status is PackStatus.Downloading -> "${(status.fraction * 100).toInt()}%"
        status is PackStatus.Paused -> t("ادامه ${(status.fraction * 100).toInt()}%", "Resume ${(status.fraction * 100).toInt()}%")
        status is PackStatus.Installed -> t("آماده است", "Ready")
        status is PackStatus.Failed -> t("ناموفق", "Failed")
        else -> t("دانلود", "Download")
    }
    Row(
        Modifier.fillMaxWidth().clickableRow(onClick),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(t("پک زبان", "Language pack"), style = MaterialTheme.typography.titleMedium)
            Text(
                pack?.let { "${PackLabels.title(it)} · ${ModelPacks.formatMb(it.downloadBytes)}" } ?: t("هنوز پکی انتخاب نشده", "No pack chosen yet"),
                style = MaterialTheme.typography.bodySmall,
                color = Hd.colors.textSecondary,
            )
        }
        Text(state, style = MaterialTheme.typography.bodyMedium, color = if (status is PackStatus.Failed) Hd.colors.danger else Hd.colors.primary)
    }
}

private fun Modifier.clickableRow(onClick: () -> Unit) = this.clickable(onClick = onClick)

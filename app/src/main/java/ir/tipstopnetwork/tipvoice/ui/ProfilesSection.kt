package ir.tipstopnetwork.tipvoice.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.unit.dp
import ir.tipstopnetwork.tipvoice.data.Languages
import ir.tipstopnetwork.tipvoice.data.ProfileRouting
import ir.tipstopnetwork.tipvoice.data.ServerProfile
import ir.tipstopnetwork.tipvoice.ui.components.Card
import ir.tipstopnetwork.tipvoice.ui.components.Switch
import ir.tipstopnetwork.tipvoice.ui.theme.Hd

/** Banner plus one card per profile, used by Settings and by screenshot previews. */
@Composable
fun ProfilesSection(
    profiles: List<ServerProfile>,
    activeId: String?,
    expandedId: String?,
    autoSummary: String?,
    onToggleExpanded: (String) -> Unit,
    onEnabledChange: (String, Boolean) -> Unit,
    expandedContent: @Composable ColumnScope.(ServerProfile) -> Unit,
) {
    val enabledCount = profiles.count { it.enabled }
    if (autoSummary != null) {
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(autoSummary, style = MaterialTheme.typography.titleMedium, color = Hd.colors.accent)
                Text(
                    t("TipVoice زبان را خودش تشخیص می‌دهد و از پاک‌سازیِ همان پروفایل استفاده می‌کند. برای قفل شدن روی یکی، پروفایل دیگر را خاموش کن.", "TipVoice detects the language and uses that profile's cleanup. Turn a profile off to lock to the other."),
                    style = MaterialTheme.typography.bodySmall,
                    color = Hd.colors.textSecondary
                )
            }
        }
    } else if (enabledCount == 1) {
        val only = profiles.first { it.enabled }
        val label = Languages.summary(only.languageCodes)
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(t("قفل‌شده روی $label", "Locked to $label"), style = MaterialTheme.typography.titleMedium, color = Hd.colors.accent)
                Text(
                    t("برای تشخیص خودکار بین پروفایل‌ها، یک پروفایل دیگر را هم روشن کن.", "Turn on another profile to auto-detect between them."),
                    style = MaterialTheme.typography.bodySmall,
                    color = Hd.colors.textSecondary
                )
            }
        }
    }

    profiles.forEach { profile ->
        val isActive = profile.id == activeId
        val expanded = profile.id == expandedId
        ProfileCard(
            profile = profile,
            isActive = isActive,
            expanded = expanded,
            canDisable = enabledCount > 1 || !profile.enabled,
            onToggleExpanded = { onToggleExpanded(profile.id) },
            onEnabledChange = { onEnabledChange(profile.id, it) },
        ) {
            if (expanded) expandedContent(profile)
        }
    }
}

@Composable
fun ProfileCard(
    profile: ServerProfile,
    isActive: Boolean,
    expanded: Boolean,
    canDisable: Boolean,
    onToggleExpanded: () -> Unit,
    onEnabledChange: (Boolean) -> Unit,
    expandedContent: @Composable ColumnScope.() -> Unit = {},
) {
    Card(modifier = Modifier.fillMaxWidth().alpha(if (profile.enabled) 1f else 0.58f)) {
        Column {
            Row(
                modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clickable(onClick = onToggleExpanded)
                        .padding(end = 8.dp, top = 4.dp, bottom = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(profile.name, style = MaterialTheme.typography.titleMedium)
                        if (isActive && profile.enabled) {
                            Spacer(Modifier.width(8.dp))
                            StatusPill(t("فعال", "Active"))
                        }
                    }
                    LanguageChips(profile.languageCodes)
                    val cleanup = if (profile.cleanupEnabled) t("پاک‌سازی روشن", "Cleanup on") else t("پاک‌سازی خاموش", "Cleanup off")
                    val engineLabel = if (profile.isOnDevice) {
                        t("روی گوشی (آفلاین، پیش‌فرض)", "On this phone") + (ir.tipstopnetwork.tipvoice.engine.ModelPacks.find(profile.packId)?.let { " · ${it.id}" } ?: t(" · هنوز پکی ندارد", " · no pack yet"))
                    } else profile.sttModel.ifBlank { t("مدلی انتخاب نشده", "No model") }
                    Text(
                        "$engineLabel · $cleanup",
                        style = MaterialTheme.typography.bodySmall,
                        color = Hd.colors.textSecondary
                    )
                }
                Switch(
                    checked = profile.enabled,
                    onCheckedChange = onEnabledChange,
                    enabled = canDisable || !profile.enabled
                )
            }
            AnimatedVisibility(visible = expanded) {
                Column {
                    HorizontalDivider(color = Hd.colors.divider, modifier = Modifier.padding(horizontal = 16.dp))
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        content = expandedContent
                    )
                }
            }
        }
    }
}

@Composable
fun LanguageChips(codes: Set<String>) {
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        if (codes.isEmpty()) {
            StatusPill(t("تشخیص خودکار", "Auto-detect"), accent = false)
        } else {
            codes.forEach { StatusPill(Languages.chipLabel(it), accent = true) }
        }
    }
}

@Composable
fun StatusPill(text: String, accent: Boolean = true) {
    val bg = if (accent) Hd.colors.accent.copy(alpha = 0.16f) else Hd.colors.divider
    val fg = if (accent) Hd.colors.accent else Hd.colors.textSecondary
    Text(
        text = text,
        style = MaterialTheme.typography.labelMedium,
        color = fg,
        modifier = Modifier
            .background(bg, RoundedCornerShape(8.dp))
            .padding(horizontal = 8.dp, vertical = 3.dp)
    )
}

/** Static Settings-home preview for screenshots: two profiles, the first expanded or not. */
@Composable
fun SettingsProfilesPreview(expandedFirst: Boolean = false) {
    val english = ServerProfile.onDevice(packId = "en-es-it-pt", languages = listOf("en", "es"), name = t("انگلیسی · اسپانیایی", "English · Spanish"))
        .copy(id = "en")
    val persian = ServerProfile(
        id = "fa",
        name = t("سرور خودم", "Home server"),
        baseUrl = "http://100.x.y.z:8010",
        sttModel = "whisper-large-v3-turbo",
        cleanupEnabled = false,
        languages = listOf("fr"),
        enabled = true
    )
    val profiles = listOf(english, persian)
    val settingsLike = ir.tipstopnetwork.tipvoice.data.AppSettings(profiles = profiles, activeProfileId = "en")
    ir.tipstopnetwork.tipvoice.ui.components.GlassScreen(
        title = "TipVoice",
        actions = { ir.tipstopnetwork.tipvoice.ui.components.TextButton(onClick = {}) { Text(t("مجوزها", "Permissions")) } }
    ) {
        SectionTitle(t("پروفایل‌ها", "Profiles"), t("هر پروفایل یا روی گوشی و آفلاین اجرا می‌شود (حالت پیش‌فرض) یا روی سرور خودت — که اختیاری و به‌صورت پیش‌فرض خاموش است و فقط اگر سرور خودت را داری به کار می‌آید — و زبان‌ها و پاک‌سازی خودش را دارد.", "Each profile runs on this phone or on your own server, with its own languages and cleanup."))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            ir.tipstopnetwork.tipvoice.ui.components.Button(onClick = {}) { Text(t("جدید", "New")) }
        }
        ProfilesSection(
            profiles = profiles,
            activeId = "en",
            expandedId = if (expandedFirst) "en" else null,
            autoSummary = ProfileRouting.autoSummary(settingsLike),
            onToggleExpanded = {},
            onEnabledChange = { _, _ -> },
        ) { profile ->
            if (profile.id == "en") {
                EngineChooser(profile.engine) {}
                ProfilePackRow(profile.packId, ir.tipstopnetwork.tipvoice.engine.PackStatus.Installed) {}
                Text(t("زبان‌ها: انگلیسی، اسپانیایی", "Languages: English, Spanish"), style = MaterialTheme.typography.bodyMedium)
            }
        }
        SectionTitle(t("عمومی", "General"), t("قطرهٔ شناور، تاریخچه و فهرست واژه‌هایت.", "The floating droplet, history and your word lists."))
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp)) {
                Text(t("حباب شناور دیکته", "Floating Dictation Bubble"), style = MaterialTheme.typography.titleMedium)
                Text(t("برای دیکته روی قطره بزن.", "Tap the droplet to dictate."), style = MaterialTheme.typography.bodySmall, color = Hd.colors.textSecondary)
            }
        }
    }
}

@Composable
private fun SectionTitle(title: String, subtitle: String) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(title, style = MaterialTheme.typography.titleLarge, color = Hd.colors.accent)
        Text(subtitle, style = MaterialTheme.typography.bodySmall, color = Hd.colors.textSecondary)
    }
}

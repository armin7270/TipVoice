package ir.tipstopnetwork.tipvoice.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import ir.tipstopnetwork.tipvoice.data.CleanupOptions
import ir.tipstopnetwork.tipvoice.ui.components.Card
import ir.tipstopnetwork.tipvoice.ui.components.GlassScreen
import ir.tipstopnetwork.tipvoice.ui.components.Switch
import ir.tipstopnetwork.tipvoice.ui.theme.Hd

/** A title, one explanatory line and a switch. */
@Composable
fun SwitchRow(title: String, subtitle: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = Hd.colors.textSecondary)
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

/** Which languages AI cleanup runs for, and which extra rules it applies. Stateless. */
@Composable
fun CleanupRulesScreen(options: CleanupOptions, onChange: (CleanupOptions) -> Unit, onBack: () -> Unit) {
    GlassScreen(title = t("قوانین پاک‌سازی", "Cleanup rules"), onBack = onBack) {
        Text(
            t("این‌ها فقط برای پروفایل‌هایی اعمال می‌شوند که پاک‌سازی با هوش مصنوعی در آن‌ها روشن است. پاک‌سازی متن شما را به مدل زبانی‌ای که تنظیم کرده‌اید می‌فرستد.", "These apply only to profiles with AI Cleanup turned on. Cleanup sends your text to the language model you configured."),
            style = MaterialTheme.typography.bodyMedium,
            color = Hd.colors.textSecondary,
        )
        Text(t("زبان‌ها", "Languages"), style = MaterialTheme.typography.titleLarge, color = Hd.colors.primary)
        Card(Modifier.fillMaxWidth()) {
            SwitchRow(t("انگلیسی", "English"), t("پاک‌سازی دیکتهٔ انگلیسی.", "Clean up English dictation."), "en" in options.languages) {
                onChange(options.withLanguage("en", it))
            }
            HorizontalDivider(color = Hd.colors.divider, modifier = Modifier.padding(horizontal = 16.dp))
            SwitchRow(
                t("فارسی", "Persian (فارسی)"),
                t("به‌طور پیش‌فرض خاموش است: مدل‌های محلی کوچک ممکن است معنای متن فارسی را عوض کنند. اگر مدل‌تان فارسی را خوب پردازش می‌کند، روشنش کنید.", "Off by default: small local models can change the meaning of Persian text. Turn on if your model handles it well."),
                "fa" in options.languages,
            ) { onChange(options.withLanguage("fa", it)) }
        }
        Text(t("قوانین", "Rules"), style = MaterialTheme.typography.titleLarge, color = Hd.colors.primary)
        Card(Modifier.fillMaxWidth()) {
            SwitchRow(
                t("خوداصلاحی", "Self-correction"),
                t("«ساعت پنج قرار بذاریم، نه ساعت شش» می‌شود «ساعت شش قرار بذاریم». «اونو حذف کن» و «بی‌خیالش» هم همین‌طور.", "\"Meet at five, actually six\" becomes \"Meet at six\". Also \"scratch that\" and \"never mind\"."),
                options.selfCorrection,
            ) { onChange(options.copy(selfCorrection = it)) }
            HorizontalDivider(color = Hd.colors.divider, modifier = Modifier.padding(horizontal = 16.dp))
            SwitchRow(
                t("نشانه‌گذاری گفتاری", "Spoken punctuation"),
                t("بگویید «ویرگول»، «خط جدید» یا «پرانتز باز» و نشانه‌اش را بگیرید.", "Say \"comma\", \"new line\" or \"open parenthesis\" and get the symbol."),
                options.spokenPunctuation,
            ) { onChange(options.copy(spokenPunctuation = it)) }
            HorizontalDivider(color = Hd.colors.divider, modifier = Modifier.padding(horizontal = 16.dp))
            SwitchRow(
                t("فهرست‌های شماره‌دار", "Numbered lists"),
                t("«اول تخم‌مرغ، دوم شیر» به فهرست شماره‌دار تبدیل می‌شود.", "\"First eggs, second milk\" becomes a numbered list."),
                options.numberedLists,
            ) { onChange(options.copy(numberedLists = it)) }
        }
    }
}

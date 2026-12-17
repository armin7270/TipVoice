package ir.tipstopnetwork.tipvoice.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import ir.tipstopnetwork.tipvoice.ui.components.Button
import ir.tipstopnetwork.tipvoice.ui.components.Card
import ir.tipstopnetwork.tipvoice.ui.components.FilterChip
import ir.tipstopnetwork.tipvoice.ui.components.GlassScreen
import ir.tipstopnetwork.tipvoice.ui.components.OutlinedButton
import ir.tipstopnetwork.tipvoice.ui.components.SectionTitle
import ir.tipstopnetwork.tipvoice.ui.components.Switch
import ir.tipstopnetwork.tipvoice.ui.components.TextButton
import ir.tipstopnetwork.tipvoice.ui.theme.TipVoiceTheme

/** Static galleries built from the real design components; used by @Preview and screenshot tests. */
@Composable
fun SettingsGallery() {
    GlassScreen(
        title = "TipVoice",
        actions = { TextButton(onClick = {}) { Text(t("مجوزها", "Permissions")) } }
    ) {
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(t("حباب شناور دیکته", "Floating Dictation Bubble"), style = MaterialTheme.typography.titleMedium)
                        Text(t("برای دیکته روی حباب بزن؛ نگه‌داشتن پروفایل را عوض می‌کند.", "Tap bubble to dictate; long-press bubble to switch profile."), style = MaterialTheme.typography.bodySmall)
                    }
                    Switch(checked = true, onCheckedChange = {})
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text(t("حباب فقط وقتی کیبورد باز است", "Show bubble only when the keyboard is open"), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                    Switch(checked = true, onCheckedChange = {})
                }
            }
        }
        SectionTitle("Server Profiles")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(selected = true, onClick = {}, label = { Text(t("سرور خانه", "Home server")) })
            FilterChip(selected = false, onClick = {}, label = { Text(t("HTTPS عمومی", "Public HTTPS")) })
        }
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(value = "https://stt.example.com", onValueChange = {}, label = { Text(t("نشانی پایه", "Base URL")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = "", onValueChange = {}, label = { Text(t("مدل", "Model")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = {}) { Text(t("ذخیره پروفایل", "Save Profile")) }
                    OutlinedButton(onClick = {}) { Text(t("آزمایش اتصال", "Test connection")) }
                }
            }
        }
        SectionTitle("Language")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(selected = true, onClick = {}, label = { Text(t("خودکار", "Auto")) })
            FilterChip(selected = false, onClick = {}, label = { Text("English") })
            FilterChip(selected = false, onClick = {}, label = { Text(t("فارسی", "Persian")) })
        }
        SectionTitle("Custom Dictionary")
        Card(Modifier.fillMaxWidth()) {
            Text(t("هنوز واژه‌ای نیست.", "No terms yet."), Modifier.padding(16.dp), style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
fun OnboardingGallery() {
    ir.tipstopnetwork.tipvoice.ui.components.GlassScreen(title = t("راه‌اندازی TipVoice", "Set up TipVoice")) {
        Text(t("TipVoice حباب شناور کنار کیبورد خودت است.", "TipVoice uses a floating bubble over your normal keyboard and sends audio only to your own self-hosted server."), style = MaterialTheme.typography.bodyMedium)
        PermissionStepCard(1, "Floating Bubble Overlay", "Allows the small dictation bubble to appear over any app while you keep your normal keyboard.", true, "Grant Overlay", onAction = {})
        PermissionStepCard(2, "Accessibility Text Insertion", "Inserts dictated text into the focused text box. Never reads, stores, or sends other screen content.", false, "Open Accessibility", "Android 13+ blocked?", {}, {})
        PermissionStepCard(3, "Microphone (& Notification)", "Records 16 kHz mono audio only while you tap or hold the bubble.", false, "Grant Microphone", onAction = {})
        Button(onClick = {}, modifier = Modifier.fillMaxWidth()) { Text(t("ادامه به تنظیمات", "Continue to Settings (Configure Later)")) }
    }
}

@Preview(showBackground = true, heightDp = 900, name = "Settings")
@Composable
private fun SettingsPreview() = TipVoiceTheme { SettingsGallery() }

@Preview(showBackground = true, heightDp = 900, name = "Onboarding")
@Composable
private fun OnboardingPreview() = TipVoiceTheme { OnboardingGallery() }

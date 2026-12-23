package ir.tipstopnetwork.tipvoice.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import ir.tipstopnetwork.tipvoice.ui.components.Button
import ir.tipstopnetwork.tipvoice.ui.components.Card
import ir.tipstopnetwork.tipvoice.ui.components.DropletMark
import ir.tipstopnetwork.tipvoice.ui.components.GlassScreen
import ir.tipstopnetwork.tipvoice.ui.theme.Hd

/** Shown once after the permissions are granted: how to actually dictate. */
@Composable
fun TipScreen(onDone: () -> Unit) {
    GlassScreen(title = t("همه‌چیز آماده است", "You're all set")) {
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            DropletMark(scale = 1.5f)
        }
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                TipStep("1", t("یک کادر را انتخاب کن", "Focus a field"), t("هر برنامه‌ای را باز کن و روی یک کادر متنی بزن.", "Open any app and tap a text field."))
                TipStep("2", t("روی قطره بزن", "Tap the droplet"), t("قطرهٔ شناور شروع به گوش دادن می‌کند.", "The floating droplet starts listening."))
                TipStep("3", t("حرف بزن", "Speak"), t("وقتی تمام شد دوباره بزن تا حرف‌هایت در کادر ظاهر شوند.", "Tap again when you finish and your words appear in the field."))
            }
        }
        Button(onClick = onDone, modifier = Modifier.fillMaxWidth()) { Text(t("فهمیدم", "Got it")) }
    }
}

@Composable
private fun TipStep(number: String, title: String, body: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.Top) {
        Text(number, style = MaterialTheme.typography.titleLarge, color = Hd.colors.primary)
        Column {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(body, style = MaterialTheme.typography.bodyMedium, color = Hd.colors.textSecondary)
        }
    }
}

package ir.tipstopnetwork.tipvoice.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import ir.tipstopnetwork.tipvoice.data.Languages
import ir.tipstopnetwork.tipvoice.ui.components.Button
import ir.tipstopnetwork.tipvoice.ui.components.Card
import ir.tipstopnetwork.tipvoice.ui.components.GlassScreen
import ir.tipstopnetwork.tipvoice.ui.components.SearchField
import ir.tipstopnetwork.tipvoice.ui.theme.Hd

/** Multi-select list of dictation languages. Nothing changes until Save; back discards. */
@Composable
fun LanguagesScreen(
    selected: Set<String>,
    onSave: (Set<String>) -> Unit,
    onBack: () -> Unit,
    initialQuery: String = "",
    /** Languages to offer; an on-device profile offers only its pack's. */
    options: List<ir.tipstopnetwork.tipvoice.data.DictationLanguage> = ir.tipstopnetwork.tipvoice.data.Languages.all,
    onDevice: Boolean = false,
) {
    var draft by rememberSaveable { mutableStateOf(selected.sorted().joinToString(",")) }
    var query by rememberSaveable { mutableStateOf(initialQuery) }
    val chosen = draft.split(',').filter { it.isNotEmpty() }.toSet()
    val shown = Languages.filter(query, options)
    val changed = chosen != selected

    GlassScreen(title = t("زبان‌ها", "Languages"), onBack = onBack) {
        Text(
            t(
                "یک زبان را دستی انتخاب کن؛ فارسی پیش‌فرض است. تشخیص خودکار فارسی/ترکی در تنظیمات، اختیاری و پیش‌فرض خاموش است.",
                "Choose a language manually; Persian is the default. Automatic Persian/Azerbaijani detection is an opt-in toggle in Settings, off by default."
            ),
            style = MaterialTheme.typography.bodyMedium,
            color = Hd.colors.textSecondary,
        )
        SearchField(query, { query = it }, t("جست‌وجوی زبان‌ها", "Search languages"))
        Card(Modifier.fillMaxWidth()) {
            if (shown.isEmpty()) {
                Text(t("نتیجه‌ای پیدا نشد.", "No matches."), Modifier.padding(16.dp), color = Hd.colors.textSecondary)
            }
            shown.forEachIndexed { i, lang ->
                if (i > 0) HorizontalDivider(color = Hd.colors.divider, modifier = Modifier.padding(horizontal = 16.dp))
                val on = lang.code in chosen
                Row(
                    Modifier
                        .fillMaxWidth()
                        .toggleable(value = on, role = Role.Checkbox, onValueChange = {
                            draft = (if (it) chosen + lang.code else chosen - lang.code).sorted().joinToString(",")
                        })
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(lang.name, style = MaterialTheme.typography.titleMedium)
                        Text(lang.native, style = MaterialTheme.typography.bodySmall, color = Hd.colors.textSecondary)
                    }
                    Checkbox(
                        checked = on,
                        onCheckedChange = null,
                        colors = CheckboxDefaults.colors(checkedColor = Hd.colors.primary, checkmarkColor = Hd.colors.onAccent, uncheckedColor = Hd.colors.textTertiary),
                    )
                }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { onSave(chosen) }, enabled = changed && chosen.isNotEmpty(), modifier = Modifier.weight(1f)) { Text(t("ذخیره", "Save")) }
        }
    }
}

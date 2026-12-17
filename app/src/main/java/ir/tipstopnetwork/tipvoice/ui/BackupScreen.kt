package ir.tipstopnetwork.tipvoice.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import ir.tipstopnetwork.tipvoice.ui.components.Button
import ir.tipstopnetwork.tipvoice.ui.components.Card
import ir.tipstopnetwork.tipvoice.ui.components.GlassScreen
import ir.tipstopnetwork.tipvoice.ui.components.OutlinedButton
import ir.tipstopnetwork.tipvoice.ui.theme.Hd

/** Export and import of dictionary, snippets, profiles and settings as one JSON file. Stateless. */
@Composable
fun BackupScreen(
    message: String?,
    onExport: (includeSecrets: Boolean) -> Unit,
    onImport: (restoreSecrets: Boolean) -> Unit,
    onBack: () -> Unit,
    initialSecrets: Boolean = false,
) {
    var secrets by rememberSaveable { mutableStateOf(initialSecrets) }
    GlassScreen(title = "Export and import", onBack = onBack) {
        Text(
            "Move your dictionary, snippets, server profiles and settings to another phone with a JSON file. TipVoice has no cloud sync.",
            style = MaterialTheme.typography.bodyMedium,
            color = Hd.colors.textSecondary,
        )
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Export", style = MaterialTheme.typography.titleMedium)
                SwitchRow(
                    "Include API keys and passwords",
                    "Off by default. If on, the file contains your keys in plain text: store it somewhere private and delete it after importing.",
                    secrets,
                ) { secrets = it }
                HorizontalDivider(color = Hd.colors.divider)
                Button(onClick = { onExport(secrets) }, modifier = Modifier.fillMaxWidth()) { Text("Export to file") }
            }
        }
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Import", style = MaterialTheme.typography.titleMedium)
                Text(
                    "Words and snippets are merged with yours, matching profiles are updated, and settings in the file replace your current ones. Keys and passwords are restored only if the file contains them.",
                    style = MaterialTheme.typography.bodySmall,
                    color = Hd.colors.textSecondary,
                )
                OutlinedButton(onClick = { onImport(true) }, modifier = Modifier.fillMaxWidth()) { Text("Choose a file to import") }
            }
        }
        if (message != null) {
            Text(message, style = MaterialTheme.typography.bodyMedium, color = Hd.colors.accent)
        }
    }
}

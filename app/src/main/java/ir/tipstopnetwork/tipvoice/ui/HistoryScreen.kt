package ir.tipstopnetwork.tipvoice.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import ir.tipstopnetwork.tipvoice.data.HistoryEntry
import ir.tipstopnetwork.tipvoice.ui.components.Card
import ir.tipstopnetwork.tipvoice.ui.components.EmptyState
import ir.tipstopnetwork.tipvoice.ui.components.GlassScreen
import ir.tipstopnetwork.tipvoice.ui.components.IconButton
import ir.tipstopnetwork.tipvoice.ui.components.TextButton
import ir.tipstopnetwork.tipvoice.ui.theme.Hd
import java.text.DateFormat
import java.util.Date

/** Opt-in local history with a word count. Stateless. */
@Composable
fun HistoryScreen(
    enabled: Boolean,
    entries: List<HistoryEntry>,
    onEnabledChange: (Boolean) -> Unit,
    onCopy: (HistoryEntry) -> Unit,
    onDelete: (HistoryEntry) -> Unit,
    onClear: () -> Unit,
    onBack: () -> Unit,
) {
    val totalWords = entries.sumOf { it.words }
    GlassScreen(
        title = "History",
        onBack = onBack,
        actions = { if (entries.isNotEmpty()) TextButton(onClick = onClear) { Text("Clear all") } },
    ) {
        Card(Modifier.fillMaxWidth()) {
            SwitchRow(
                "Keep a local history",
                "Off by default. Saved only on this phone, never synced. Turning it off keeps what is saved until you clear it.",
                enabled,
                onEnabledChange,
            )
        }
        if (entries.isNotEmpty()) {
            Text(
                "$totalWords words in ${entries.size} dictations",
                style = MaterialTheme.typography.titleMedium,
                color = Hd.colors.accent,
            )
        }
        if (entries.isEmpty()) {
            EmptyState(
                if (enabled) "Nothing yet" else "History is off",
                if (enabled) "Your next dictations will appear here." else "Turn it on to keep the text you dictate, with a word count.",
            )
        } else {
            Card(Modifier.fillMaxWidth()) {
                val fmt = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT)
                entries.forEachIndexed { i, e ->
                    if (i > 0) HorizontalDivider(color = Hd.colors.divider, modifier = Modifier.padding(horizontal = 16.dp))
                    Row(
                        Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(e.text, style = MaterialTheme.typography.bodyMedium, maxLines = 4)
                            Text(
                                "${fmt.format(Date(e.timeMillis))} · ${e.words} words",
                                style = MaterialTheme.typography.labelSmall,
                                color = Hd.colors.textSecondary,
                            )
                        }
                        IconButton(onClick = { onCopy(e) }) {
                            Icon(Icons.Default.ContentCopy, contentDescription = "Copy", tint = Hd.colors.textSecondary)
                        }
                        IconButton(onClick = { onDelete(e) }) {
                            Icon(Icons.Default.Delete, contentDescription = "Delete", tint = Hd.colors.textSecondary)
                        }
                    }
                }
            }
        }
    }
}

package ir.tipstopnetwork.tipvoice.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.remember
import ir.tipstopnetwork.tipvoice.ui.t
import ir.tipstopnetwork.tipvoice.ui.theme.Hd
import ir.tipstopnetwork.tipvoice.ui.theme.HdRadius

/** Compact modal: a title, a few fields and Cancel / confirm. Real dialog window. */
@Composable
fun CompactDialog(
    title: String,
    confirmLabel: String,
    confirmEnabled: Boolean,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    imeInsets: WindowInsets = WindowInsets.ime,
    content: @Composable ColumnScope.() -> Unit,
) {
    // Drawn inside the screen (scrim + card) rather than in a separate window, so it follows the
    // screen's theme and can be rendered and tested on the JVM.
    ScrimBox(
        Modifier
            .fillMaxSize()
            .windowInsetsPadding(imeInsets)
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onDismiss)
    ) {
        Box(Modifier.clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = {})) {
            CompactDialogCard(title, confirmLabel, confirmEnabled, onConfirm, onDismiss, content)
        }
    }
}

/** The dialog surface itself (also rendered directly in screenshot tests). */
@Composable
fun CompactDialogCard(
    title: String,
    confirmLabel: String,
    confirmEnabled: Boolean,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        Modifier
            .fillMaxWidth()
            .chromeGlass(HdRadius.Large, elevation = 18.dp)
            .padding(horizontal = 20.dp, vertical = 18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(title, style = MaterialTheme.typography.titleLarge, color = Hd.colors.textPrimary)
        content()
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onDismiss) { Text(t("لغو", "Cancel")) }
            Button(onClick = onConfirm, enabled = confirmEnabled) { Text(confirmLabel) }
        }
    }
}

/** Dim backdrop used to show a dialog card inside a normal composition (screenshots). */
@Composable
fun ScrimBox(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Box(modifier.background(androidx.compose.ui.graphics.Color(0x99000000)).padding(24.dp), contentAlignment = Alignment.Center) { content() }
}

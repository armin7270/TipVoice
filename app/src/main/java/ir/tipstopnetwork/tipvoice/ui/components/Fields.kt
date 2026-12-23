package ir.tipstopnetwork.tipvoice.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import ir.tipstopnetwork.tipvoice.ui.t
import ir.tipstopnetwork.tipvoice.ui.theme.Hd
import ir.tipstopnetwork.tipvoice.ui.theme.HdRadius

@Composable
fun themedFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedTextColor = Hd.colors.textPrimary,
    unfocusedTextColor = Hd.colors.textPrimary,
    focusedBorderColor = Hd.colors.primary,
    unfocusedBorderColor = Hd.colors.divider,
    cursorColor = Hd.colors.primary,
    focusedLabelColor = Hd.colors.primary,
    unfocusedLabelColor = Hd.colors.textSecondary,
    focusedContainerColor = Color.Transparent,
    unfocusedContainerColor = Color.Transparent,
)

/** Pill search field with a leading magnifier and a clear button. */
@Composable
fun SearchField(value: String, onValueChange: (String) -> Unit, placeholder: String, modifier: Modifier = Modifier) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier.fillMaxWidth(),
        singleLine = true,
        shape = HdRadius.Pill,
        placeholder = { Text(placeholder, color = Hd.colors.textTertiary) },
        leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, tint = Hd.colors.textSecondary) },
        trailingIcon = {
            if (value.isNotEmpty()) {
                IconButton(onClick = { onValueChange("") }) {
                    Icon(Icons.Default.Clear, contentDescription = t("پاک کردن جستجو", "Clear search"), tint = Hd.colors.textSecondary)
                }
            }
        },
        colors = themedFieldColors(),
    )
}

/** Round brand-blue floating action button with a plus. */
@Composable
fun AddFab(onClick: () -> Unit, contentDescription: String) {
    val haptics = rememberHaptics()
    val interaction = androidx.compose.runtime.remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    androidx.compose.material3.FloatingActionButton(
        onClick = { haptics.press(); onClick() },
        modifier = Modifier.pressable(interaction),
        interactionSource = interaction,
        shape = androidx.compose.foundation.shape.CircleShape,
        containerColor = Hd.colors.primary,
        contentColor = Hd.colors.onAccent,
    ) {
        Icon(Icons.Default.Add, contentDescription = contentDescription, modifier = Modifier.size(26.dp))
    }
}

/** Friendly empty state: the droplet, a headline and one line of help. */
@Composable
fun EmptyState(title: String, body: String, modifier: Modifier = Modifier) {
    Column(
        modifier.fillMaxWidth().padding(vertical = 40.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        DropletMark(scale = 1.1f, alpha = 0.9f, dot = 0f, barLevels = listOf(0.15f, 0.2f, 0.25f, 0.3f, 0.25f, 0.2f, 0.15f))
        Text(title, style = MaterialTheme.typography.titleMedium, color = Hd.colors.textPrimary)
        Text(
            body,
            style = MaterialTheme.typography.bodyMedium,
            color = Hd.colors.textSecondary,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            modifier = Modifier.padding(horizontal = 24.dp),
        )
    }
}

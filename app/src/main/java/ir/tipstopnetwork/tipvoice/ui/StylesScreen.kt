package ir.tipstopnetwork.tipvoice.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import ir.tipstopnetwork.tipvoice.data.AppCategory
import ir.tipstopnetwork.tipvoice.data.KnownApps
import ir.tipstopnetwork.tipvoice.data.StyleExamples
import ir.tipstopnetwork.tipvoice.data.StyleSettings
import ir.tipstopnetwork.tipvoice.data.WritingStyle
import ir.tipstopnetwork.tipvoice.ui.components.Card
import ir.tipstopnetwork.tipvoice.ui.components.CompactDialog
import ir.tipstopnetwork.tipvoice.ui.components.GlassScreen
import ir.tipstopnetwork.tipvoice.ui.components.TextButton
import ir.tipstopnetwork.tipvoice.ui.components.themedFieldColors
import ir.tipstopnetwork.tipvoice.ui.theme.Hd
import ir.tipstopnetwork.tipvoice.ui.theme.HdRadius

/**
 * Writing style per app category. Stateless: the host persists [styles]. Nothing changes until the
 * user confirms in the picker (Cancel / Save).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun StylesScreen(
    styles: StyleSettings,
    lastDictatedApp: String?,
    onChange: (StyleSettings) -> Unit,
    onBack: () -> Unit,
    initialPicker: AppCategory? = null,
    initialAddApp: AppCategory? = null,
) {
    var picking by rememberSaveable { mutableStateOf(initialPicker) }
    var addingTo by rememberSaveable { mutableStateOf(initialAddApp) }

    Box(Modifier.fillMaxSize()) {
        GlassScreen(title = t("سبک نگارش", "Writing style"), onBack = onBack) {
            Text(
                t("انتخاب کنید دیکته در هر نوع برنامه چطور خوانده شود. سبک، حروف بزرگ و نشانه‌گذاری را تغییر می‌دهد و با روشن بودن پاک‌سازی با هوش مصنوعی، واژه‌ها را هم تنظیم می‌کند. در انگلیسی و فارسی کار می‌کند.", "Choose how dictation reads in each kind of app. Style changes capitals and punctuation, and with AI Cleanup on it also adjusts the wording. Works in English and Persian."),
                style = MaterialTheme.typography.bodyMedium,
                color = Hd.colors.textSecondary,
            )
            AppCategory.entries.forEach { category ->
                val style = styles.styleFor(category)
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(
                            Modifier.fillMaxWidth().clickable { picking = category },
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(category.label, style = MaterialTheme.typography.titleMedium)
                                Text(category.mechanic, style = MaterialTheme.typography.bodySmall, color = Hd.colors.textSecondary)
                            }
                            Text(style.label, style = MaterialTheme.typography.bodyMedium, color = Hd.colors.primary)
                        }
                        ExampleBox(StyleExamples.english(style), rtl = false)
                        if (category != AppCategory.OTHER) {
                            Text(t("اعمال می‌شود برای", "Applies to"), style = MaterialTheme.typography.labelMedium, color = Hd.colors.textSecondary)
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                KnownApps.builtInIn(category).filter { styles.customApps[it] == null }.forEach { AppChip(KnownApps.labelOf(it), null) }
                                styles.customAppsIn(category).forEach { pkg ->
                                    AppChip(KnownApps.labelOf(pkg)) { onChange(styles.withoutApp(pkg)) }
                                }
                                AppChip(t("+ افزودن برنامه", "+ Add app"), onClick = { addingTo = category })
                            }
                        } else {
                            Text(
                                t("هر برنامه‌ای که زیر دستهٔ دیگری فهرست نشده باشد.", "Every app not listed under another category."),
                                style = MaterialTheme.typography.bodySmall,
                                color = Hd.colors.textSecondary,
                            )
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                styles.customAppsIn(category).forEach { pkg ->
                                    AppChip(KnownApps.labelOf(pkg)) { onChange(styles.withoutApp(pkg)) }
                                }
                                AppChip(t("+ افزودن برنامه", "+ Add app"), onClick = { addingTo = category })
                            }
                        }
                    }
                }
            }
        }

        picking?.let { category ->
            StylePickerDialog(
                category = category,
                current = styles.styleFor(category),
                onSave = { onChange(styles.withStyle(category, it)); picking = null },
                onDismiss = { picking = null },
            )
        }
        addingTo?.let { category ->
            AddAppDialog(
                category = category,
                lastDictatedApp = lastDictatedApp,
                onAdd = { onChange(styles.withApp(it, category)); addingTo = null },
                onDismiss = { addingTo = null },
            )
        }
    }
}

@Composable
private fun ExampleBox(text: String, rtl: Boolean) {
    Box(
        Modifier.fillMaxWidth().background(Hd.colors.surfaceHigh, HdRadius.Card).padding(12.dp)
    ) {
        Text(
            text,
            style = LocalTextStyle.current.copy(textDirection = if (rtl) TextDirection.Rtl else TextDirection.Ltr),
            color = Hd.colors.textPrimary,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun AppChip(label: String, onRemove: (() -> Unit)? = null, onClick: (() -> Unit)? = null) {
    val c = Hd.colors
    Row(
        Modifier
            .border(BorderStroke(1.dp, c.divider), HdRadius.Pill)
            .let { if (onClick != null) it.clickable(onClick = onClick) else it }
            .padding(start = 12.dp, end = if (onRemove != null) 4.dp else 12.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = MaterialTheme.typography.labelLarge, color = if (onClick != null) c.accent else c.textPrimary)
        if (onRemove != null) {
            androidx.compose.material3.IconButton(onClick = onRemove, modifier = Modifier.padding(0.dp)) {
                Icon(Icons.Default.Close, contentDescription = t("حذف $label", "Remove $label"), tint = c.textSecondary)
            }
        }
    }
}

/** Radio cards with a realistic preview in English and Persian. Cancel / Save. */
@Composable
fun StylePickerDialog(category: AppCategory, current: WritingStyle, onSave: (WritingStyle) -> Unit, onDismiss: () -> Unit) {
    var selected by rememberSaveable { mutableStateOf(current) }
    CompactDialog(
        title = t("سبک ${category.label}", "${category.label} style"),
        confirmLabel = t("ذخیره", "Save"),
        confirmEnabled = true,
        onConfirm = { onSave(selected) },
        onDismiss = onDismiss,
    ) {
        Column(
            Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            WritingStyle.entries.forEach { style ->
                val isSelected = style == selected
                Row(
                    Modifier
                        .fillMaxWidth()
                        .border(BorderStroke(1.dp, if (isSelected) Hd.colors.primary else Hd.colors.divider), HdRadius.Card)
                        .selectable(selected = isSelected, role = Role.RadioButton, onClick = { selected = style })
                        .padding(10.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    RadioButton(
                        selected = isSelected,
                        onClick = null,
                        colors = RadioButtonDefaults.colors(selectedColor = Hd.colors.primary, unselectedColor = Hd.colors.textTertiary),
                    )
                    Column(Modifier.padding(start = 10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(style.label, style = MaterialTheme.typography.titleSmall)
                        Text(style.mechanic, style = MaterialTheme.typography.bodySmall, color = Hd.colors.textSecondary)
                        Text(StyleExamples.english(style), style = MaterialTheme.typography.bodySmall, color = Hd.colors.textPrimary)
                        Text(
                            StyleExamples.persian(style),
                            style = MaterialTheme.typography.bodySmall.copy(textDirection = TextDirection.Rtl),
                            color = Hd.colors.textPrimary,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
            Text(
                t("مثال‌ها برای نشان دادن هستند؛ واژه‌بندی پاک‌سازی با هوش مصنوعی به مدل شما بستگی دارد.", "Examples are illustrative; AI Cleanup wording depends on your model."),
                style = MaterialTheme.typography.labelSmall,
                color = Hd.colors.textTertiary,
            )
        }
    }
}

@Composable
fun AddAppDialog(category: AppCategory, lastDictatedApp: String?, onAdd: (String) -> Unit, onDismiss: () -> Unit) {
    var pkg by remember { mutableStateOf("") }
    val valid = KnownApps.isValidPackage(pkg.trim())
    CompactDialog(
        title = t("افزودن برنامه به ${category.label}", "Add app to ${category.label}"),
        confirmLabel = t("افزودن", "Add"),
        confirmEnabled = valid,
        onConfirm = { onAdd(pkg.trim()) },
        onDismiss = onDismiss,
    ) {
        OutlinedTextField(
            value = pkg,
            onValueChange = { pkg = it },
            label = { Text(t("نام بسته (پکیج)", "Package name")) },
            placeholder = { Text("com.example.app") },
            singleLine = true,
            isError = pkg.isNotBlank() && !valid,
            supportingText = { Text(t("TipVoice نمی‌تواند برنامه‌هایتان را فهرست کند. از برنامه‌ای که آخرین بار در آن دیکته کرده‌اید استفاده کنید یا نام بسته‌اش را تایپ کنید.", "TipVoice cannot list your apps. Use the app you last dictated into, or type its package name.")) },
            modifier = Modifier.fillMaxWidth(),
            colors = themedFieldColors(),
        )
        if (!lastDictatedApp.isNullOrBlank()) {
            TextButton(onClick = { pkg = lastDictatedApp }) { Text(t("استفاده از آخرین برنامهٔ دیکته: ${KnownApps.labelOf(lastDictatedApp)}", "Use last dictated app: ${KnownApps.labelOf(lastDictatedApp)}")) }
        }
    }
}

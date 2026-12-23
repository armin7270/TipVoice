// SPDX-License-Identifier: GPL-3.0-or-later
package ir.tipstopnetwork.tipvoice.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccessibilityNew
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material.icons.filled.Troubleshoot
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import ir.tipstopnetwork.tipvoice.ui.t
import ir.tipstopnetwork.tipvoice.ui.theme.Hd
import ir.tipstopnetwork.tipvoice.ui.theme.HdRadius

/** The five primary destinations in Armin's approved Stitch design. */
enum class PrimaryTab { SETTINGS, ACCESS, PACKS, DIAGNOSTICS, ABOUT }

/**
 * Exact Stitch page shell: 16dp page margin, 12dp card gaps, frosted bottom
 * navigation and no extra chrome. Extra legacy features live below the exact
 * first viewport or on secondary routes, never by changing this shell.
 */
@Composable
fun StitchScaffold(
    selected: PrimaryTab,
    onSelect: (PrimaryTab) -> Unit,
    modifier: Modifier = Modifier,
    scrollState: ScrollState = rememberScrollState(),
    header: @Composable () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(modifier.fillMaxSize().background(Hd.colors.background)) {
        Column(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(scrollState)
                .windowInsetsPadding(WindowInsets.statusBars)
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Spacer(Modifier.height(8.dp))
            header()
            content()
            Spacer(Modifier.height(16.dp))
        }
        StitchBottomNav(selected = selected, onSelect = onSelect)
    }
}

@Composable
fun StitchBottomNav(selected: PrimaryTab, onSelect: (PrimaryTab) -> Unit) {
    val c = Hd.colors
    Row(
        Modifier
            .fillMaxWidth()
            .shadow(10.dp, RoundedCornerShape(topStart = 0.dp, topEnd = 0.dp), clip = false, ambientColor = c.shadow.copy(alpha = if (c.isDark) 0.45f else 0.08f), spotColor = c.shadow.copy(alpha = if (c.isDark) 0.45f else 0.08f))
            .background(c.chrome)
            .border(1.dp, c.divider.copy(alpha = 0.55f))
            .windowInsetsPadding(WindowInsets.navigationBars)
            .height(72.dp)
            .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        StitchNavItem(Icons.Filled.Tune, t("تنظیمات", "Settings"), selected == PrimaryTab.SETTINGS, Modifier.weight(1f)) { onSelect(PrimaryTab.SETTINGS) }
        StitchNavItem(Icons.Filled.AccessibilityNew, t("دسترسی", "Access"), selected == PrimaryTab.ACCESS, Modifier.weight(1f)) { onSelect(PrimaryTab.ACCESS) }
        StitchNavItem(Icons.Filled.Translate, t("بسته‌ها", "Packs"), selected == PrimaryTab.PACKS, Modifier.weight(1f)) { onSelect(PrimaryTab.PACKS) }
        StitchNavItem(Icons.Filled.Troubleshoot, t("تشخیص", "Logs"), selected == PrimaryTab.DIAGNOSTICS, Modifier.weight(1f)) { onSelect(PrimaryTab.DIAGNOSTICS) }
        StitchNavItem(Icons.Filled.Info, t("درباره", "About"), selected == PrimaryTab.ABOUT, Modifier.weight(1f)) { onSelect(PrimaryTab.ABOUT) }
    }
}

@Composable
private fun StitchNavItem(
    icon: ImageVector,
    label: String,
    selected: Boolean,
    modifier: Modifier,
    onClick: () -> Unit,
) {
    val c = Hd.colors
    val interaction = remember { MutableInteractionSource() }
    Column(
        modifier
            .pressable(interaction)
            .clip(RoundedCornerShape(16.dp))
            .clickable(interaction, null, onClick = onClick)
            .padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Box(
            Modifier
                .clip(HdRadius.Pill)
                .background(if (selected) c.secondaryContainer else Color.Transparent)
                .padding(horizontal = 16.dp, vertical = 4.dp),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                icon,
                contentDescription = label,
                tint = if (selected) c.primary else c.textSecondary,
                modifier = Modifier.size(24.dp),
            )
        }
        Text(
            label,
            style = MaterialTheme.typography.labelMedium,
            color = if (selected) c.primary else c.textSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
        )
    }
}

/** Home header from the Stitch frame: disc, wordmark, subtitle and ready pill. */
@Composable
fun StitchHomeHeader(ready: Boolean) {
    Row(Modifier.fillMaxWidth().defaultMinSize(minHeight = 64.dp), verticalAlignment = Alignment.CenterVertically) {
        BrandDisc(size = 44.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text("TipVoice", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, color = Hd.colors.textPrimary)
            Text(
                t("ساخته TipsTopNetwork", "by TipsTopNetwork"),
                style = MaterialTheme.typography.bodyMedium,
                color = Hd.colors.textSecondary,
            )
        }
        StatusPill(
            text = if (ready) t("آماده", "Ready") else t("نیازمند توجه", "Needs attention"),
            container = if (ready) Hd.colors.successContainer else Hd.colors.warningContainer,
            content = if (ready) Hd.colors.onSuccessContainer else Hd.colors.onWarningContainer,
            dot = if (ready) Hd.colors.success else Hd.colors.connecting,
        )
    }
}

/** Secondary primary-tab header: title/subtitle at the start, status at the end. */
@Composable
fun StitchPageHeader(
    title: String,
    subtitle: String,
    pillText: String? = null,
    pillContainer: Color = Hd.colors.successContainer,
    pillContent: Color = Hd.colors.onSuccessContainer,
    pillDot: Color = Hd.colors.success,
) {
    Row(Modifier.fillMaxWidth().defaultMinSize(minHeight = 64.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, color = Hd.colors.textPrimary)
            Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = Hd.colors.textSecondary)
        }
        if (pillText != null) {
            Spacer(Modifier.width(12.dp))
            StatusPill(pillText, pillContainer, pillContent, pillDot)
        }
    }
}

@Composable
fun StatusPill(
    text: String,
    container: Color,
    content: Color,
    dot: Color,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier
            .clip(HdRadius.Pill)
            .background(container)
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(Modifier.size(8.dp).clip(CircleShape).background(dot))
        Text(text, style = MaterialTheme.typography.labelMedium, color = content, maxLines = 1)
    }
}

/** Small raised icon disc used at the start of Stitch cards. */
@Composable
fun IconDisc(
    icon: ImageVector,
    modifier: Modifier = Modifier,
    container: Color = Hd.colors.secondaryContainer,
    content: Color = Hd.colors.primary,
    size: androidx.compose.ui.unit.Dp = 44.dp,
) {
    Box(
        modifier
            .size(size)
            .shadow(6.dp, CircleShape, clip = false, ambientColor = Hd.colors.brandGlow.copy(alpha = 0.22f), spotColor = Hd.colors.brandGlow.copy(alpha = 0.22f))
            .clip(CircleShape)
            .background(Brush.verticalGradient(listOf(container, container.copy(alpha = 0.82f))))
            .border(1.dp, Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.35f), Color.White.copy(alpha = 0.05f))), CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = null, tint = content, modifier = Modifier.size(24.dp))
    }
}

/** Exact Stitch toggle card: icon disc, title/subtitle and switch at the end. */
@Composable
fun StitchToggleCard(
    icon: ImageVector,
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    Card(modifier.fillMaxWidth()) {
        StitchToggleRow(icon, title, subtitle, checked, onCheckedChange, enabled = enabled)
    }
}

/** Toggle row without its own card, for the grouped Stitch home card. */
@Composable
fun StitchToggleRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
        Row(
            modifier.fillMaxWidth().padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconDisc(icon)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium, color = Hd.colors.textPrimary)
                Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = Hd.colors.textSecondary)
            }
            Spacer(Modifier.width(12.dp))
            Switch(checked = checked, onCheckedChange = onCheckedChange, enabled = enabled)
        }
}

/** Small selected check used by exact language/pack cards. */
@Composable
fun SelectedCheck(selected: Boolean, modifier: Modifier = Modifier) {
    Icon(
        Icons.Filled.CheckCircle,
        contentDescription = null,
        tint = if (selected) Hd.colors.success else Hd.colors.textTertiary.copy(alpha = 0.45f),
        modifier = modifier.size(24.dp),
    )
}

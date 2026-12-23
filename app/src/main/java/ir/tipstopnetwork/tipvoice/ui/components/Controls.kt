package ir.tipstopnetwork.tipvoice.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.SliderDefaults
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.border
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.material3.Icon
import androidx.compose.foundation.layout.Spacer
import androidx.compose.material3.Text
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import ir.tipstopnetwork.tipvoice.ui.t
import ir.tipstopnetwork.tipvoice.ui.theme.Hd
import ir.tipstopnetwork.tipvoice.ui.theme.HdMotion
import ir.tipstopnetwork.tipvoice.ui.theme.HdRadius
import ir.tipstopnetwork.tipvoice.ui.theme.HdSpace
import androidx.compose.material3.Button as M3Button
import androidx.compose.material3.FilterChip as M3FilterChip
import androidx.compose.material3.IconButton as M3IconButton
import androidx.compose.material3.OutlinedButton as M3OutlinedButton
import androidx.compose.material3.Switch as M3Switch
import androidx.compose.material3.TextButton as M3TextButton

// Drop-in replacements for the Material controls with the approved Stitch look:
// raised glossy pills/discs, frosted cards, spring press scale and haptic ticks.

@Composable
fun Card(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    CompositionLocalProvider(LocalContentColor provides Hd.colors.textPrimary) {
        Column(modifier.cardSurface(HdRadius.Card), content = content)
    }
}

@Composable
fun Button(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    content: @Composable RowScope.() -> Unit,
) {
    val haptics = rememberHaptics()
    val interaction = remember { MutableInteractionSource() }
    val c = Hd.colors
    val shape = HdRadius.Pill
    Row(
        modifier
            .pressable(interaction)
            .shadow(if (enabled) 8.dp else 0.dp, shape, clip = false, ambientColor = c.brandGlow.copy(alpha = 0.35f), spotColor = c.brandGlow.copy(alpha = 0.35f))
            .clip(shape)
            .background(
                if (enabled) Brush.verticalGradient(listOf(Color(0xFF3B82F6), c.primaryContainer, c.brandDeep))
                else Brush.verticalGradient(listOf(c.surfaceHigh, c.surfaceHigh))
            )
            .border(1.dp, Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.35f), Color.White.copy(alpha = 0.08f))), shape)
            .clickable(interaction, null, enabled = enabled) { haptics.press(); onClick() }
            .defaultMinSize(minHeight = 48.dp)
            .padding(horizontal = 20.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CompositionLocalProvider(LocalContentColor provides if (enabled) c.onAccent else c.textTertiary) {
            content()
        }
    }
}

@Composable
fun OutlinedButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    content: @Composable RowScope.() -> Unit,
) {
    val haptics = rememberHaptics()
    val interaction = remember { MutableInteractionSource() }
    M3OutlinedButton(
        onClick = { haptics.press(); onClick() },
        modifier = modifier.pressable(interaction),
        enabled = enabled,
        shape = HdRadius.Pill,
        interactionSource = interaction,
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
        border = BorderStroke(1.dp, Hd.colors.divider),
        colors = ButtonDefaults.outlinedButtonColors(
            containerColor = Hd.colors.surface,
            contentColor = Hd.colors.textPrimary,
            disabledContentColor = Hd.colors.textTertiary,
        ),
        content = content,
    )
}

@Composable
fun TextButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    content: @Composable RowScope.() -> Unit,
) {
    val haptics = rememberHaptics()
    val interaction = remember { MutableInteractionSource() }
    M3TextButton(
        onClick = { haptics.tick(); onClick() },
        modifier = modifier.pressable(interaction),
        enabled = enabled,
        shape = HdRadius.Pill,
        interactionSource = interaction,
        colors = ButtonDefaults.textButtonColors(
            contentColor = Hd.colors.textPrimary,
            disabledContentColor = Hd.colors.textTertiary,
        ),
        content = content,
    )
}

@Composable
fun IconButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val haptics = rememberHaptics()
    val interaction = remember { MutableInteractionSource() }
    M3IconButton(
        onClick = { haptics.tick(); onClick() },
        modifier = modifier.pressable(interaction, 0.9f),
        interactionSource = interaction,
        content = content,
    )
}

@Composable
fun Switch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val haptics = rememberHaptics()
    val c = Hd.colors
    M3Switch(
        checked = checked,
        onCheckedChange = { haptics.tick(); onCheckedChange(it) },
        modifier = modifier,
        enabled = enabled,
        colors = SwitchDefaults.colors(
            checkedThumbColor = c.onAccent,
            checkedTrackColor = c.primaryContainer,
            checkedBorderColor = c.primaryContainer,
            uncheckedThumbColor = Color.White,
            uncheckedTrackColor = if (c.isDark) Color(0xFF3A3F4B) else Color(0xFFD1D5DB),
            uncheckedBorderColor = if (c.isDark) Color(0xFF3A3F4B) else Color(0xFFD1D5DB),
        ),
    )
}

@Composable
fun FilterChip(
    selected: Boolean,
    onClick: () -> Unit,
    label: @Composable () -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptics = rememberHaptics()
    val c = Hd.colors
    M3FilterChip(
        selected = selected,
        onClick = { haptics.tick(); onClick() },
        label = label,
        modifier = modifier,
        shape = HdRadius.Pill,
        colors = FilterChipDefaults.filterChipColors(
            containerColor = c.surface,
            labelColor = c.textSecondary,
            selectedContainerColor = c.primaryContainer,
            selectedLabelColor = c.onAccent,
        ),
        border = FilterChipDefaults.filterChipBorder(
            enabled = true,
            selected = selected,
            borderColor = c.divider,
            selectedBorderColor = c.primaryContainer,
        ),
    )
}

/** Section heading with the Scrollback look: small, medium weight, secondary color. */
@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        modifier = modifier.padding(top = HdSpace.s, start = HdSpace.xs),
        style = MaterialTheme.typography.headlineSmall,
        color = Hd.colors.textPrimary,
    )
}

/**
 * Standard screen: One UI style large title that scrolls away and hands over to a compact glass
 * bar with a fade-and-slide. [actions] sit in both states.
 */
@Composable
fun GlassScreen(
    title: String,
    modifier: Modifier = Modifier,
    scrollState: ScrollState = rememberScrollState(),
    onBack: (() -> Unit)? = null,
    floatingAction: (@Composable () -> Unit)? = null,
    subtitle: String? = null,
    actions: @Composable RowScope.() -> Unit = {},
    content: @Composable ColumnScope.() -> Unit,
) {
    CompositionLocalProvider(LocalContentColor provides Hd.colors.textPrimary) {
        Box(modifier.fillMaxSize().background(Hd.colors.background)) {
            Column(
                Modifier
                    .fillMaxSize()
                    .verticalScroll(scrollState)
                    .windowInsetsPadding(WindowInsets.statusBars)
                    .padding(horizontal = HdSpace.screenH),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 4.dp).defaultMinSize(minHeight = 56.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (onBack != null) {
                        BackButton(onBack)
                        Spacer(Modifier.width(4.dp))
                    }
                    Column(Modifier.weight(1f)) {
                        Text(
                            title,
                            style = MaterialTheme.typography.headlineSmall,
                            color = Hd.colors.textPrimary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (subtitle != null) {
                            Text(
                                subtitle,
                                style = MaterialTheme.typography.bodyMedium,
                                color = Hd.colors.textSecondary,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    actions()
                }
                content()
                Box(Modifier.height(28.dp))
            }
            if (floatingAction != null) {
                Box(
                    Modifier
                        .align(Alignment.BottomEnd)
                        .windowInsetsPadding(WindowInsets.navigationBars)
                        .padding(HdSpace.xl)
                ) { floatingAction() }
            }
        }
    }
}

@Composable
fun BackButton(onBack: () -> Unit, modifier: Modifier = Modifier) {
    IconButton(onClick = onBack, modifier = modifier) {
        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = t("بازگشت", "Back"), tint = Hd.colors.textPrimary)
    }
}

/** Themed slider: brand-blue active track and thumb on a quiet inactive track. */
@Composable
fun Slider(
    value: Float,
    onValueChange: (Float) -> Unit,
    valueRange: ClosedFloatingPointRange<Float>,
    modifier: Modifier = Modifier,
    steps: Int = 0,
    onValueChangeFinished: (() -> Unit)? = null,
) {
    val c = Hd.colors
    androidx.compose.material3.Slider(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier,
        valueRange = valueRange,
        steps = steps,
        onValueChangeFinished = onValueChangeFinished,
        colors = SliderDefaults.colors(
            thumbColor = Color.White,
            activeTrackColor = c.primaryContainer,
            inactiveTrackColor = if (c.isDark) Color(0xFF3A3F4B) else Color(0xFFD1D5DB),
            activeTickColor = c.onAccent,
            inactiveTickColor = c.textTertiary,
        ),
    )
}

/** A tappable settings row with a title, a one-line explanation and a trailing chevron or value. */
@Composable
fun NavRow(
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    trailing: String? = null,
) {
    val haptics = rememberHaptics()
    Row(
        modifier
            .fillMaxWidth()
            .clickable { haptics.tick(); onClick() }
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = Hd.colors.textPrimary)
            Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = Hd.colors.textSecondary)
        }
        if (trailing != null) {
            Text(trailing, style = MaterialTheme.typography.bodyMedium, color = Hd.colors.primary)
            Spacer(Modifier.width(4.dp))
        }
        Icon(
            Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = null,
            tint = Hd.colors.textTertiary,
        )
    }
}

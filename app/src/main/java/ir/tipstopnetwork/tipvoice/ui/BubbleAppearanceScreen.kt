package ir.tipstopnetwork.tipvoice.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import ir.tipstopnetwork.tipvoice.data.BubbleAppearance
import ir.tipstopnetwork.tipvoice.ui.components.Card
import ir.tipstopnetwork.tipvoice.ui.components.DropletMark
import ir.tipstopnetwork.tipvoice.ui.components.GlassScreen
import ir.tipstopnetwork.tipvoice.ui.components.Slider
import ir.tipstopnetwork.tipvoice.ui.components.Switch
import ir.tipstopnetwork.tipvoice.ui.components.TextButton
import ir.tipstopnetwork.tipvoice.ui.theme.Hd
import ir.tipstopnetwork.tipvoice.ui.theme.HdRadius
import ir.tipstopnetwork.tipvoice.ui.theme.HdSpace
import androidx.compose.foundation.background
import androidx.compose.ui.draw.clip as drawClip

/**
 * Size, opacity and shrink-to-dot, with a live preview of the droplet. Stateless: the host owns
 * [appearance] and persists changes; sliders update the preview instantly and commit on release.
 */
@Composable
fun BubbleAppearanceScreen(
    appearance: BubbleAppearance,
    onChange: (BubbleAppearance) -> Unit,
    onBack: () -> Unit,
) {
    var size by remember(appearance.sizePercent) { mutableFloatStateOf(appearance.sizePercent.toFloat()) }
    var opacity by remember(appearance.opacityPercent) { mutableFloatStateOf(appearance.opacityPercent.toFloat()) }
    val live = appearance.copy(sizePercent = size.toInt(), opacityPercent = opacity.toInt()).sanitized()

    GlassScreen(
        title = t("ظاهر حباب", "Bubble appearance"),
        onBack = onBack,
        actions = {
            TextButton(onClick = { onChange(BubbleAppearance()) }) { Text(t("بازنشانی", "Reset")) }
        }
    ) {
        BubblePreviewCard(live)

        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                SliderRow(
                    label = t("اندازه", "Size"),
                    valueText = "${size.toInt()}%",
                    value = size,
                    range = BubbleAppearance.MIN_SIZE.toFloat()..BubbleAppearance.MAX_SIZE.toFloat(),
                    onValue = { size = it },
                    onFinished = { onChange(live) }
                )
                SliderRow(
                    label = t("شفافیت", "Opacity"),
                    valueText = "${opacity.toInt()}%",
                    value = opacity,
                    range = BubbleAppearance.MIN_OPACITY.toFloat()..BubbleAppearance.MAX_OPACITY.toFloat(),
                    onValue = { opacity = it },
                    onFinished = { onChange(live) }
                )
                Text(
                    t("شفافیت وقتی حباب بی‌کار است اعمال می‌شود. هنگام ضبط کاملاً مات است تا همیشه وضعیت را ببینی.", "Opacity applies while the bubble is idle. It is fully opaque while recording so you can always see the state."),
                    style = MaterialTheme.typography.bodySmall,
                    color = Hd.colors.textSecondary
                )
            }
        }

        Card(Modifier.fillMaxWidth()) {
            Row(
                Modifier.fillMaxWidth().padding(16.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f).padding(end = 12.dp)) {
                    Text(t("کوچک‌شدن به نقطه هنگام بی‌کاری", "Shrink to a dot when idle"), style = MaterialTheme.typography.titleMedium)
                    Text(
                        t("بعد از مکثی کوتاه، قطره به نقطه‌ای کوچک تبدیل می‌شود. لمسش کن تا دوباره بزرگ شود.", "After a short pause the droplet becomes a small dot. Touch it and it grows back."),
                        style = MaterialTheme.typography.bodySmall,
                        color = Hd.colors.textSecondary
                    )
                }
                Switch(
                    checked = appearance.shrinkWhenIdle,
                    onCheckedChange = { onChange(live.copy(shrinkWhenIdle = it)) }
                )
            }
        }
    }
}

@Composable
private fun SliderRow(
    label: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onValue: (Float) -> Unit,
    onFinished: () -> Unit,
) {
    Column {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, style = MaterialTheme.typography.titleMedium)
            Text(valueText, style = MaterialTheme.typography.bodyMedium, color = Hd.colors.primary)
        }
        Slider(value = value, onValueChange = onValue, valueRange = range, onValueChangeFinished = onFinished)
    }
}

/** Shows the droplet as it looks when active and when idle, with the current settings applied. */
@Composable
fun BubblePreviewCard(appearance: BubbleAppearance, modifier: Modifier = Modifier) {
    val dot by animateFloatAsState(if (appearance.shrinkWhenIdle) 1f else 0f, tween(260), label = "dot")
    Card(modifier.fillMaxWidth()) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(190.dp)
                .padding(HdSpace.m)
                .drawClip(HdRadius.Card)
                .background(Hd.colors.surfaceHigh),
            contentAlignment = Alignment.Center
        ) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                PreviewColumn(t("فعال", "Active")) {
                    DropletMark(
                        scale = appearance.sizeScale,
                        alpha = 1f,
                        barLevels = listOf(0.3f, 0.55f, 0.8f, 1f, 0.8f, 0.55f, 0.3f)
                    )
                }
                PreviewColumn(t("بی‌کار", "Idle")) {
                    DropletMark(scale = appearance.sizeScale, alpha = appearance.idleOpacity, dot = dot)
                }
            }
        }
    }
}

@Composable
private fun PreviewColumn(label: String, content: @Composable () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(Modifier.height(110.dp), contentAlignment = Alignment.Center) { content() }
        Text(label, style = MaterialTheme.typography.labelMedium, color = Hd.colors.textSecondary)
    }
}

package ir.tipstopnetwork.tipvoice.ui.components

import android.os.Build
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import ir.tipstopnetwork.tipvoice.ui.theme.Hd
import ir.tipstopnetwork.tipvoice.ui.theme.HdGlass
import ir.tipstopnetwork.tipvoice.ui.theme.HdMotion

/**
 * Stitch frosted-glass surface: translucent fill, 1dp specular top border and
 * layered soft shadow. No backdrop-blur dependency; the fill stays readable.
 */
@Composable
fun Modifier.glass(
    shape: Shape,
    elevation: Dp = HdGlass.shadow,
    fill: Color = Hd.colors.glassFill,
): Modifier {
    val c = Hd.colors
    val border = Brush.verticalGradient(listOf(c.glassBorderTop, c.glassBorderBottom))
    return this
        .shadow(elevation, shape, clip = false, ambientColor = c.shadow.copy(alpha = if (c.isDark) 0.45f else 0.08f), spotColor = c.shadow.copy(alpha = if (c.isDark) 0.45f else 0.08f))
        .clip(shape)
        .background(fill)
        .border(HdGlass.border, border, shape)
}

/** Fixed near-opaque chrome surface (top bar, menus): same look over any content. */
@Composable
fun Modifier.chromeGlass(shape: Shape, elevation: Dp = HdGlass.shadow): Modifier {
    val c = Hd.colors
    val border = Brush.verticalGradient(listOf(c.glassBorderTop, c.glassBorderBottom))
    return this
        .shadow(elevation, shape, clip = false, ambientColor = c.shadow.copy(alpha = if (c.isDark) 0.45f else 0.08f), spotColor = c.shadow.copy(alpha = if (c.isDark) 0.45f else 0.08f))
        .clip(shape)
        .background(c.chrome)
        .border(HdGlass.border, border, shape)
}

/** Card surface used for grouped settings: solid surface, hairline gradient border. */
@Composable
fun Modifier.cardSurface(shape: Shape): Modifier {
    val c = Hd.colors
    val border = Brush.verticalGradient(listOf(c.glassBorderTop, c.glassBorderBottom))
    return this
        .shadow(if (c.isDark) 10.dp else 8.dp, shape, clip = false, ambientColor = c.shadow.copy(alpha = if (c.isDark) 0.45f else 0.08f), spotColor = c.shadow.copy(alpha = if (c.isDark) 0.45f else 0.08f))
        .clip(shape)
        .background(c.surface)
        .border(HdGlass.border, border, shape)
}

/** Haptic ticks (Telegram-like). Newer constants are guarded by API level (minSdk 26). */
@Stable
class Haptics(private val view: View) {
    fun tick() { view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK) }
    fun press() { view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP) }
    fun confirm() {
        view.performHapticFeedback(
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) HapticFeedbackConstants.CONFIRM
            else HapticFeedbackConstants.KEYBOARD_TAP
        )
    }
    fun reject() {
        view.performHapticFeedback(
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) HapticFeedbackConstants.REJECT
            else HapticFeedbackConstants.LONG_PRESS
        )
    }
}

@Composable
fun rememberHaptics(): Haptics {
    val view = LocalView.current
    return remember(view) { Haptics(view) }
}

/** Spring scale-down while pressed. */
@Composable
fun Modifier.pressable(
    interaction: MutableInteractionSource,
    pressedScale: Float = HdMotion.PRESS_SCALE,
): Modifier {
    val pressed by interaction.collectIsPressedAsState()
    val s by animateFloatAsState(if (pressed) pressedScale else 1f, HdMotion.spring(), label = "press")
    return this.scale(s)
}

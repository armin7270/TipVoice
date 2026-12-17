package ir.tipstopnetwork.tipvoice.ui.theme

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/**
 * TipVoice design tokens: the single TipsTopNetwork brand language. Icy-blue double peak
 * (#9BE7FB->#35B6E9 small, #FFFFFF->#C9EFFF large, glow #38BDF8) on deep brand blue
 * (#0B2A5B->#071A3A), mild Liquid Glass surfaces, 20dp card radius, light and dark
 * palettes that follow the system. No second logo, no icon fonts.
 */
@Immutable
class HdColors(
    val isDark: Boolean,
    val background: Color,
    val surface: Color,
    val surfaceHigh: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val textTertiary: Color,
    val divider: Color,
    val accent: Color,
    val onAccent: Color,
    val danger: Color,
    val success: Color,
    val glassFill: Color,
    val glassBorderTop: Color,
    val glassBorderBottom: Color,
    /** Near-opaque fixed surface for persistent chrome (top bar, bubble menu). */
    val chrome: Color,
    val shadow: Color,
    /** Amber "connecting / recording" state color. */
    val connecting: Color = Color(0xFFF59E0B),
    /** Deep brand blue (logo tile / bubble gradient foot). */
    val brandDeep: Color = Color(0xFF0B2A5B),
    /** Icy glow / ring color of the double peak. */
    val brandGlow: Color = Color(0xFF38BDF8),
) {
    companion object {
        val Dark = HdColors(
            isDark = true,
            background = Color(0xFF0A1F44),
            surface = Color(0xFF163468),
            surfaceHigh = Color(0xFF26508F),
            textPrimary = Color(0xFFE8EEF7),
            textSecondary = Color(0xFF8CA3BF),
            textTertiary = Color(0xFF5F7794),
            divider = Color(0x1FE8EEF7),
            accent = Color(0xFF2196F3),
            onAccent = Color(0xFFFFFFFF),
            danger = Color(0xFFFF3344),
            success = Color(0xFF22C55E),
            glassFill = Color(0xCC163468),
            glassBorderTop = Color(0x4038BDF8),
            glassBorderBottom = Color(0x1438BDF8),
            chrome = Color(0xF0163468),
            shadow = Color(0xFF071A3A),
            connecting = Color(0xFFF59E0B),
        )
        val Light = HdColors(
            isDark = false,
            background = Color(0xFFF6F8FB),
            surface = Color(0xFFFFFFFF),
            surfaceHigh = Color(0xFFE8EEF7),
            textPrimary = Color(0xFF0E1A2B),
            textSecondary = Color(0xFF5B718C),
            textTertiary = Color(0xFF8CA3BF),
            divider = Color(0x1A0E1A2B),
            accent = Color(0xFF2196F3),
            onAccent = Color(0xFFFFFFFF),
            danger = Color(0xFFFF3344),
            success = Color(0xFF16A34A),
            glassFill = Color(0xCCFFFFFF),
            glassBorderTop = Color(0xFFFFFFFF),
            glassBorderBottom = Color(0x1A2196F3),
            chrome = Color(0xF0FFFFFF),
            shadow = Color(0xFF0B2A5B),
            connecting = Color(0xFFF59E0B),
        )
    }
}

val LocalHdColors = staticCompositionLocalOf { HdColors.Dark }

object HdRadius {
    val Small = RoundedCornerShape(14.dp)
    val Card = RoundedCornerShape(20.dp)
    val Large = RoundedCornerShape(24.dp)
    val Sheet = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
    val Pill = RoundedCornerShape(percent = 50)
}

object HdSpace {
    val xs = 4.dp
    val s = 8.dp
    val m = 12.dp
    val l = 16.dp
    val xl = 24.dp
    val xxl = 32.dp
    val screenH = 20.dp
}

object HdGlass {
    val border = 1.dp
    val shadow = 14.dp
}

object HdMotion {
    /** Telegram-like: quick, slightly bouncy. */
    fun <T> spring() = spring<T>(dampingRatio = 0.78f, stiffness = 420f)
    fun <T> gentle() = spring<T>(
        dampingRatio = Spring.DampingRatioNoBouncy,
        stiffness = Spring.StiffnessMediumLow,
    )

    const val PRESS_SCALE = 0.96f
}

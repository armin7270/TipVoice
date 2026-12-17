package ir.tipstopnetwork.tipvoice.ui.theme

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/**
 * TipVoice design tokens. Same design language as the Scrollback app (calm surfaces,
 * glass chrome, big radii, springy motion), but with a light and a dark palette that follow
 * the system, and an aqua accent taken from the droplet icon rather than a near-monochrome one.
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
) {
    companion object {
        val Dark = HdColors(
            isDark = true,
            background = Color(0xFF0F0F11),
            surface = Color(0xFF17171A),
            surfaceHigh = Color(0xFF212125),
            textPrimary = Color(0xFFF2F2F3),
            textSecondary = Color(0xFFA0A0A6),
            textTertiary = Color(0xFF66666C),
            divider = Color(0x1FFFFFFF),
            // Brighter stop of the droplet glass, so the accent holds up on charcoal.
            accent = Color(0xFF7FE0CC),
            onAccent = Color(0xFF0F0F11),
            danger = Color(0xFFFF5A52),
            success = Color(0xFF3DD68C),
            glassFill = Color(0x1FFFFFFF),
            glassBorderTop = Color(0x33FFFFFF),
            glassBorderBottom = Color(0x0DFFFFFF),
            chrome = Color(0xF01A1A1D),
            shadow = Color.Black,
        )
        val Light = HdColors(
            isDark = false,
            background = Color(0xFFF6F6F7),
            surface = Color(0xFFFFFFFF),
            surfaceHigh = Color(0xFFECECEE),
            textPrimary = Color(0xFF111113),
            textSecondary = Color(0xFF5E5E64),
            textTertiary = Color(0xFF9A9AA0),
            divider = Color(0x1A000000),
            // Deeper stop of the droplet glass, so the button is visible on cream and
            // dark label text meets WCAG AA (6.3:1). White-on-this-aqua would fail AA.
            accent = Color(0xFF2FA791),
            onAccent = Color(0xFF0F0F11),
            danger = Color(0xFFD92D20),
            success = Color(0xFF1A9E62),
            glassFill = Color(0x99FFFFFF),
            glassBorderTop = Color(0xCCFFFFFF),
            glassBorderBottom = Color(0x14000000),
            chrome = Color(0xF0FFFFFF),
            shadow = Color(0xFF1B1B1F),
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

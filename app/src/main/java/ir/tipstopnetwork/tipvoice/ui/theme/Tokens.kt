package ir.tipstopnetwork.tipvoice.ui.theme

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/**
 * TipVoice design tokens from Armin's approved Stitch export (0.1.30): tactile
 * frosted-glass cards, raised glossy blue discs/pills and a gentle blue halo.
 * Light is clean #F4F5F7; dark is charcoal #16181D. Persian RTL is default and
 * English mirrors the same hierarchy. The unified TipsTopNetwork peak remains
 * the only logo mark.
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
    val brandGlow: Color = Color(0xFF3B82F6),
    val primary: Color = accent,
    val primaryContainer: Color = Color(0xFF2563EB),
    val onPrimaryContainer: Color = Color(0xFFFFFFFF),
    val secondaryContainer: Color = surfaceHigh,
    val onSecondaryContainer: Color = textPrimary,
    val successContainer: Color = surfaceHigh,
    val onSuccessContainer: Color = success,
    val warningContainer: Color = surfaceHigh,
    val onWarningContainer: Color = connecting,
    val errorContainer: Color = surfaceHigh,
    val onErrorContainer: Color = danger,
    val outline: Color = textTertiary,
) {
    companion object {
        val Dark = HdColors(
            isDark = true,
            background = Color(0xFF16181D),
            surface = Color(0xFF1E2028),
            surfaceHigh = Color(0xFF2E323C),
            textPrimary = Color(0xFFF3F4F6),
            textSecondary = Color(0xFF9CA3AF),
            textTertiary = Color(0xFF6B7280),
            divider = Color(0xFF374151),
            accent = Color(0xFF2563EB),
            onAccent = Color(0xFFFFFFFF),
            danger = Color(0xFFF87171),
            success = Color(0xFF34D399),
            glassFill = Color(0xE61E2028),
            glassBorderTop = Color(0x1AFFFFFF),
            glassBorderBottom = Color(0x0DFFFFFF),
            chrome = Color(0xF216181D),
            shadow = Color(0xFF000000),
            connecting = Color(0xFFFBBF24),
            brandDeep = Color(0xFF004AC6),
            brandGlow = Color(0xFF3B82F6),
            primary = Color(0xFF60A5FA),
            primaryContainer = Color(0xFF2563EB),
            onPrimaryContainer = Color(0xFFFFFFFF),
            secondaryContainer = Color(0xFF1E3A8A),
            onSecondaryContainer = Color(0xFFDBEAFE),
            successContainer = Color(0xFF064E3B),
            onSuccessContainer = Color(0xFFD1FAE5),
            warningContainer = Color(0xFF78350F),
            onWarningContainer = Color(0xFFFEF3C7),
            errorContainer = Color(0xFF7F1D1D),
            onErrorContainer = Color(0xFFFEE2E2),
            outline = Color(0xFF6B7280),
        )
        val Light = HdColors(
            isDark = false,
            background = Color(0xFFF4F5F7),
            surface = Color(0xFFFFFFFF),
            surfaceHigh = Color(0xFFECEEF2),
            textPrimary = Color(0xFF111827),
            textSecondary = Color(0xFF4B5563),
            textTertiary = Color(0xFF6B7280),
            divider = Color(0xFFD1D5DB),
            accent = Color(0xFF2563EB),
            onAccent = Color(0xFFFFFFFF),
            danger = Color(0xFFBA1A1A),
            success = Color(0xFF047857),
            glassFill = Color(0xE6FFFFFF),
            glassBorderTop = Color(0x99FFFFFF),
            glassBorderBottom = Color(0x1A111827),
            chrome = Color(0xF2F4F5F7),
            shadow = Color(0xFF0F172A),
            connecting = Color(0xFFB45309),
            brandDeep = Color(0xFF004AC6),
            brandGlow = Color(0xFF3B82F6),
            primary = Color(0xFF004AC6),
            primaryContainer = Color(0xFF2563EB),
            onPrimaryContainer = Color(0xFFFFFFFF),
            secondaryContainer = Color(0xFFE0E7FF),
            onSecondaryContainer = Color(0xFF1E3A8A),
            successContainer = Color(0xFFD1FAE5),
            onSuccessContainer = Color(0xFF065F46),
            warningContainer = Color(0xFFFEF3C7),
            onWarningContainer = Color(0xFF92400E),
            errorContainer = Color(0xFFFEE2E2),
            onErrorContainer = Color(0xFF991B1B),
            outline = Color(0xFF6B7280),
        )
    }
}

val LocalHdColors = staticCompositionLocalOf { HdColors.Dark }

object HdRadius {
    val Small = RoundedCornerShape(12.dp)
    val Card = RoundedCornerShape(24.dp)
    val Large = RoundedCornerShape(28.dp)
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
    val screenH = 16.dp
}

object HdGlass {
    val border = 1.dp
    val shadow = 8.dp
}

object HdMotion {
    /** Telegram-like: quick, slightly bouncy. */
    fun <T> spring() = spring<T>(dampingRatio = 0.78f, stiffness = 420f)
    fun <T> gentle() = spring<T>(
        dampingRatio = Spring.DampingRatioNoBouncy,
        stiffness = Spring.StiffnessMediumLow,
    )

    const val PRESS_SCALE = 0.97f
}

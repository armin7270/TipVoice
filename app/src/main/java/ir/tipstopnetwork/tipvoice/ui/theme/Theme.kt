package ir.tipstopnetwork.tipvoice.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.shape.RoundedCornerShape

/**
 * Brand typography: Rubik first for Latin, Vazirmatn as the Persian fallback
 * (same weights, listed after Rubik so Latin glyphs resolve to Rubik).
 */
private val Sans = FontFamily(
    Font(ir.tipstopnetwork.tipvoice.R.font.rubik_regular, FontWeight.Normal),
    Font(ir.tipstopnetwork.tipvoice.R.font.rubik_medium, FontWeight.Medium),
    Font(ir.tipstopnetwork.tipvoice.R.font.rubik_semibold, FontWeight.SemiBold),
    Font(ir.tipstopnetwork.tipvoice.R.font.rubik_bold, FontWeight.Bold),
    Font(ir.tipstopnetwork.tipvoice.R.font.vazirmatn_ui_fd_regular, FontWeight.Normal),
    Font(ir.tipstopnetwork.tipvoice.R.font.vazirmatn_ui_fd_medium, FontWeight.Medium),
    Font(ir.tipstopnetwork.tipvoice.R.font.vazirmatn_ui_fd_semibold, FontWeight.SemiBold),
    Font(ir.tipstopnetwork.tipvoice.R.font.vazirmatn_ui_fd_bold, FontWeight.Bold),
)

private val HdTypography = Typography(
    displaySmall = TextStyle(fontFamily = Sans, fontWeight = FontWeight.SemiBold, fontSize = 34.sp, lineHeight = 40.sp, letterSpacing = (-0.02).em),
    headlineMedium = TextStyle(fontFamily = Sans, fontWeight = FontWeight.SemiBold, fontSize = 28.sp, lineHeight = 34.sp, letterSpacing = (-0.015).em),
    headlineSmall = TextStyle(fontFamily = Sans, fontWeight = FontWeight.SemiBold, fontSize = 22.sp, lineHeight = 28.sp),
    titleLarge = TextStyle(fontFamily = Sans, fontWeight = FontWeight.SemiBold, fontSize = 20.sp, lineHeight = 26.sp),
    titleMedium = TextStyle(fontFamily = Sans, fontWeight = FontWeight.Medium, fontSize = 16.sp, lineHeight = 22.sp),
    titleSmall = TextStyle(fontFamily = Sans, fontWeight = FontWeight.Medium, fontSize = 14.sp, lineHeight = 20.sp),
    bodyLarge = TextStyle(fontFamily = Sans, fontWeight = FontWeight.Normal, fontSize = 16.sp, lineHeight = 24.sp),
    bodyMedium = TextStyle(fontFamily = Sans, fontWeight = FontWeight.Normal, fontSize = 14.sp, lineHeight = 20.sp),
    bodySmall = TextStyle(fontFamily = Sans, fontWeight = FontWeight.Normal, fontSize = 12.sp, lineHeight = 16.sp),
    labelLarge = TextStyle(fontFamily = Sans, fontWeight = FontWeight.Medium, fontSize = 14.sp, lineHeight = 20.sp),
    labelMedium = TextStyle(fontFamily = Sans, fontWeight = FontWeight.Medium, fontSize = 12.sp, lineHeight = 16.sp),
    labelSmall = TextStyle(fontFamily = Sans, fontWeight = FontWeight.Medium, fontSize = 11.sp, lineHeight = 14.sp, letterSpacing = 0.02.em),
)

private val HdShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(14.dp),
    medium = RoundedCornerShape(20.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

private fun HdColors.toScheme(): ColorScheme {
    val c = this
    return if (isDark) {
        darkColorScheme(
            primary = c.accent, onPrimary = c.onAccent,
            primaryContainer = c.surfaceHigh, onPrimaryContainer = c.textPrimary,
            secondary = c.textSecondary, onSecondary = c.background,
            secondaryContainer = c.surfaceHigh, onSecondaryContainer = c.textPrimary,
            tertiary = c.success,
            background = c.background, onBackground = c.textPrimary,
            surface = c.background, onSurface = c.textPrimary,
            surfaceVariant = c.surfaceHigh, onSurfaceVariant = c.textSecondary,
            surfaceContainerLowest = c.background, surfaceContainerLow = c.surface,
            surfaceContainer = c.surface, surfaceContainerHigh = c.surfaceHigh,
            surfaceContainerHighest = c.surfaceHigh,
            outline = c.textTertiary, outlineVariant = c.divider, error = c.danger,
        )
    } else {
        lightColorScheme(
            primary = c.accent, onPrimary = c.onAccent,
            primaryContainer = c.surfaceHigh, onPrimaryContainer = c.textPrimary,
            secondary = c.textSecondary, onSecondary = c.background,
            secondaryContainer = c.surfaceHigh, onSecondaryContainer = c.textPrimary,
            tertiary = c.success,
            background = c.background, onBackground = c.textPrimary,
            surface = c.background, onSurface = c.textPrimary,
            surfaceVariant = c.surfaceHigh, onSurfaceVariant = c.textSecondary,
            surfaceContainerLowest = c.background, surfaceContainerLow = c.surface,
            surfaceContainer = c.surface, surfaceContainerHigh = c.surfaceHigh,
            surfaceContainerHighest = c.surfaceHigh,
            outline = c.textTertiary, outlineVariant = c.divider, error = c.danger,
        )
    }
}

/**
 * Follows the system light/dark setting. Material You dynamic color is supported but off by default
 * so the TipsTopNetwork brand palette is what you see; flip [dynamicColor] to try it.
 */
@Composable
fun TipVoiceTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit
) {
    val hd = if (darkTheme) HdColors.Dark else HdColors.Light
    val context = LocalContext.current
    val scheme = if (dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
    } else {
        hd.toScheme()
    }
    CompositionLocalProvider(LocalHdColors provides hd) {
        MaterialTheme(colorScheme = scheme, typography = HdTypography, shapes = HdShapes, content = content)
    }
}

object Hd {
    val colors: HdColors
        @Composable get() = LocalHdColors.current
}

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
import androidx.compose.ui.graphics.Color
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
 * Stitch typography: Vazirmatn for Persian and English alike. The bundled
 * Farsi-digit face keeps numerals in the same visual language in both modes.
 */
private val Sans = FontFamily(
    Font(ir.tipstopnetwork.tipvoice.R.font.vazirmatn_ui_fd_regular, FontWeight.Normal),
    Font(ir.tipstopnetwork.tipvoice.R.font.vazirmatn_ui_fd_medium, FontWeight.Medium),
    Font(ir.tipstopnetwork.tipvoice.R.font.vazirmatn_ui_fd_semibold, FontWeight.SemiBold),
    Font(ir.tipstopnetwork.tipvoice.R.font.vazirmatn_ui_fd_bold, FontWeight.Bold),
    Font(ir.tipstopnetwork.tipvoice.R.font.vazirmatn_ui_fd_bold, FontWeight.ExtraBold),
)

private val HdTypography = Typography(
    displayLarge = TextStyle(fontFamily = Sans, fontWeight = FontWeight.ExtraBold, fontSize = 36.sp, lineHeight = 44.sp, letterSpacing = (-0.25).sp),
    displayMedium = TextStyle(fontFamily = Sans, fontWeight = FontWeight.ExtraBold, fontSize = 28.sp, lineHeight = 36.sp),
    displaySmall = TextStyle(fontFamily = Sans, fontWeight = FontWeight.Bold, fontSize = 28.sp, lineHeight = 36.sp),
    headlineLarge = TextStyle(fontFamily = Sans, fontWeight = FontWeight.Bold, fontSize = 24.sp, lineHeight = 32.sp),
    headlineMedium = TextStyle(fontFamily = Sans, fontWeight = FontWeight.Bold, fontSize = 24.sp, lineHeight = 32.sp),
    headlineSmall = TextStyle(fontFamily = Sans, fontWeight = FontWeight.Bold, fontSize = 20.sp, lineHeight = 28.sp),
    titleLarge = TextStyle(fontFamily = Sans, fontWeight = FontWeight.Bold, fontSize = 18.sp, lineHeight = 26.sp),
    titleMedium = TextStyle(fontFamily = Sans, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, lineHeight = 22.sp),
    titleSmall = TextStyle(fontFamily = Sans, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, lineHeight = 20.sp),
    bodyLarge = TextStyle(fontFamily = Sans, fontWeight = FontWeight.Normal, fontSize = 15.sp, lineHeight = 24.sp),
    bodyMedium = TextStyle(fontFamily = Sans, fontWeight = FontWeight.Normal, fontSize = 13.sp, lineHeight = 20.sp),
    bodySmall = TextStyle(fontFamily = Sans, fontWeight = FontWeight.Normal, fontSize = 12.sp, lineHeight = 18.sp),
    labelLarge = TextStyle(fontFamily = Sans, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, lineHeight = 20.sp),
    labelMedium = TextStyle(fontFamily = Sans, fontWeight = FontWeight.SemiBold, fontSize = 12.sp, lineHeight = 16.sp),
    labelSmall = TextStyle(fontFamily = Sans, fontWeight = FontWeight.Medium, fontSize = 12.sp, lineHeight = 14.sp),
)

private val HdShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

private fun HdColors.toScheme(): ColorScheme {
    val c = this
    return if (isDark) {
        darkColorScheme(
            primary = c.primary, onPrimary = if (c.isDark) Color(0xFF001E54) else Color(0xFFFFFFFF),
            primaryContainer = c.primaryContainer, onPrimaryContainer = c.onPrimaryContainer,
            secondary = if (c.isDark) Color(0xFF93C5FD) else Color(0xFF495C95), onSecondary = if (c.isDark) Color(0xFF0F295C) else Color(0xFFFFFFFF),
            secondaryContainer = c.secondaryContainer, onSecondaryContainer = c.onSecondaryContainer,
            tertiary = c.success,
            background = c.background, onBackground = c.textPrimary,
            surface = c.background, onSurface = c.textPrimary,
            surfaceVariant = c.surfaceHigh, onSurfaceVariant = c.textSecondary,
            surfaceContainerLowest = c.background, surfaceContainerLow = c.surface,
            surfaceContainer = c.surface, surfaceContainerHigh = c.surfaceHigh,
            surfaceContainerHighest = c.surfaceHigh,
            outline = c.outline, outlineVariant = c.divider, error = c.danger,
            errorContainer = c.errorContainer, onErrorContainer = c.onErrorContainer,
        )
    } else {
        lightColorScheme(
            primary = c.primary, onPrimary = if (c.isDark) Color(0xFF001E54) else Color(0xFFFFFFFF),
            primaryContainer = c.primaryContainer, onPrimaryContainer = c.onPrimaryContainer,
            secondary = if (c.isDark) Color(0xFF93C5FD) else Color(0xFF495C95), onSecondary = if (c.isDark) Color(0xFF0F295C) else Color(0xFFFFFFFF),
            secondaryContainer = c.secondaryContainer, onSecondaryContainer = c.onSecondaryContainer,
            tertiary = c.success,
            background = c.background, onBackground = c.textPrimary,
            surface = c.background, onSurface = c.textPrimary,
            surfaceVariant = c.surfaceHigh, onSurfaceVariant = c.textSecondary,
            surfaceContainerLowest = c.background, surfaceContainerLow = c.surface,
            surfaceContainer = c.surface, surfaceContainerHigh = c.surfaceHigh,
            surfaceContainerHighest = c.surfaceHigh,
            outline = c.outline, outlineVariant = c.divider, error = c.danger,
            errorContainer = c.errorContainer, onErrorContainer = c.onErrorContainer,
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

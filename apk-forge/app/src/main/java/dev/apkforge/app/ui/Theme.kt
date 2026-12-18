package dev.apkforge.app.ui

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// Paleta moderna: azul vivo + acento violeta, fondo casi negro (OLED), superficies con jerarquía.
val Accent = Color(0xFF5BC8FF)
val AccentWarm = Color(0xFFFFC14D)
val Danger = Color(0xFFFF6E6E)
val Ok = Color(0xFF6FE39A)
val Accent2 = Color(0xFFB69BFF)   // violeta para detalles/segundo acento

private val colors = darkColorScheme(
    primary = Accent,
    onPrimary = Color(0xFF002637),
    primaryContainer = Color(0xFF123A52),
    onPrimaryContainer = Color(0xFFCDEBFF),
    secondary = Accent2,
    onSecondary = Color(0xFF26184A),
    secondaryContainer = Color(0xFF342454),
    onSecondaryContainer = Color(0xFFE7DCFF),
    tertiary = Ok,
    onTertiary = Color(0xFF00301A),
    background = Color(0xFF0B0D11),
    onBackground = Color(0xFFE6E8EE),
    surface = Color(0xFF0B0D11),
    onSurface = Color(0xFFE6E8EE),
    surfaceVariant = Color(0xFF1B1F27),
    onSurfaceVariant = Color(0xFFAEB4C2),
    surfaceContainerLowest = Color(0xFF070910),
    surfaceContainerLow = Color(0xFF12151B),
    surfaceContainer = Color(0xFF161A21),
    surfaceContainerHigh = Color(0xFF1E232C),
    surfaceContainerHighest = Color(0xFF272D38),
    outline = Color(0xFF3B424F),
    outlineVariant = Color(0xFF262B34),
    error = Danger,
)

private val shapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

private val typography = Typography(
    titleLarge = TextStyle(fontSize = 22.sp, lineHeight = 28.sp, fontWeight = FontWeight.Bold),
    titleMedium = TextStyle(fontSize = 17.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold),
    titleSmall = TextStyle(fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.SemiBold),
    bodyLarge = TextStyle(fontSize = 15.sp, lineHeight = 21.sp),
    bodyMedium = TextStyle(fontSize = 14.sp, lineHeight = 19.sp),
    bodySmall = TextStyle(fontSize = 12.sp, lineHeight = 16.sp),
    labelLarge = TextStyle(fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.Medium),
    labelMedium = TextStyle(fontSize = 12.sp, lineHeight = 15.sp, fontWeight = FontWeight.Medium),
)

val Mono = FontFamily.Monospace

@Composable
fun ApkForgeTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = colors,
        typography = typography,
        shapes = shapes,
        content = content,
    )
}

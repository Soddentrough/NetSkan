package io.github.soddentrough.netskan.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

@Immutable
data class NetSkanExtendedColors(
    val onlineDot: Color,
    val warningAccent: Color
)

val LocalNetSkanColors = staticCompositionLocalOf {
    NetSkanExtendedColors(
        onlineDot = CyberEmerald,
        warningAccent = CyberAmber
    )
}

private val DarkColorScheme = darkColorScheme(
    primary = CyberCyan,
    onPrimary = Color(0xFF002026),
    secondary = CyberMagenta,
    onSecondary = Color.White,
    tertiary = CyberEmerald,
    onTertiary = Color(0xFF00210E),
    error = CyberCoral,
    background = DeepAbyss,
    onBackground = FrostText,
    surface = MidnightSurface,
    onSurface = FrostText,
    surfaceVariant = MidnightElevated,
    onSurfaceVariant = SlateDim,
    secondaryContainer = MidnightContainer,
    onSecondaryContainer = FrostText,
    outline = Color(0xFF425C80)
)

private val LightColorScheme = lightColorScheme(
    primary = LightCyan,
    onPrimary = Color.White,
    secondary = LightPurple,
    onSecondary = Color.White,
    tertiary = LightEmerald,
    onTertiary = Color.White,
    error = Color(0xFFB3261E),
    background = LightBg,
    onBackground = LightInk,
    surface = LightSurface,
    onSurface = LightInk,
    surfaceVariant = LightContainer,
    onSurfaceVariant = LightSlate,
    secondaryContainer = Color(0xFFEBE4F7),
    onSecondaryContainer = Color(0xFF2B114D),
    outline = Color(0xFF75869C)
)

@Composable
fun NetSkanTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme
    val extended = if (darkTheme) {
        NetSkanExtendedColors(onlineDot = CyberEmerald, warningAccent = CyberAmber)
    } else {
        NetSkanExtendedColors(onlineDot = LightEmerald, warningAccent = LightAmber)
    }

    CompositionLocalProvider(LocalNetSkanColors provides extended) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = NetSkanTypography,
            content = content
        )
    }
}

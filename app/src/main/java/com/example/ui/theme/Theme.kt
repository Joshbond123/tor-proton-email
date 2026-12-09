package com.example.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext

private val TorDarkColorScheme = darkColorScheme(
    primary = ProtonIrisLight,
    onPrimary = Color(0xFF130B33),
    primaryContainer = ProtonIrisContainer,
    onPrimaryContainer = Color(0xFFE7DEFF),
    secondary = TorEmeraldLight,
    onSecondary = Color(0xFF04261B),
    secondaryContainer = TorEmeraldContainer,
    onSecondaryContainer = Color(0xFFA7F3D0),
    tertiary = GuardAmber,
    onTertiary = Color(0xFF291800),
    tertiaryContainer = GuardAmberContainer,
    onTertiaryContainer = Color(0xFFFDE68A),
    error = BlockCrimson,
    onError = Color.White,
    errorContainer = BlockCrimsonContainer,
    onErrorContainer = Color(0xFFFECACA),
    background = ObsidianBg,
    onBackground = TextPrimaryDark,
    surface = ObsidianSurface,
    onSurface = TextPrimaryDark,
    surfaceVariant = ObsidianSurfaceHigh,
    onSurfaceVariant = TextSecondaryDark,
    surfaceContainerLowest = Color(0xFF0B0A12),
    surfaceContainerLow = ObsidianSurface,
    surfaceContainer = ObsidianSurfaceHigh,
    surfaceContainerHigh = ObsidianSurfaceHighest,
    outline = ObsidianOutline
)

private val TorLightColorScheme = lightColorScheme(
    primary = ProtonIris,
    onPrimary = Color.White,
    primaryContainer = ProtonIrisContainerLight,
    onPrimaryContainer = Color(0xFF21005D),
    secondary = TorEmerald,
    onSecondary = Color.White,
    secondaryContainer = TorEmeraldContainerLight,
    onSecondaryContainer = Color(0xFF064E3B),
    tertiary = Color(0xFFB45309),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFFEF3C7),
    onTertiaryContainer = Color(0xFF451A03),
    error = BlockCrimson,
    onError = Color.White,
    errorContainer = Color(0xFFFEE2E2),
    onErrorContainer = Color(0xFF7F1D1D),
    background = AlabasterBg,
    onBackground = TextPrimaryLight,
    surface = AlabasterSurface,
    onSurface = TextPrimaryLight,
    surfaceVariant = AlabasterSurfaceHigh,
    onSurfaceVariant = TextSecondaryLight,
    surfaceContainerLow = AlabasterSurface,
    surfaceContainer = AlabasterSurfaceHigh,
    surfaceContainerHigh = AlabasterSurfaceHighest,
    outline = AlabasterOutline
)

@Composable
fun TorProtonEmailTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit
) {
    val colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val context = LocalContext.current
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        darkTheme -> TorDarkColorScheme
        else -> TorLightColorScheme
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = TorProtonTypography,
        content = content
    )
}

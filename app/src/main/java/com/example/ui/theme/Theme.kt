package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import com.example.core.model.AppThemeMode

private val ArminDarkColorScheme = darkColorScheme(
    primary = TealPrimary,
    onPrimary = TealOnPrimary,
    primaryContainer = TealContainer,
    onPrimaryContainer = TealOnContainer,
    secondary = SlateBlueSecondary,
    onSecondary = ObsidianBackground,
    secondaryContainer = SlateBlueContainer,
    onSecondaryContainer = SlateBlueOnContainer,
    tertiary = AmberWarning,
    onTertiary = ObsidianBackground,
    tertiaryContainer = AmberContainer,
    onTertiaryContainer = AmberOnContainer,
    background = ObsidianBackground,
    onBackground = ObsidianTextPrimary,
    surface = ObsidianSurface,
    onSurface = ObsidianTextPrimary,
    surfaceVariant = ObsidianSurfaceHigh,
    onSurfaceVariant = ObsidianTextSecondary,
    outline = ObsidianBorder,
    outlineVariant = ObsidianBorder,
    error = CoralError,
    onError = ObsidianBackground,
    errorContainer = CoralContainer,
    onErrorContainer = CoralOnContainer
)

private val ArminLightColorScheme = lightColorScheme(
    primary = LightTealPrimary,
    onPrimary = LightTealOnPrimary,
    primaryContainer = LightTealContainer,
    onPrimaryContainer = LightTealOnContainer,
    secondary = SlateBlueSecondary,
    onSecondary = LightSurface,
    secondaryContainer = LightSurfaceHigh,
    onSecondaryContainer = LightTextPrimary,
    tertiary = AmberWarning,
    onTertiary = LightTextPrimary,
    tertiaryContainer = AmberOnContainer,
    onTertiaryContainer = AmberContainer,
    background = LightBackground,
    onBackground = LightTextPrimary,
    surface = LightSurface,
    onSurface = LightTextPrimary,
    surfaceVariant = LightSurfaceHigh,
    onSurfaceVariant = LightTextSecondary,
    outline = LightBorder,
    outlineVariant = LightBorder,
    error = LightError,
    onError = LightSurface,
    errorContainer = LightErrorContainer,
    onErrorContainer = LightOnErrorContainer
)

val ArminShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun ArminVpnTheme(
    themeMode: AppThemeMode = AppThemeMode.DARK,
    content: @Composable () -> Unit
) {
    val isDark = when (themeMode) {
        AppThemeMode.DARK -> true
        AppThemeMode.LIGHT -> false
        AppThemeMode.SYSTEM -> isSystemInDarkTheme()
    }
    val colors = if (isDark) ArminDarkColorScheme else ArminLightColorScheme

    MaterialTheme(
        colorScheme = colors,
        typography = ArminTypography,
        shapes = ArminShapes,
        content = content
    )
}

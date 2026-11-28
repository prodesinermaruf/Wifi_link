package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import com.example.core.model.ThemePreference

@Immutable
data class WiFiLinkStatusColors(
    val healthy: Color,
    val healthyContainer: Color,
    val warning: Color,
    val warningContainer: Color,
    val danger: Color,
    val dangerContainer: Color,
    val hairlineBorder: Color,
)

val LocalStatusColors = staticCompositionLocalOf {
    WiFiLinkStatusColors(
        healthy = EmeraldHealthy,
        healthyContainer = EmeraldHealthyContainerDark,
        warning = AmberReconnecting,
        warningContainer = AmberContainerDark,
        danger = CoralAlert,
        dangerContainer = CoralContainerDark,
        hairlineBorder = SlateBorderDark,
    )
}

private val DarkColorScheme = darkColorScheme(
    primary = CyanPrimaryDark,
    onPrimary = OnCyanDark,
    primaryContainer = CyanContainerDark,
    onPrimaryContainer = OnCyanContainerDark,
    secondary = SkySecondaryDark,
    onSecondary = OnCyanDark,
    secondaryContainer = SkyContainerDark,
    onSecondaryContainer = OnCyanContainerDark,
    tertiary = EmeraldHealthy,
    background = SlateCanvasDark,
    onBackground = SlateTextPrimaryDark,
    surface = SlateSurfaceDark,
    onSurface = SlateTextPrimaryDark,
    surfaceVariant = SlateSurfaceElevatedDark,
    onSurfaceVariant = SlateTextSecondaryDark,
    outline = SlateBorderDark,
    outlineVariant = SlateBorderDark,
    error = CoralAlert,
    onError = Color.White,
    errorContainer = CoralContainerDark,
    onErrorContainer = Color(0xFFFECACA),
)

private val LightColorScheme = lightColorScheme(
    primary = CyanPrimaryLight,
    onPrimary = OnCyanLight,
    primaryContainer = CyanContainerLight,
    onPrimaryContainer = OnCyanContainerLight,
    secondary = SkySecondaryLight,
    onSecondary = Color.White,
    secondaryContainer = SkyContainerLight,
    onSecondaryContainer = OnCyanContainerLight,
    tertiary = EmeraldHealthy,
    background = AlabasterCanvasLight,
    onBackground = SlateTextPrimaryLight,
    surface = CardSurfaceLight,
    onSurface = SlateTextPrimaryLight,
    surfaceVariant = CardSurfaceElevatedLight,
    onSurfaceVariant = SlateTextSecondaryLight,
    outline = SlateBorderLight,
    outlineVariant = SlateBorderLight,
    error = CoralAlert,
    onError = Color.White,
    errorContainer = CoralContainerLight,
    onErrorContainer = Color(0xFF7F1D1D),
)

@Composable
fun WiFiLinkTheme(
    themePreference: ThemePreference = ThemePreference.SYSTEM,
    content: @Composable () -> Unit,
) {
    val darkTheme = when (themePreference) {
        ThemePreference.SYSTEM -> isSystemInDarkTheme()
        ThemePreference.DARK -> true
        ThemePreference.LIGHT -> false
    }

    val colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme
    val statusColors = if (darkTheme) {
        WiFiLinkStatusColors(
            healthy = EmeraldHealthy,
            healthyContainer = EmeraldHealthyContainerDark,
            warning = AmberReconnecting,
            warningContainer = AmberContainerDark,
            danger = CoralAlert,
            dangerContainer = CoralContainerDark,
            hairlineBorder = SlateBorderDark,
        )
    } else {
        WiFiLinkStatusColors(
            healthy = EmeraldHealthy,
            healthyContainer = EmeraldHealthyContainerLight,
            warning = AmberReconnecting,
            warningContainer = AmberContainerLight,
            danger = CoralAlert,
            dangerContainer = CoralContainerLight,
            hairlineBorder = SlateBorderLight,
        )
    }

    CompositionLocalProvider(LocalStatusColors provides statusColors) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = WiFiLinkTypography,
            content = content,
        )
    }
}

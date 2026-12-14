package com.example.ui.theme

import android.content.Context
import android.content.ContextWrapper
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalView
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

@Immutable
data class WiFiLinkRemoteColors(
    val isDark: Boolean,
    val navyDeep: Color,
    val navyMid: Color,
    val navyCard: Color,
    val navyCardElevated: Color,
    val glassStroke: Color,
    val cyanGlow: Color,
    val electricBlue: Color,
    val purpleAccent: Color,
    val purpleGlowContainer: Color,
    val proGold: Color,
    val proGoldContainer: Color,
    val onlineGreen: Color,
    val onlineGreenContainer: Color,
    val offlineSlate: Color,
    val offlineSlateContainer: Color,
    val textPrimary: Color,
    val textMuted: Color,
    val scrimTop: Color,
    val scrimBottom: Color,
    val badgeContainer: Color,
    val dialogContainer: Color,
    val trackBg: Color,
)

val DarkRemoteColors = WiFiLinkRemoteColors(
    isDark = true,
    navyDeep = SlateCanvasDark,
    navyMid = SlateSidebarDark,
    navyCard = SlateSurfaceElevatedDark,
    navyCardElevated = SkyContainerDark,
    glassStroke = SlateBorderDark,
    cyanGlow = CyanPrimaryDark,
    electricBlue = PrimaryBlueAction,
    purpleAccent = SkySecondaryDark,
    purpleGlowContainer = SkyContainerDark,
    proGold = AmberReconnecting,
    proGoldContainer = Color(0x33F59E0B),
    onlineGreen = EmeraldHealthy,
    onlineGreenContainer = EmeraldHealthyContainerDark,
    offlineSlate = Color(0xFF9CA3AF),
    offlineSlateContainer = Color(0xFF1F2937),
    textPrimary = SlateTextPrimaryDark,
    textMuted = SlateTextSecondaryDark,
    scrimTop = Color(0xCC0B1117),
    scrimBottom = Color(0xF00B1117),
    badgeContainer = Color(0xFF131C26),
    dialogContainer = Color(0xFF182235),
    trackBg = Color(0x331E293B),
)

val LightRemoteColors = WiFiLinkRemoteColors(
    isDark = false,
    navyDeep = AlabasterCanvasLight,
    navyMid = Color(0xFFE5EAF2),
    navyCard = CardSurfaceLight,
    navyCardElevated = CardSurfaceElevatedLight,
    glassStroke = SlateBorderLight,
    cyanGlow = CyanPrimaryLight,
    electricBlue = Color(0xFF1D4ED8),
    purpleAccent = Color(0xFF4F46E5),
    purpleGlowContainer = Color(0xFFE0E7FF),
    proGold = Color(0xFFB45309),
    proGoldContainer = AmberContainerLight,
    onlineGreen = Color(0xFF047857),
    onlineGreenContainer = EmeraldHealthyContainerLight,
    offlineSlate = SlateTextSecondaryLight,
    offlineSlateContainer = Color(0xFFE5E7EB),
    textPrimary = SlateTextPrimaryLight,
    textMuted = SlateTextSecondaryLight,
    scrimTop = Color(0xD9FFFFFF),
    scrimBottom = Color(0xF4F3F4F6),
    badgeContainer = Color(0xFFE2E8F0),
    dialogContainer = CardSurfaceLight,
    trackBg = Color(0xFFE2E8F0),
)

val LocalIsDarkTheme = staticCompositionLocalOf { true }
val LocalRemoteColors = staticCompositionLocalOf { DarkRemoteColors }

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

private tailrec fun Context.findComponentActivity(): ComponentActivity? = when (this) {
    is ComponentActivity -> this
    is ContextWrapper -> baseContext.findComponentActivity()
    else -> null
}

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
    val remoteColors = if (darkTheme) DarkRemoteColors else LightRemoteColors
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
            healthy = Color(0xFF047857),
            healthyContainer = EmeraldHealthyContainerLight,
            warning = Color(0xFFB45309),
            warningContainer = AmberContainerLight,
            danger = Color(0xFFDC2626),
            dangerContainer = CoralContainerLight,
            hairlineBorder = SlateBorderLight,
        )
    }

    val view = LocalView.current
    if (!view.isInEditMode) {
        DisposableEffect(view, darkTheme) {
            val activity = view.context.findComponentActivity()
            if (activity != null) {
                val darkScrim = android.graphics.Color.TRANSPARENT
                val lightScrim = android.graphics.Color.TRANSPARENT
                val barStyle = if (darkTheme) {
                    SystemBarStyle.dark(darkScrim)
                } else {
                    SystemBarStyle.light(lightScrim, SlateCanvasDark.toArgb())
                }
                runCatching {
                    activity.enableEdgeToEdge(
                        statusBarStyle = barStyle,
                        navigationBarStyle = barStyle,
                    )
                }
            }
            onDispose {}
        }
    }

    CompositionLocalProvider(
        LocalStatusColors provides statusColors,
        LocalRemoteColors provides remoteColors,
        LocalIsDarkTheme provides darkTheme,
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = WiFiLinkTypography,
            content = content,
        )
    }
}

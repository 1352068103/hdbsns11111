package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

private val LightColorScheme = lightColorScheme(
    primary = CobaltPrimary,
    onPrimary = Color.White,
    primaryContainer = CobaltContainer,
    onPrimaryContainer = OnCobaltContainer,
    secondary = SignalCoral,
    onSecondary = Color.White,
    secondaryContainer = SignalCoralContainer,
    onSecondaryContainer = OnSignalCoralContainer,
    tertiary = MintEmerald,
    onTertiary = Color.White,
    tertiaryContainer = MintEmeraldContainer,
    onTertiaryContainer = OnMintEmeraldContainer,
    background = PorcelainBg,
    onBackground = SlateText,
    surface = PorcelainSurface,
    onSurface = SlateText,
    surfaceVariant = PorcelainSurfaceLow,
    onSurfaceVariant = SlateMuted,
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = PorcelainSurfaceLow,
    surfaceContainer = PorcelainSurfaceHigh,
    surfaceContainerHigh = Color(0xFFDDE4EE),
    outline = PorcelainOutline,
    outlineVariant = PorcelainOutlineVariant,
    error = ErrorRed,
    onError = Color.White,
)

private val DarkColorScheme = darkColorScheme(
    primary = CobaltLight,
    onPrimary = Color(0xFF0A1E4D),
    primaryContainer = CobaltDarkContainer,
    onPrimaryContainer = Color(0xFFBFDBFE),
    secondary = CoralLight,
    onSecondary = Color(0xFF421902),
    secondaryContainer = CoralDarkContainer,
    onSecondaryContainer = Color(0xFFFED7AA),
    tertiary = MintLight,
    onTertiary = Color(0xFF032D21),
    tertiaryContainer = MintDarkContainer,
    onTertiaryContainer = Color(0xFFA7F3D0),
    background = GraphiteBg,
    onBackground = SnowText,
    surface = GraphiteSurface,
    onSurface = SnowText,
    surfaceVariant = GraphiteSurfaceLow,
    onSurfaceVariant = MistMuted,
    surfaceContainerLowest = GraphiteBg,
    surfaceContainerLow = GraphiteSurfaceLow,
    surfaceContainer = GraphiteSurface,
    surfaceContainerHigh = GraphiteSurfaceHigh,
    outline = GraphiteOutline,
    outlineVariant = GraphiteOutlineVariant,
    error = ErrorRedLight,
    onError = Color(0xFF3E0808),
)

@Immutable
data class KeyboardColors(
    val tray: Color,
    val keyCap: Color,
    val keyCapPressed: Color,
    val keyShadow: Color,
    val funcKeyCap: Color,
    val funcKeyShadow: Color,
    val keyText: Color,
    val keySubText: Color,
    val accentKey: Color,
    val accentKeyShadow: Color,
    val accentText: Color,
    val fixBadgeBg: Color,
    val fixBadgeText: Color,
)

val LocalKeyboardColors = staticCompositionLocalOf {
    KeyboardColors(
        tray = KeyTrayLight,
        keyCap = KeyCapLight,
        keyCapPressed = CobaltContainer,
        keyShadow = KeyCapShadowLight,
        funcKeyCap = KeyCapFuncLight,
        funcKeyShadow = KeyCapFuncShadowLight,
        keyText = SlateText,
        keySubText = SlateMuted,
        accentKey = CobaltPrimary,
        accentKeyShadow = CobaltDark,
        accentText = Color.White,
        fixBadgeBg = SignalCoralContainer,
        fixBadgeText = OnSignalCoralContainer,
    )
}

private val LightKeyboardColors = KeyboardColors(
    tray = KeyTrayLight,
    keyCap = KeyCapLight,
    keyCapPressed = CobaltContainer,
    keyShadow = KeyCapShadowLight,
    funcKeyCap = KeyCapFuncLight,
    funcKeyShadow = KeyCapFuncShadowLight,
    keyText = SlateText,
    keySubText = SlateMuted,
    accentKey = CobaltPrimary,
    accentKeyShadow = CobaltDark,
    accentText = Color.White,
    fixBadgeBg = SignalCoralContainer,
    fixBadgeText = OnSignalCoralContainer,
)

private val DarkKeyboardColors = KeyboardColors(
    tray = KeyTrayDark,
    keyCap = KeyCapDark,
    keyCapPressed = CobaltDarkContainer,
    keyShadow = KeyCapShadowDark,
    funcKeyCap = KeyCapFuncDark,
    funcKeyShadow = KeyCapFuncShadowDark,
    keyText = SnowText,
    keySubText = MistMuted,
    accentKey = CobaltLight,
    accentKeyShadow = Color(0xFF1D4ED8),
    accentText = Color(0xFF0A1E4D),
    fixBadgeBg = CoralDarkContainer,
    fixBadgeText = Color(0xFFFED7AA),
)

val AppShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

enum class ThemeMode(val label: String) {
    SYSTEM("跟随系统"),
    LIGHT("极昼瓷白"),
    DARK("深空曜石"),
}

@Composable
fun ZhiJianTheme(
    themeMode: ThemeMode = ThemeMode.SYSTEM,
    content: @Composable () -> Unit,
) {
    val isDark = when (themeMode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }

    val colorScheme = if (isDark) DarkColorScheme else LightColorScheme
    val keyboardColors = if (isDark) DarkKeyboardColors else LightKeyboardColors

    CompositionLocalProvider(LocalKeyboardColors provides keyboardColors) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = Typography,
            shapes = AppShapes,
            content = content,
        )
    }
}

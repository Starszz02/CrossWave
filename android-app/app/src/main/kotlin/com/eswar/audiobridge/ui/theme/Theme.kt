package com.eswar.audiobridge.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable

private val BridgeColorScheme = darkColorScheme(
    primary = CyanPrimary,
    onPrimary = BgDark,
    primaryContainer = SurfaceElevated,
    onPrimaryContainer = TextPrimary,
    secondary = BlueAccent,
    onSecondary = BgDark,
    background = BgDark,
    onBackground = TextPrimary,
    surface = BgDark,
    onSurface = TextPrimary,
    surfaceVariant = SurfaceDark,
    onSurfaceVariant = TextMuted,
    outline = BorderSlate,
    error = CoralStop,
    onError = TextPrimary,
)

@Composable
fun PhoneAudioBridgeTheme(
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = BridgeColorScheme,
        typography = Typography,
        content = content
    )
}

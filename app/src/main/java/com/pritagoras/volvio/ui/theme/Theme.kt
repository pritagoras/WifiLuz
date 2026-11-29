package com.pritagoras.volvio.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

@Immutable
data class VolvioExtendedColors(
    val canvasTop: Color,
    val canvasBottom: Color,
    val cardElevated: Color,
    val cardBorder: Color,
    val activePulse: Color,
    val activeBeacon: Color,
    val alarmGlow: Color,
    val alarmWarm: Color,
    val wifiConnected: Color
)

val LocalVolvioColors = staticCompositionLocalOf {
    VolvioExtendedColors(
        canvasTop = MidnightCanvas,
        canvasBottom = MidnightDeep,
        cardElevated = MidnightSurfaceElevated,
        cardBorder = MidnightOutline,
        activePulse = CyanPulse,
        activeBeacon = IndigoBeacon,
        alarmGlow = DawnAmber,
        alarmWarm = DawnGoldSoft,
        wifiConnected = EmeraldOnline
    )
}

private val VolvioDarkColorScheme = darkColorScheme(
    primary = CyanPulse,
    onPrimary = MidnightCanvas,
    primaryContainer = MidnightSurfaceElevated,
    onPrimaryContainer = MoonlightText,
    secondary = DawnAmber,
    onSecondary = MidnightCanvas,
    secondaryContainer = MidnightSurfaceElevated,
    onSecondaryContainer = DawnGoldSoft,
    tertiary = IndigoBeacon,
    onTertiary = MoonlightText,
    background = MidnightCanvas,
    onBackground = MoonlightText,
    surface = MidnightSurface,
    onSurface = MoonlightText,
    surfaceVariant = MidnightSurfaceElevated,
    onSurfaceVariant = SlateMutedText,
    outline = MidnightOutline,
    error = CoralAlert,
    onError = MidnightCanvas
)

@Composable
fun VolvioTheme(
    content: @Composable () -> Unit
) {
    val extendedColors = VolvioExtendedColors(
        canvasTop = MidnightCanvas,
        canvasBottom = MidnightDeep,
        cardElevated = MidnightSurfaceElevated,
        cardBorder = MidnightOutline,
        activePulse = CyanPulse,
        activeBeacon = IndigoBeacon,
        alarmGlow = DawnAmber,
        alarmWarm = DawnGoldSoft,
        wifiConnected = EmeraldOnline
    )

    CompositionLocalProvider(LocalVolvioColors provides extendedColors) {
        MaterialTheme(
            colorScheme = VolvioDarkColorScheme,
            typography = Typography,
            content = content
        )
    }
}

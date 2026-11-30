package com.example.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

private val KindredDarkColorScheme = darkColorScheme(
    primary = InstagramBlue,
    onPrimary = Color.White,
    primaryContainer = Color(0xFF003B63),
    onPrimaryContainer = Color(0xFFD6EEFF),
    secondary = Color(0xFFE0E0E0),
    onSecondary = Color(0xFF111111),
    secondaryContainer = PlumSurfaceHighest,
    onSecondaryContainer = WarmIvoryText,
    tertiary = EmeraldMint,
    onTertiary = Color(0xFF042220),
    tertiaryContainer = EmeraldContainerDark,
    onTertiaryContainer = Color(0xFFA6F2EA),
    background = PlumObsidian,
    onBackground = WarmIvoryText,
    surface = PlumSurface,
    onSurface = WarmIvoryText,
    surfaceVariant = PlumSurfaceElevated,
    onSurfaceVariant = MutedRoseGray,
    surfaceContainerLow = PlumSurface,
    surfaceContainer = PlumSurfaceElevated,
    surfaceContainerHigh = PlumSurfaceHighest,
    outline = PlumOutline,
    outlineVariant = Color(0xFF262628),
    error = ErrorCrimson,
    onError = Color.White
)

private val KindredLightColorScheme = lightColorScheme(
    primary = InstagramBlue,
    onPrimary = Color.White,
    primaryContainer = InstagramBlueContainer,
    onPrimaryContainer = Color(0xFF004C82),
    secondary = EspressoInk,
    onSecondary = Color.White,
    secondaryContainer = SoftBlushElevated,
    onSecondaryContainer = EspressoInk,
    tertiary = Color(0xFF1A8E83),
    onTertiary = Color.White,
    tertiaryContainer = EmeraldContainerLight,
    onTertiaryContainer = Color(0xFF063833),
    background = WarmPorcelain,
    onBackground = EspressoInk,
    surface = WarmCardWhite,
    onSurface = EspressoInk,
    surfaceVariant = SoftBlushSurface,
    onSurfaceVariant = EspressoMuted,
    surfaceContainerLow = WarmCardWhite,
    surfaceContainer = SoftBlushSurface,
    surfaceContainerHigh = SoftBlushElevated,
    outline = BlushOutline,
    outlineVariant = Color(0xFFEAEAEA),
    error = ErrorCrimson,
    onError = Color.White
)

val KindredShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun KindredTheme(
    darkTheme: Boolean = false,
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit
) {
    val colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val context = LocalContext.current
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        darkTheme -> KindredDarkColorScheme
        else -> KindredLightColorScheme
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = KindredTypography,
        shapes = KindredShapes,
        content = content
    )
}


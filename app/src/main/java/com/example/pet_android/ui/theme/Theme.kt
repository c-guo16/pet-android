package com.example.pet_android.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable

private val PinkLightColorScheme = lightColorScheme(
    primary = PastelPink,
    onPrimary = OnPinkPrimary,
    primaryContainer = PastelPinkContainer,
    onPrimaryContainer = OnPinkContainer,
    secondary = PastelRose,
    onSecondary = OnPinkPrimary,
    secondaryContainer = PastelRoseLight,
    onSecondaryContainer = OnPinkContainer,
    tertiary = PastelPinkDark,
    onTertiary = OnPinkPrimary,
    background = PinkBackgroundLight,
    onBackground = OnPinkSurface,
    surface = PinkSurfaceLight,
    onSurface = OnPinkSurface,
    surfaceVariant = PastelPinkLight,
    onSurfaceVariant = OnPinkSurface,
)

private val PinkDarkColorScheme = darkColorScheme(
    primary = PastelRose,
    onPrimary = OnPinkContainer,
    primaryContainer = PastelPinkDark,
    onPrimaryContainer = PastelPinkLight,
    secondary = PastelPinkLight,
    onSecondary = OnPinkContainer,
    secondaryContainer = PastelPinkDark,
    onSecondaryContainer = PastelPinkLight,
    tertiary = PastelPink,
    onTertiary = OnPinkContainer,
    background = PinkBackgroundDark,
    onBackground = OnPinkSurfaceDark,
    surface = PinkSurfaceDark,
    onSurface = OnPinkSurfaceDark,
    surfaceVariant = PinkSurfaceDark,
    onSurfaceVariant = OnPinkSurfaceDark,
)

@Composable
fun PetandroidTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) PinkDarkColorScheme else PinkLightColorScheme

    MaterialTheme(
        colorScheme = colorScheme,
        typography = Typography,
        content = content
    )
}
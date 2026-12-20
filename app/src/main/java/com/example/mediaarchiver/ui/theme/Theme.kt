package com.example.mediaarchiver.ui.theme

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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

private val LightColorScheme = lightColorScheme(
    primary = VaultPrimaryLight,
    onPrimary = VaultOnPrimaryLight,
    primaryContainer = VaultPrimaryContainerLight,
    onPrimaryContainer = VaultOnPrimaryContainerLight,
    secondary = VaultSecondaryLight,
    onSecondary = VaultOnSecondaryLight,
    secondaryContainer = VaultSecondaryContainerLight,
    onSecondaryContainer = VaultOnSecondaryContainerLight,
    tertiary = VaultTertiaryLight,
    onTertiary = VaultOnTertiaryLight,
    tertiaryContainer = VaultTertiaryContainerLight,
    onTertiaryContainer = VaultOnTertiaryContainerLight,
    background = VaultBackgroundLight,
    onBackground = VaultOnSurfaceLight,
    surface = VaultSurfaceLight,
    onSurface = VaultOnSurfaceLight,
    surfaceVariant = VaultSurfaceVariantLight,
    onSurfaceVariant = VaultOnSurfaceVariantLight,
    surfaceContainerLowest = VaultSurfaceContainerLowestLight,
    surfaceContainerLow = VaultSurfaceContainerLowLight,
    surfaceContainer = VaultSurfaceContainerLight,
    surfaceContainerHigh = VaultSurfaceContainerHighLight,
    outline = VaultOutlineLight,
    outlineVariant = VaultOutlineVariantLight
)

private val DarkColorScheme = darkColorScheme(
    primary = VaultPrimaryDark,
    onPrimary = VaultOnPrimaryDark,
    primaryContainer = VaultPrimaryContainerDark,
    onPrimaryContainer = VaultOnPrimaryContainerDark,
    secondary = VaultSecondaryDark,
    onSecondary = VaultOnSecondaryDark,
    secondaryContainer = VaultSecondaryContainerDark,
    onSecondaryContainer = VaultOnSecondaryContainerDark,
    tertiary = VaultTertiaryDark,
    onTertiary = VaultOnTertiaryDark,
    tertiaryContainer = VaultTertiaryContainerDark,
    onTertiaryContainer = VaultOnTertiaryContainerDark,
    background = VaultBackgroundDark,
    onBackground = VaultOnSurfaceDark,
    surface = VaultSurfaceDark,
    onSurface = VaultOnSurfaceDark,
    surfaceVariant = VaultSurfaceVariantDark,
    onSurfaceVariant = VaultOnSurfaceVariantDark,
    surfaceContainerLowest = VaultSurfaceContainerLowestDark,
    surfaceContainerLow = VaultSurfaceContainerLowDark,
    surfaceContainer = VaultSurfaceContainerDark,
    surfaceContainerHigh = VaultSurfaceContainerHighDark,
    outline = VaultOutlineDark,
    outlineVariant = VaultOutlineVariantDark
)

val ArchiverShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun MediaArchiverTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit
) {
    val colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val context = LocalContext.current
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        darkTheme -> DarkColorScheme
        else -> LightColorScheme
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = ArchiverTypography,
        shapes = ArchiverShapes,
        content = content
    )
}

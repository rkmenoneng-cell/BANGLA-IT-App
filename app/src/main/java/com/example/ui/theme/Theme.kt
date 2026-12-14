package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import com.example.model.ThemeConfig
import com.example.security.UrlValidator

private val DefaultLightColorScheme = lightColorScheme(
    primary = CobaltPrimary,
    onPrimary = CobaltOnPrimary,
    primaryContainer = CobaltContainer,
    onPrimaryContainer = CobaltOnContainer,
    secondary = MintSecondary,
    onSecondary = MintOnSecondary,
    secondaryContainer = MintContainer,
    onSecondaryContainer = MintOnContainer,
    tertiary = AmberTertiary,
    onTertiary = AmberOnTertiary,
    tertiaryContainer = AmberContainer,
    onTertiaryContainer = AmberOnContainer,
    background = LightBackground,
    onBackground = LightOnSurface,
    surface = LightSurface,
    onSurface = LightOnSurface,
    surfaceVariant = LightSurfaceVariant,
    onSurfaceVariant = LightOnSurfaceVariant,
    outline = LightOutline,
    error = StatusError
)

private val DefaultDarkColorScheme = darkColorScheme(
    primary = DarkCobaltPrimary,
    onPrimary = DarkCobaltOnPrimary,
    primaryContainer = DarkCobaltContainer,
    onPrimaryContainer = DarkCobaltOnContainer,
    secondary = DarkMintSecondary,
    onSecondary = DarkMintOnSecondary,
    secondaryContainer = DarkMintContainer,
    onSecondaryContainer = DarkMintOnContainer,
    tertiary = DarkAmberTertiary,
    onTertiary = DarkAmberOnTertiary,
    background = DarkBackground,
    onBackground = DarkOnSurface,
    surface = DarkSurface,
    onSurface = DarkOnSurface,
    surfaceVariant = DarkSurfaceVariant,
    onSurfaceVariant = DarkOnSurfaceVariant,
    outline = DarkOutline,
    error = StatusError
)

fun buildDynamicColorScheme(themeConfig: ThemeConfig, darkTheme: Boolean): ColorScheme {
    val parsedPrimary = UrlValidator.parseHexColorOrNull(themeConfig.primaryColor)
    val parsedSecondary = UrlValidator.parseHexColorOrNull(themeConfig.secondaryColor)

    val base = if (darkTheme) DefaultDarkColorScheme else DefaultLightColorScheme
    if (parsedPrimary == null && parsedSecondary == null) return base

    val effectivePrimary = when {
        parsedPrimary == null -> base.primary
        darkTheme && parsedPrimary.luminance() < 0.22f -> lerp(parsedPrimary, Color.White, 0.35f)
        !darkTheme && parsedPrimary.luminance() > 0.78f -> lerp(parsedPrimary, Color.Black, 0.25f)
        else -> parsedPrimary
    }
    val onPrimary = if (effectivePrimary.luminance() > 0.45f) Color(0xFF0B1120) else Color.White
    val primaryContainer = if (darkTheme) {
        lerp(effectivePrimary, Color(0xFF0D1117), 0.65f)
    } else {
        lerp(effectivePrimary, Color.White, 0.84f)
    }
    val onPrimaryContainer = if (darkTheme) {
        lerp(effectivePrimary, Color.White, 0.80f)
    } else {
        lerp(effectivePrimary, Color.Black, 0.55f)
    }

    val effectiveSecondary = when {
        parsedSecondary == null -> base.secondary
        darkTheme && parsedSecondary.luminance() < 0.22f -> lerp(parsedSecondary, Color.White, 0.35f)
        else -> parsedSecondary
    }
    val onSecondary = if (effectiveSecondary.luminance() > 0.45f) Color(0xFF0B1120) else Color.White
    val secondaryContainer = if (darkTheme) {
        lerp(effectiveSecondary, Color(0xFF0D1117), 0.65f)
    } else {
        lerp(effectiveSecondary, Color.White, 0.84f)
    }
    val onSecondaryContainer = if (darkTheme) {
        lerp(effectiveSecondary, Color.White, 0.80f)
    } else {
        lerp(effectiveSecondary, Color.Black, 0.55f)
    }

    return base.copy(
        primary = effectivePrimary,
        onPrimary = onPrimary,
        primaryContainer = primaryContainer,
        onPrimaryContainer = onPrimaryContainer,
        secondary = effectiveSecondary,
        onSecondary = onSecondary,
        secondaryContainer = secondaryContainer,
        onSecondaryContainer = onSecondaryContainer
    )
}

@Composable
fun WebPulseTheme(
    themeConfig: ThemeConfig = ThemeConfig(),
    content: @Composable () -> Unit
) {
    val systemDark = isSystemInDarkTheme()
    val useDark = when (themeConfig.surfaceMode.lowercase()) {
        "dark" -> true
        "light" -> false
        else -> systemDark
    }
    val colorScheme = buildDynamicColorScheme(themeConfig, useDark)

    MaterialTheme(
        colorScheme = colorScheme,
        typography = Typography,
        content = content
    )
}

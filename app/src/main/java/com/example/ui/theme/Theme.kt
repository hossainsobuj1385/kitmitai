package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

private val CyanDarkColorScheme = darkColorScheme(
    primary = CyanElectric,
    onPrimary = ObsidianBg,
    primaryContainer = MintContainer,
    onPrimaryContainer = CyanElectric,
    secondary = IndigoAccent,
    onSecondary = Color.White,
    secondaryContainer = IndigoContainerDark,
    onSecondaryContainer = Color(0xFFDCD6FF),
    tertiary = AmberFallback,
    onTertiary = ObsidianBg,
    background = ObsidianBg,
    onBackground = TextPrimaryDark,
    surface = ObsidianSurface,
    onSurface = TextPrimaryDark,
    surfaceVariant = ObsidianSurfaceVariant,
    onSurfaceVariant = TextSecondaryDark,
    outline = ObsidianOutline,
    error = ErrorRedDark,
    onError = ObsidianBg
)

private val CyanLightColorScheme = lightColorScheme(
    primary = CyanDeep,
    onPrimary = Color.White,
    primaryContainer = MintContainerLight,
    onPrimaryContainer = Color(0xFF00201C),
    secondary = IndigoDeep,
    onSecondary = Color.White,
    secondaryContainer = IndigoContainerLight,
    onSecondaryContainer = Color(0xFF1A1265),
    tertiary = AmberFallbackLight,
    onTertiary = Color.White,
    background = CloudBg,
    onBackground = TextPrimaryLight,
    surface = CloudSurface,
    onSurface = TextPrimaryLight,
    surfaceVariant = CloudSurfaceVariant,
    onSurfaceVariant = TextSecondaryLight,
    outline = CloudOutline,
    error = ErrorRedLight,
    onError = Color.White
)

private val IndigoDarkColorScheme = darkColorScheme(
    primary = Color(0xFF818CF8),
    onPrimary = Color(0xFF0F102B),
    primaryContainer = Color(0xFF282A6E),
    onPrimaryContainer = Color(0xFFE0E7FF),
    secondary = Color(0xFF22D3EE),
    onSecondary = Color(0xFF042F3B),
    secondaryContainer = Color(0xFF13384A),
    onSecondaryContainer = Color(0xFFCFFAFE),
    tertiary = AmberFallback,
    onTertiary = ObsidianBg,
    background = Color(0xFF090B1A),
    onBackground = TextPrimaryDark,
    surface = Color(0xFF11142B),
    onSurface = TextPrimaryDark,
    surfaceVariant = Color(0xFF1B2040),
    onSurfaceVariant = TextSecondaryDark,
    outline = Color(0xFF333A66),
    error = ErrorRedDark,
    onError = ObsidianBg
)

private val IndigoLightColorScheme = lightColorScheme(
    primary = Color(0xFF4F46E5),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFE0E7FF),
    onPrimaryContainer = Color(0xFF1E1B4B),
    secondary = Color(0xFF0891B2),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFCFFAFE),
    onSecondaryContainer = Color(0xFF083344),
    tertiary = AmberFallbackLight,
    onTertiary = Color.White,
    background = Color(0xFFF5F6FF),
    onBackground = TextPrimaryLight,
    surface = Color.White,
    onSurface = TextPrimaryLight,
    surfaceVariant = Color(0xFFE9ECFA),
    onSurfaceVariant = TextSecondaryLight,
    outline = Color(0xFFC7CEEA),
    error = ErrorRedLight,
    onError = Color.White
)

private val EmeraldDarkColorScheme = darkColorScheme(
    primary = Color(0xFF34D399),
    onPrimary = Color(0xFF022C22),
    primaryContainer = Color(0xFF064E3B),
    onPrimaryContainer = Color(0xFFD1FAE5),
    secondary = Color(0xFF60A5FA),
    onSecondary = Color(0xFF0F172A),
    secondaryContainer = Color(0xFF1E3A5F),
    onSecondaryContainer = Color(0xFFDBEAFE),
    tertiary = AmberFallback,
    onTertiary = ObsidianBg,
    background = Color(0xFF071310),
    onBackground = TextPrimaryDark,
    surface = Color(0xFF0D1F1A),
    onSurface = TextPrimaryDark,
    surfaceVariant = Color(0xFF162E27),
    onSurfaceVariant = Color(0xFF9FB7B0),
    outline = Color(0xFF284D42),
    error = ErrorRedDark,
    onError = ObsidianBg
)

private val EmeraldLightColorScheme = lightColorScheme(
    primary = Color(0xFF059669),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFD1FAE5),
    onPrimaryContainer = Color(0xFF022C22),
    secondary = Color(0xFF2563EB),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFDBEAFE),
    onSecondaryContainer = Color(0xFF1E3A8A),
    tertiary = AmberFallbackLight,
    onTertiary = Color.White,
    background = Color(0xFFF3FAF6),
    onBackground = TextPrimaryLight,
    surface = Color.White,
    onSurface = TextPrimaryLight,
    surfaceVariant = Color(0xFFE3F2EA),
    onSurfaceVariant = TextSecondaryLight,
    outline = Color(0xFFBBD7C9),
    error = ErrorRedLight,
    onError = Color.White
)

private val AmberDarkColorScheme = darkColorScheme(
    primary = Color(0xFFFBBF24),
    onPrimary = Color(0xFF2E1A00),
    primaryContainer = Color(0xFF4D3100),
    onPrimaryContainer = Color(0xFFFEF3C7),
    secondary = Color(0xFFF472B6),
    onSecondary = Color(0xFF3B0723),
    secondaryContainer = Color(0xFF561838),
    onSecondaryContainer = Color(0xFFFCE7F3),
    tertiary = CyanElectric,
    onTertiary = ObsidianBg,
    background = Color(0xFF14100A),
    onBackground = TextPrimaryDark,
    surface = Color(0xFF1F1810),
    onSurface = TextPrimaryDark,
    surfaceVariant = Color(0xFF2E2419),
    onSurfaceVariant = Color(0xFFC2B29F),
    outline = Color(0xFF4A3B2A),
    error = ErrorRedDark,
    onError = ObsidianBg
)

private val AmberLightColorScheme = lightColorScheme(
    primary = Color(0xFFD97706),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFFEF3C7),
    onPrimaryContainer = Color(0xFF451A03),
    secondary = Color(0xFFDB2777),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFFCE7F3),
    onSecondaryContainer = Color(0xFF500724),
    tertiary = CyanDeep,
    onTertiary = Color.White,
    background = Color(0xFFFFFAF2),
    onBackground = TextPrimaryLight,
    surface = Color.White,
    onSurface = TextPrimaryLight,
    surfaceVariant = Color(0xFFF7ECD9),
    onSurfaceVariant = TextSecondaryLight,
    outline = Color(0xFFE2CFAF),
    error = ErrorRedLight,
    onError = Color.White
)

private val RoseDarkColorScheme = darkColorScheme(
    primary = Color(0xFFFB7185),
    onPrimary = Color(0xFF360612),
    primaryContainer = Color(0xFF5B1225),
    onPrimaryContainer = Color(0xFFFFE4E6),
    secondary = Color(0xFFA78BFA),
    onSecondary = Color(0xFF1E1042),
    secondaryContainer = Color(0xFF322164),
    onSecondaryContainer = Color(0xFFEDE9FE),
    tertiary = AmberFallback,
    onTertiary = ObsidianBg,
    background = Color(0xFF140B10),
    onBackground = TextPrimaryDark,
    surface = Color(0xFF1F1219),
    onSurface = TextPrimaryDark,
    surfaceVariant = Color(0xFF2E1C26),
    onSurfaceVariant = Color(0xFFC4A7B5),
    outline = Color(0xFF4C2E3E),
    error = ErrorRedDark,
    onError = ObsidianBg
)

private val RoseLightColorScheme = lightColorScheme(
    primary = Color(0xFFE11D48),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFFFE4E6),
    onPrimaryContainer = Color(0xFF4C0519),
    secondary = Color(0xFF7C3AED),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFEDE9FE),
    onSecondaryContainer = Color(0xFF2E1065),
    tertiary = AmberFallbackLight,
    onTertiary = Color.White,
    background = Color(0xFFFFF5F7),
    onBackground = TextPrimaryLight,
    surface = Color.White,
    onSurface = TextPrimaryLight,
    surfaceVariant = Color(0xFFF9E5EA),
    onSurfaceVariant = TextSecondaryLight,
    outline = Color(0xFFE4BEC7),
    error = ErrorRedLight,
    onError = Color.White
)

private val KitMitShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp)
)

private fun resolveColorScheme(palette: AppColorPalette, darkTheme: Boolean): ColorScheme {
    return when (palette) {
        AppColorPalette.CYAN_MINT -> if (darkTheme) CyanDarkColorScheme else CyanLightColorScheme
        AppColorPalette.INDIGO_VIOLET -> if (darkTheme) IndigoDarkColorScheme else IndigoLightColorScheme
        AppColorPalette.EMERALD_FOREST -> if (darkTheme) EmeraldDarkColorScheme else EmeraldLightColorScheme
        AppColorPalette.AMBER_SUNSET -> if (darkTheme) AmberDarkColorScheme else AmberLightColorScheme
        AppColorPalette.ROSE_CRIMSON -> if (darkTheme) RoseDarkColorScheme else RoseLightColorScheme
    }
}

@Composable
fun KitMitTheme(
    themeSettings: ThemeSettings = ThemeSettings(),
    content: @Composable () -> Unit
) {
    val darkTheme = when (themeSettings.mode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    val colorScheme = resolveColorScheme(themeSettings.palette, darkTheme)

    MaterialTheme(
        colorScheme = colorScheme,
        typography = Typography,
        shapes = KitMitShapes,
        content = content
    )
}

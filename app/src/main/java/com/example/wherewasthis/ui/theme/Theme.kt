package com.example.wherewasthis.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.unit.dp

private val LightColors = lightColorScheme(
    primary = Indigo600, onPrimary = Color.White,
    primaryContainer = Indigo100, onPrimaryContainer = Indigo950,
    secondary = Sky600, onSecondary = Color.White,
    secondaryContainer = Sky100, onSecondaryContainer = Color(0xFF082F49),
    tertiary = Amber700, onTertiary = Color.White,
    tertiaryContainer = Amber100, onTertiaryContainer = Amber900,
    background = NeutralBgLight, onBackground = Color(0xFF111827),
    surface = NeutralBgLight, onSurface = Color(0xFF111827),
    surfaceVariant = Color(0xFFE9ECF5), onSurfaceVariant = Color(0xFF5B6275),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFF2F4FA),
    surfaceContainer = Color(0xFFECEFF7),
    surfaceContainerHigh = Color(0xFFE6E9F3),
    surfaceContainerHighest = Color(0xFFE0E4EF),
    outline = Color(0xFFC3C8D6), outlineVariant = Color(0xFFDDE1EC),
)

private val DarkColors = darkColorScheme(
    primary = Indigo300, onPrimary = Indigo950,
    primaryContainer = Indigo800, onPrimaryContainer = Indigo100,
    secondary = Sky300, onSecondary = Color(0xFF082F49),
    secondaryContainer = Sky900, onSecondaryContainer = Sky100,
    tertiary = Amber300, onTertiary = Color(0xFF451A03),
    tertiaryContainer = Amber900, onTertiaryContainer = Amber100,
    background = NeutralBgDark, onBackground = Color(0xFFE5E7EB),
    surface = NeutralBgDark, onSurface = Color(0xFFE5E7EB),
    surfaceVariant = Color(0xFF1D2230), onSurfaceVariant = Color(0xFF9CA3AF),
    surfaceContainerLowest = Color(0xFF07080D),
    surfaceContainerLow = Color(0xFF11141D),
    surfaceContainer = Color(0xFF161A25),
    surfaceContainerHigh = Color(0xFF1C212E),
    surfaceContainerHighest = Color(0xFF242A39),
    outline = Color(0xFF3B4254), outlineVariant = Color(0xFF2A3142),
)

private val AppShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(32.dp),
)

/** Extra colors Material doesn't have a role for. */
data class ExtraColors(val success: Color)

val LocalExtraColors = staticCompositionLocalOf { ExtraColors(Success) }

@Composable
fun WhereWasThisTheme(darkTheme: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    // Brand colors on purpose (no dynamic color): the app should look the same on every phone.
    androidx.compose.runtime.CompositionLocalProvider(
        LocalExtraColors provides ExtraColors(if (darkTheme) SuccessDark else Success),
    ) {
        MaterialTheme(
            colorScheme = if (darkTheme) DarkColors else LightColors,
            typography = Typography,
            shapes = AppShapes,
            content = content,
        )
    }
}

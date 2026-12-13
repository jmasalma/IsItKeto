package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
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
import androidx.compose.foundation.shape.RoundedCornerShape

private val LightColorScheme = lightColorScheme(
    primary = Emerald600,
    onPrimary = Color.White,
    primaryContainer = Emerald100,
    onPrimaryContainer = Emerald900,
    secondary = Slate700,
    onSecondary = Color.White,
    secondaryContainer = Slate200,
    onSecondaryContainer = Slate900,
    tertiary = Teal600,
    onTertiary = Color.White,
    tertiaryContainer = Teal100,
    onTertiaryContainer = Teal900,
    background = Slate50,
    onBackground = Slate900,
    surface = Color.White,
    onSurface = Slate900,
    surfaceVariant = Slate100,
    onSurfaceVariant = Slate600,
    outline = Slate300,
    outlineVariant = Slate200,
    error = Rose600,
    onError = Color.White,
    errorContainer = Rose50,
    onErrorContainer = Rose900
)

private val DarkColorScheme = darkColorScheme(
    primary = Emerald400,
    onPrimary = Emerald950,
    primaryContainer = Emerald900,
    onPrimaryContainer = Emerald200,
    secondary = Slate400,
    onSecondary = Slate950,
    secondaryContainer = Slate800,
    onSecondaryContainer = Slate100,
    tertiary = Emerald400,
    onTertiary = Emerald950,
    tertiaryContainer = Teal900,
    onTertiaryContainer = Teal100,
    background = Slate950,
    onBackground = Slate50,
    surface = Slate900,
    onSurface = Slate50,
    surfaceVariant = Slate800,
    onSurfaceVariant = Slate300,
    outline = Slate600,
    outlineVariant = Slate800,
    error = Rose400,
    onError = Rose900,
    errorContainer = Rose900,
    onErrorContainer = Rose200
)

@Immutable
data class KetoSemanticColors(
    val ketoBg: Color,
    val ketoBorder: Color,
    val ketoFg: Color,
    val moderateBg: Color,
    val moderateBorder: Color,
    val moderateFg: Color,
    val notKetoBg: Color,
    val notKetoBorder: Color,
    val notKetoFg: Color,
    val starGold: Color
)

private val LightKetoColors = KetoSemanticColors(
    ketoBg = Emerald50,
    ketoBorder = Emerald200,
    ketoFg = Emerald700,
    moderateBg = Amber50,
    moderateBorder = Amber200,
    moderateFg = Amber600,
    notKetoBg = Rose50,
    notKetoBorder = Rose200,
    notKetoFg = Rose600,
    starGold = Amber600
)

private val DarkKetoColors = KetoSemanticColors(
    ketoBg = Emerald950,
    ketoBorder = Emerald700,
    ketoFg = Emerald400,
    moderateBg = Color(0xFF2B1D06),
    moderateBorder = Amber600,
    moderateFg = Amber400,
    notKetoBg = Color(0xFF2C0B14),
    notKetoBorder = Rose600,
    notKetoFg = Rose400,
    starGold = Amber400
)

val LocalKetoColors = staticCompositionLocalOf { LightKetoColors }

val IsItKetoShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun IsItKetoTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme
    val ketoColors = if (darkTheme) DarkKetoColors else LightKetoColors

    CompositionLocalProvider(LocalKetoColors provides ketoColors) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = Typography,
            shapes = IsItKetoShapes,
            content = content
        )
    }
}

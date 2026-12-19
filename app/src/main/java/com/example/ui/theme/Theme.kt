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

object ZverColors {
    val Obsidian = Color(0xFF070B0E)
    val Surface = Color(0xFF10171D)
    val SurfaceElevated = Color(0xFF162028)
    val Border = Color(0xFF233442)
    val Emerald = Color(0xFF00E676)
    val EmeraldDark = Color(0xFF00A854)
    val Cyan = Color(0xFF00E5FF)
    val Amber = Color(0xFFFFC400)
    val Crimson = Color(0xFFFF3B6B)
    val TextPrimary = Color(0xFFF2F7FA)
    val TextMuted = Color(0xFF8FA3B3)
}

private val ZverDarkColorScheme = darkColorScheme(
    primary = ZverColors.Emerald,
    onPrimary = Color(0xFF041A0E),
    primaryContainer = Color(0xFF0D3321),
    onPrimaryContainer = ZverColors.Emerald,
    secondary = ZverColors.Cyan,
    onSecondary = Color(0xFF021C22),
    secondaryContainer = Color(0xFF0C2D36),
    onSecondaryContainer = ZverColors.Cyan,
    tertiary = ZverColors.Amber,
    onTertiary = Color(0xFF261C00),
    background = ZverColors.Obsidian,
    onBackground = ZverColors.TextPrimary,
    surface = ZverColors.Surface,
    onSurface = ZverColors.TextPrimary,
    surfaceVariant = ZverColors.SurfaceElevated,
    onSurfaceVariant = ZverColors.TextMuted,
    outline = ZverColors.Border,
    error = ZverColors.Crimson,
    onError = Color.White
)

private val ZverLightColorScheme = lightColorScheme(
    primary = Color(0xFF006D37),
    onPrimary = Color.White,
    secondary = Color(0xFF006877),
    onSecondary = Color.White,
    tertiary = Color(0xFF7A5900),
    background = Color(0xFFF4F8F9),
    surface = Color.White,
    onSurface = Color(0xFF0E171C),
    outline = Color(0xFFC9D6DE),
    error = Color(0xFFBA1A40)
)

private val ZverShapes = Shapes(
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(12.dp),
    large = RoundedCornerShape(18.dp),
    extraLarge = RoundedCornerShape(24.dp)
)

@Composable
fun ZverTheme(
    darkTheme: Boolean = true,
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit
) {
    val colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val context = LocalContext.current
            try {
                if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
            } catch (_: Throwable) {
                if (darkTheme) ZverDarkColorScheme else ZverLightColorScheme
            }
        }
        darkTheme -> ZverDarkColorScheme
        else -> ZverLightColorScheme
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = Typography,
        shapes = ZverShapes,
        content = content
    )
}

@Composable
fun MyApplicationTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit
) {
    ZverTheme(
        darkTheme = darkTheme,
        dynamicColor = dynamicColor,
        content = content
    )
}

package com.touchrs.app.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.core.graphics.ColorUtils

/**
 * Generates a Material You (Material 3) tonal ColorScheme from an arbitrary RGB seed color.
 */
fun generateMaterialYouColorScheme(seedColorRgb: Int, darkTheme: Boolean): ColorScheme {
    val hsl = FloatArray(3)
    ColorUtils.colorToHSL(seedColorRgb or (0xFF shl 24), hsl)
    val baseHue = hsl[0]
    val baseSat = hsl[1].coerceIn(0.08f, 0.90f)

    val secondarySat = (baseSat * 0.32f).coerceIn(0.05f, 0.30f)
    val tertiaryHue = (baseHue + 60f) % 360f
    val tertiarySat = (baseSat * 0.55f).coerceIn(0.10f, 0.55f)
    val neutralSat = (baseSat * 0.08f).coerceIn(0.02f, 0.08f)
    val neutralVarSat = (baseSat * 0.16f).coerceIn(0.04f, 0.16f)

    fun tone(h: Float, s: Float, l: Float): Color =
        Color(ColorUtils.HSLToColor(floatArrayOf(h, s.coerceIn(0f, 1f), l.coerceIn(0f, 1f))))

    return if (darkTheme) {
        darkColorScheme(
            primary = tone(baseHue, (baseSat * 0.92f).coerceAtLeast(0.25f), 0.78f),
            onPrimary = tone(baseHue, baseSat, 0.18f),
            primaryContainer = tone(baseHue, baseSat * 0.85f, 0.28f),
            onPrimaryContainer = tone(baseHue, baseSat * 0.95f, 0.90f),
            secondary = tone(baseHue, secondarySat, 0.78f),
            onSecondary = tone(baseHue, secondarySat, 0.20f),
            secondaryContainer = tone(baseHue, secondarySat, 0.28f),
            onSecondaryContainer = tone(baseHue, secondarySat, 0.90f),
            tertiary = tone(tertiaryHue, tertiarySat, 0.78f),
            onTertiary = tone(tertiaryHue, tertiarySat, 0.20f),
            tertiaryContainer = tone(tertiaryHue, tertiarySat, 0.28f),
            onTertiaryContainer = tone(tertiaryHue, tertiarySat, 0.90f),
            background = tone(baseHue, neutralSat, 0.07f),
            onBackground = tone(baseHue, neutralSat, 0.90f),
            surface = tone(baseHue, neutralSat, 0.07f),
            onSurface = tone(baseHue, neutralSat, 0.90f),
            surfaceVariant = tone(baseHue, neutralVarSat, 0.24f),
            onSurfaceVariant = tone(baseHue, neutralVarSat, 0.78f),
            surfaceContainerLowest = tone(baseHue, neutralSat, 0.05f),
            surfaceContainerLow = tone(baseHue, neutralSat, 0.10f),
            surfaceContainer = tone(baseHue, neutralSat, 0.12f),
            surfaceContainerHigh = tone(baseHue, neutralSat, 0.16f),
            surfaceContainerHighest = tone(baseHue, neutralSat, 0.20f),
            outline = tone(baseHue, neutralVarSat, 0.56f),
            outlineVariant = tone(baseHue, neutralVarSat, 0.28f),
        )
    } else {
        lightColorScheme(
            primary = tone(baseHue, baseSat, 0.38f),
            onPrimary = Color.White,
            primaryContainer = tone(baseHue, (baseSat * 0.90f).coerceAtLeast(0.18f), 0.88f),
            onPrimaryContainer = tone(baseHue, baseSat, 0.14f),
            secondary = tone(baseHue, secondarySat, 0.40f),
            onSecondary = Color.White,
            secondaryContainer = tone(baseHue, secondarySat, 0.88f),
            onSecondaryContainer = tone(baseHue, secondarySat, 0.14f),
            tertiary = tone(tertiaryHue, tertiarySat, 0.40f),
            onTertiary = Color.White,
            tertiaryContainer = tone(tertiaryHue, tertiarySat, 0.88f),
            onTertiaryContainer = tone(tertiaryHue, tertiarySat, 0.14f),
            background = tone(baseHue, neutralSat, 0.98f),
            onBackground = tone(baseHue, neutralSat, 0.11f),
            surface = tone(baseHue, neutralSat, 0.98f),
            onSurface = tone(baseHue, neutralSat, 0.11f),
            surfaceVariant = tone(baseHue, neutralVarSat, 0.89f),
            onSurfaceVariant = tone(baseHue, neutralVarSat, 0.30f),
            surfaceContainerLowest = Color.White,
            surfaceContainerLow = tone(baseHue, neutralSat, 0.95f),
            surfaceContainer = tone(baseHue, neutralSat, 0.93f),
            surfaceContainerHigh = tone(baseHue, neutralSat, 0.90f),
            surfaceContainerHighest = tone(baseHue, neutralSat, 0.87f),
            outline = tone(baseHue, neutralVarSat, 0.48f),
            outlineVariant = tone(baseHue, neutralVarSat, 0.78f),
        )
    }
}

@Composable
fun TouchRsTheme(
    seedColorRgb: Int = 0xFF006874.toInt(),
    useDynamicColor: Boolean = false,
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val colorScheme = if (useDynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
    } else {
        remember(seedColorRgb, darkTheme) {
            generateMaterialYouColorScheme(seedColorRgb, darkTheme)
        }
    }

    MaterialTheme(
        colorScheme = colorScheme,
        content = content,
    )
}

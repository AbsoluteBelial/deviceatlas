package com.atlas.deviceinfo.ui.theme

import android.content.Context
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

// Obsidian Minimal palette with #287b8f teal accent
val AtlasTeal = Color(0xFF287B8F)
val AtlasTealLight = Color(0xFF4FB3C8)
val AtlasAmber = Color(0xFFE0A43B)
val AtlasCoral = Color(0xFFD95B5B)
val AtlasEmerald = Color(0xFF3FA67A)

private val DarkColors = darkColorScheme(
    primary = AtlasTealLight,
    onPrimary = Color(0xFF071B20),
    primaryContainer = Color(0xFF143C47),
    onPrimaryContainer = Color(0xFFC5EEF7),
    secondary = Color(0xFF8CA6B0),
    onSecondary = Color(0xFF102026),
    secondaryContainer = Color(0xFF1F2B30),
    onSecondaryContainer = Color(0xFFD0E1E8),
    tertiary = AtlasAmber,
    background = Color(0xFF111315),
    onBackground = Color(0xFFE6EAEC),
    surface = Color(0xFF181B1E),
    onSurface = Color(0xFFE6EAEC),
    surfaceVariant = Color(0xFF21262A),
    onSurfaceVariant = Color(0xFF9AA6AC),
    outline = Color(0xFF2E353B),
    outlineVariant = Color(0xFF23292E),
    error = AtlasCoral
)

private val LightColors = lightColorScheme(
    primary = AtlasTeal,
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFD6EEF4),
    onPrimaryContainer = Color(0xFF0A323D),
    secondary = Color(0xFF4E656E),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFE5EEF1),
    onSecondaryContainer = Color(0xFF1B3038),
    tertiary = Color(0xFFB87B14),
    background = Color(0xFFF5F7F8),
    onBackground = Color(0xFF161B1D),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF161B1D),
    surfaceVariant = Color(0xFFEDF1F3),
    onSurfaceVariant = Color(0xFF5A676D),
    outline = Color(0xFFD5DEE2),
    outlineVariant = Color(0xFFE4EAED),
    error = Color(0xFFC63D3D)
)

private val AtlasTypography = Typography(
    titleLarge = TextStyle(
        fontWeight = FontWeight.SemiBold,
        fontSize = 20.sp,
        lineHeight = 26.sp,
        letterSpacing = (-0.2).sp
    ),
    titleMedium = TextStyle(
        fontWeight = FontWeight.SemiBold,
        fontSize = 15.sp,
        lineHeight = 21.sp
    ),
    titleSmall = TextStyle(
        fontWeight = FontWeight.Medium,
        fontSize = 13.sp,
        lineHeight = 18.sp
    ),
    bodyMedium = TextStyle(
        fontWeight = FontWeight.Normal,
        fontSize = 13.sp,
        lineHeight = 19.sp
    ),
    bodySmall = TextStyle(
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 17.sp
    ),
    labelMedium = TextStyle(
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        lineHeight = 17.sp,
        fontFamily = FontFamily.Monospace
    ),
    labelSmall = TextStyle(
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        lineHeight = 17.sp
    )
)

internal class AtlasAppearance(
    val dynamicColors: Boolean,
    val onDynamicColorsChange: (Boolean) -> Unit
)

internal val LocalAtlasAppearance = staticCompositionLocalOf<AtlasAppearance?> { null }

@Composable
fun DeviceAtlasTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val context = LocalContext.current
    val preferences = remember(context) { context.getSharedPreferences("atlas_prefs", Context.MODE_PRIVATE) }
    val supportsDynamicColors = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    var dynamicColors by remember(preferences) {
        mutableStateOf(preferences.getBoolean("dynamic_colors", false))
    }
    val colors = when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && dynamicColors ->
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        darkTheme -> DarkColors
        else -> LightColors
    }
    val appearance = if (supportsDynamicColors) {
        AtlasAppearance(dynamicColors) { enabled ->
            dynamicColors = enabled
            preferences.edit().putBoolean("dynamic_colors", enabled).apply()
        }
    } else {
        null
    }
    CompositionLocalProvider(LocalAtlasAppearance provides appearance) {
        MaterialTheme(
            colorScheme = colors,
            typography = AtlasTypography,
            content = content
        )
    }
}

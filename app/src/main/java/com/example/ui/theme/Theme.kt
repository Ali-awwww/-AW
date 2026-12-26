package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

val AppShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(30.dp)
)

/**
 * زجاج هادئ داكن (حكم علي 2026-12-26: الحيوي مشتّت):
 * حاويات رمادية/كحلية شبه معتمة فوق خلفية هادئة،
 * لون تمييز واحد، وتباين النص AA بعد التركيب.
 */
internal val DarkColorScheme = darkColorScheme(
    primary = PurePrimary,
    onPrimary = OnPurePrimary,
    primaryContainer = PrimaryContainer.copy(alpha = 0.92f),
    onPrimaryContainer = OnPrimaryContainer,
    secondary = SecondaryGray,
    onSecondary = OnSecondaryGray,
    secondaryContainer = SecondaryContainer.copy(alpha = 0.90f),
    onSecondaryContainer = OnSecondaryContainer,
    tertiary = TertiarySubtle,
    onTertiary = OnTertiarySubtle,
    tertiaryContainer = TertiaryContainer.copy(alpha = 0.90f),
    onTertiaryContainer = OnTertiaryContainer,
    error = ErrorMonochrome,
    onError = OnErrorMonochrome,
    errorContainer = ErrorContainerMono.copy(alpha = 0.92f),
    onErrorContainer = OnErrorContainerMono,
    background = Color(0xFF0B0E14),
    onBackground = OnSurfacePrimary,
    surface = Color(0xFF10141D),
    onSurface = OnSurfacePrimary,
    surfaceVariant = SurfaceContainerHigh.copy(alpha = 0.88f),
    onSurfaceVariant = OnSurfaceSecondary,
    surfaceDim = SurfaceContainerLowest,
    surfaceBright = SurfaceContainerHighest.copy(alpha = 0.92f),
    surfaceContainerLowest = SurfaceContainerLowest.copy(alpha = 0.90f),
    surfaceContainerLow = SurfaceContainerLow.copy(alpha = 0.86f),
    surfaceContainer = SurfaceContainer.copy(alpha = 0.88f),
    surfaceContainerHigh = SurfaceContainerHigh.copy(alpha = 0.90f),
    surfaceContainerHighest = SurfaceContainerHighest.copy(alpha = 0.92f),
    outline = OutlineStrong,
    outlineVariant = OutlineSubtle.copy(alpha = 0.55f)
)

/**
 * زجاج هادئ فاتح: أسطح بيضاء/رمادية شفافة، نص
 * داكن بتباين AA، وتمييز سماوي عميق واحد.
 */
internal val LightColorScheme = lightColorScheme(
    primary = Color(0xFF14697C),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFD7EAF0).copy(alpha = 0.92f),
    onPrimaryContainer = Color(0xFF0C2E38),
    secondary = Color(0xFF46566E),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFDFE6F0).copy(alpha = 0.92f),
    onSecondaryContainer = Color(0xFF1C2738),
    tertiary = Color(0xFF52657F),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFE3EAF2).copy(alpha = 0.92f),
    onTertiaryContainer = Color(0xFF1E2A3C),
    error = Color(0xFFB3261E),
    onError = Color.White,
    errorContainer = Color(0xFFF9DEDC).copy(alpha = 0.94f),
    onErrorContainer = Color(0xFF410E0B),
    background = Color(0xFFEEF1F6),
    onBackground = Color(0xFF161C28),
    surface = Color(0xFFF5F7FA),
    onSurface = Color(0xFF161C28),
    surfaceVariant = Color(0xFFE1E7F0).copy(alpha = 0.90f),
    onSurfaceVariant = Color(0xFF404C61),
    surfaceDim = Color(0xFFDCE2EC),
    surfaceBright = Color.White.copy(alpha = 0.90f),
    surfaceContainerLowest = Color.White.copy(alpha = 0.80f),
    surfaceContainerLow = Color.White.copy(alpha = 0.82f),
    surfaceContainer = Color.White.copy(alpha = 0.86f),
    surfaceContainerHigh = Color.White.copy(alpha = 0.90f),
    surfaceContainerHighest = Color.White.copy(alpha = 0.94f),
    outline = Color(0xFF5D6B82),
    outlineVariant = Color(0xFFA3AEC0)
)

@Composable
fun MyApplicationTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme,
        typography = Typography,
        shapes = AppShapes
    ) {
        // Surface يضبط LocalContentColor على onBackground؛ بدونه
        // يبقى الافتراضي أسود فتظهر عناوين الإعدادات شبه سوداء
        // على الخلفية الداكنة (شوهد في لقطات «قبل»).
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.background,
            contentColor = MaterialTheme.colorScheme.onBackground,
            content = content
        )
    }
}

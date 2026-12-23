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
 * زجاج ملون حيوي داكن (اختيار علي 2026-12-23): حاويات
 * كحلية/بنفسجية شفافة (0.55–0.80) فوق توهج Aurora
 * سماوي/بنفسجي/فيروزي/وردي، فكل بطاقة سطح زجاجي ملون
 * فعلاً لا أسود معتم، وتباين النص فوقها AA بعد التركيب.
 */
internal val DarkColorScheme = darkColorScheme(
    primary = PurePrimary,
    onPrimary = OnPurePrimary,
    primaryContainer = PrimaryContainer.copy(alpha = 0.82f),
    onPrimaryContainer = OnPrimaryContainer,
    secondary = SecondaryGray,
    onSecondary = OnSecondaryGray,
    secondaryContainer = SecondaryContainer.copy(alpha = 0.72f),
    onSecondaryContainer = OnSecondaryContainer,
    tertiary = TertiarySubtle,
    onTertiary = OnTertiarySubtle,
    tertiaryContainer = TertiaryContainer.copy(alpha = 0.72f),
    onTertiaryContainer = OnTertiaryContainer,
    error = ErrorMonochrome,
    onError = OnErrorMonochrome,
    errorContainer = ErrorContainerMono.copy(alpha = 0.85f),
    onErrorContainer = OnErrorContainerMono,
    background = Color(0xFF050816),
    onBackground = OnSurfacePrimary,
    surface = Color(0xFF0A0F26),
    onSurface = OnSurfacePrimary,
    surfaceVariant = SurfaceContainerHigh.copy(alpha = 0.62f),
    onSurfaceVariant = OnSurfaceSecondary,
    surfaceDim = SurfaceContainerLowest,
    surfaceBright = SurfaceContainerHighest.copy(alpha = 0.80f),
    surfaceContainerLowest = SurfaceContainerLowest.copy(alpha = 0.72f),
    surfaceContainerLow = SurfaceContainerLow.copy(alpha = 0.55f),
    surfaceContainer = SurfaceContainer.copy(alpha = 0.60f),
    surfaceContainerHigh = SurfaceContainerHigh.copy(alpha = 0.68f),
    surfaceContainerHighest = SurfaceContainerHighest.copy(alpha = 0.78f),
    outline = OutlineStrong,
    outlineVariant = OutlineSubtle.copy(alpha = 0.65f)
)

/**
 * زجاج فاتح ملون: أسطح بيضاء شفافة فوق توهج باستيل
 * سماوي/بنفسجي/وردي، نص كحلي بتباين AA، وأساسي
 * فيروزي عميق وبنفسجي ووردي بهوية الداكن نفسها.
 */
internal val LightColorScheme = lightColorScheme(
    primary = Color(0xFF006B7A),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFBDEFF7).copy(alpha = 0.85f),
    onPrimaryContainer = Color(0xFF04333D),
    secondary = Color(0xFF5B3DF0),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFE2D9FF).copy(alpha = 0.85f),
    onSecondaryContainer = Color(0xFF24105E),
    tertiary = Color(0xFFB81E63),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFFFD9E8).copy(alpha = 0.85f),
    onTertiaryContainer = Color(0xFF4D0A28),
    error = Color(0xFFB3261E),
    onError = Color.White,
    errorContainer = Color(0xFFF9DEDC).copy(alpha = 0.94f),
    onErrorContainer = Color(0xFF410E0B),
    background = Color(0xFFE9EEFC),
    onBackground = Color(0xFF141A33),
    surface = Color(0xFFF2F4FE),
    onSurface = Color(0xFF141A33),
    surfaceVariant = Color(0xFFDCE4F7).copy(alpha = 0.70f),
    onSurfaceVariant = Color(0xFF3D4666),
    surfaceDim = Color(0xFFD3DBF2),
    surfaceBright = Color.White.copy(alpha = 0.90f),
    surfaceContainerLowest = Color.White.copy(alpha = 0.80f),
    surfaceContainerLow = Color.White.copy(alpha = 0.52f),
    surfaceContainer = Color.White.copy(alpha = 0.60f),
    surfaceContainerHigh = Color.White.copy(alpha = 0.72f),
    surfaceContainerHighest = Color.White.copy(alpha = 0.85f),
    outline = Color(0xFF5E6A94),
    outlineVariant = Color(0xFF97A3C4)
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

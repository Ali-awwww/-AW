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
 * زجاج داكن (2026-12-22): حاويات شبه معتمة شفافة فوق
 * خلفية متوهجة مموّهة، فكل بطاقة/حوار/قائمة في التطبيق
 * سطح زجاجي بهوية واحدة دون لمس كل شاشة. الشفافية
 * 0.78–0.92 محسوبة لبقاء تباين النص فوقها AA.
 */
internal val DarkColorScheme = darkColorScheme(
    primary = PurePrimary,
    onPrimary = OnPurePrimary,
    primaryContainer = PrimaryContainer,
    onPrimaryContainer = OnPrimaryContainer,
    secondary = SecondaryGray,
    onSecondary = OnSecondaryGray,
    secondaryContainer = SecondaryContainer.copy(alpha = 0.88f),
    onSecondaryContainer = OnSecondaryContainer,
    tertiary = TertiarySubtle,
    onTertiary = OnTertiarySubtle,
    tertiaryContainer = TertiaryContainer.copy(alpha = 0.88f),
    onTertiaryContainer = OnTertiaryContainer,
    error = ErrorMonochrome,
    onError = OnErrorMonochrome,
    errorContainer = ErrorContainerMono.copy(alpha = 0.92f),
    onErrorContainer = OnErrorContainerMono,
    background = Color(0xFF07090D),
    onBackground = OnSurfacePrimary,
    surface = Color(0xFF0B0E14),
    onSurface = OnSurfacePrimary,
    surfaceVariant = SurfaceContainerHigh.copy(alpha = 0.85f),
    onSurfaceVariant = OnSurfaceSecondary,
    surfaceDim = SurfaceContainerLowest,
    surfaceBright = SurfaceContainerHighest.copy(alpha = 0.92f),
    surfaceContainerLowest = SurfaceContainerLowest.copy(alpha = 0.92f),
    surfaceContainerLow = SurfaceContainerLow.copy(alpha = 0.82f),
    surfaceContainer = SurfaceContainer.copy(alpha = 0.85f),
    surfaceContainerHigh = SurfaceContainerHigh.copy(alpha = 0.88f),
    surfaceContainerHighest = SurfaceContainerHighest.copy(alpha = 0.92f),
    outline = OutlineStrong,
    outlineVariant = OutlineSubtle
)

/**
 * زجاج فاتح: أسطح بيضاء شفافة فوق توهج فاتح، نص
 * داكن بتباين AA، وأساسي أسود أحادي كالهوية الداكنة.
 */
internal val LightColorScheme = lightColorScheme(
    primary = Color(0xFF111318),
    onPrimary = Color.White,
    primaryContainer = Color(0xFF111318),
    onPrimaryContainer = Color.White,
    secondary = Color(0xFF3F4652),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFDDE3EC).copy(alpha = 0.9f),
    onSecondaryContainer = Color(0xFF161A21),
    tertiary = Color(0xFF4A5058),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFE3E7EE).copy(alpha = 0.9f),
    onTertiaryContainer = Color(0xFF161A21),
    error = Color(0xFFB3261E),
    onError = Color.White,
    errorContainer = Color(0xFFF9DEDC).copy(alpha = 0.94f),
    onErrorContainer = Color(0xFF410E0B),
    background = Color(0xFFEDF0F6),
    onBackground = Color(0xFF111318),
    surface = Color(0xFFF4F6FA),
    onSurface = Color(0xFF111318),
    surfaceVariant = Color(0xFFE1E6EF).copy(alpha = 0.88f),
    onSurfaceVariant = Color(0xFF3F4652),
    surfaceDim = Color(0xFFD8DEE9),
    surfaceBright = Color.White.copy(alpha = 0.95f),
    surfaceContainerLowest = Color.White.copy(alpha = 0.92f),
    surfaceContainerLow = Color.White.copy(alpha = 0.78f),
    surfaceContainer = Color.White.copy(alpha = 0.84f),
    surfaceContainerHigh = Color.White.copy(alpha = 0.9f),
    surfaceContainerHighest = Color.White.copy(alpha = 0.95f),
    outline = Color(0xFF6B7280),
    outlineVariant = Color(0xFF9AA3B2)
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

package com.example.ui.theme

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * نظام «الزجاج الملون الحيوي» (اختيار علي 2026-12-23
 * بعد لقطات هاتفه: البطاقات كانت سوداء معتمة والزجاج
 * في الشريط السفلي فقط): أسطح شفافة بتدرج قطري
 * سماوي/بنفسجي/وردي فوق توهج Aurora مموّه، حدود
 * ضوئية متدرجة الألوان، انعكاس علوي خفيف، وظلال
 * ناعمة ملوّنة — هوية واحدة للبطاقات والرقائق
 * والحوارات والشريط السفلي والمشغل المصغر.
 *
 * الأداء: التمويه الحقيقي على طبقة توهج الخلفية وحدها
 * (GeometricBackground، أندرويد 12+)، وبطاقات القوائم
 * طبقات شفافة متدرجة بلا Blur لكل عنصر فلا يتجمد
 * التمرير؛ على الأقدم التدرج الشفاف نفسه بديل آمن.
 * الشفافية محسوبة لبقاء تباين النص الأساسي AA.
 */

/** هل المخطط الحالي داكن؟ من إضاءة الخلفية لا من النظام. */
@Composable
fun isDarkGlassScheme(): Boolean =
    MaterialTheme.colorScheme.background.luminance() < 0.5f

/** ألوان التوهج الحيوية المشتركة: سماوي، بنفسجي، وردي، فيروزي. */
object VividGlass {
    val Cyan = Color(0xFF38E1FF)
    val Violet = Color(0xFF8B5CF6)
    val Pink = Color(0xFFFF5CA8)
    val Teal = Color(0xFF2DD4BF)
    val DeepNavy = Color(0xFF050816)
}

/** تدرج سطح زجاجي ملون: ضوء سماوي أعلى، بنفسجي وسطاً، وردي خفيف أسفل. */
@Composable
fun glassBrush(strength: Float = 1f): Brush {
    val scheme = MaterialTheme.colorScheme
    val dark = isDarkGlassScheme()
    return if (dark) {
        Brush.linearGradient(
            colors = listOf(
                VividGlass.Cyan.copy(alpha = 0.20f * strength),
                VividGlass.Violet.copy(alpha = 0.16f * strength),
                scheme.surfaceContainer.copy(alpha = 0.55f * strength),
                VividGlass.Pink.copy(alpha = 0.10f * strength)
            ),
            start = Offset.Zero,
            end = Offset.Infinite
        )
    } else {
        Brush.linearGradient(
            colors = listOf(
                Color.White.copy(alpha = 0.78f * strength),
                VividGlass.Cyan.copy(alpha = 0.18f * strength),
                VividGlass.Violet.copy(alpha = 0.14f * strength),
                VividGlass.Pink.copy(alpha = 0.10f * strength)
            ),
            start = Offset.Zero,
            end = Offset.Infinite
        )
    }
}

/** حدّ ضوئي متدرج الألوان: سماوي أعلى، أبيض خفيف، بنفسجي/وردي أسفل. */
@Composable
fun glassBorderBrush(): Brush {
    val dark = isDarkGlassScheme()
    return Brush.linearGradient(
        colors = if (dark) {
            listOf(
                VividGlass.Cyan.copy(alpha = 0.55f),
                Color.White.copy(alpha = 0.22f),
                VividGlass.Violet.copy(alpha = 0.45f),
                VividGlass.Pink.copy(alpha = 0.35f)
            )
        } else {
            listOf(
                Color.White.copy(alpha = 0.95f),
                VividGlass.Cyan.copy(alpha = 0.45f),
                VividGlass.Violet.copy(alpha = 0.40f)
            )
        },
        start = Offset.Zero,
        end = Offset.Infinite
    )
}

/**
 * سطح زجاجي كامل لعنصر عائم: ظل ناعم + قصّ + تدرج
 * ملون شفاف + حدّ ضوئي. المحتوى يُرسم فوقه كالمعتاد.
 */
@Composable
fun Modifier.glassSurface(
    shape: Shape,
    elevation: Dp = 10.dp,
    strength: Float = 1f
): Modifier = this
    .shadow(elevation, shape, clip = false)
    .clip(shape)
    .background(glassBrush(strength), shape)
    .border(1.dp, glassBorderBrush(), shape)

/** حدّ ضوئي فقط لبطاقة قائمة أصلاً (حاويتها شفافة من المخطط). */
@Composable
fun Modifier.glassBorder(shape: Shape): Modifier =
    this.border(1.dp, glassBorderBrush(), shape)

/**
 * بطاقة زجاجية ملونة كاملة فوق حاوية شفافة من المخطط:
 * حدّ متدرج + انعكاس علوي خفيف، بلا Blur لكل عنصر.
 */
@Composable
fun Modifier.glassCard(shape: Shape): Modifier = this
    .clip(shape)
    .background(
        Brush.verticalGradient(
            listOf(
                Color.White.copy(
                    alpha = if (isDarkGlassScheme()) 0.07f else 0.35f
                ),
                Color.Transparent
            )
        ),
        shape
    )
    .border(1.dp, glassBorderBrush(), shape)

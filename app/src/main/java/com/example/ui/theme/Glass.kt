package com.example.ui.theme

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * نظام الزجاج الاحترافي (طلب علي 2026-12-22 «واجهة
 * التطبيق احترافية زجاجية»): أسطح شفافة متدرجة فوق
 * خلفية متوهجة مموّهة، حدود ضوئية رقيقة أفتح من الأعلى،
 * وظلال ناعمة تعطي عمقاً — بهوية واحدة للبطاقات
 * والشريط السفلي والمشغل المصغر في الداكن والفاتح.
 *
 * الشفافية محسوبة للقراءة: الحاويات في مخطط الألوان
 * نفسها شبه معتمة (alpha ‏0.78–0.92) فالنص فوقها
 * بتباين WCAG AA، والزجاج الأقوى هنا للعناصر العائمة
 * (شريط/مصغّر) فوق محتوى متحرك. التمويه الحقيقي على
 * طبقة توهج الخلفية في GeometricBackground حيث يدعمه
 * أندرويد، وبديله الآمن التدرج الشفاف نفسه.
 */

/** هل المخطط الحالي داكن؟ من إضاءة الخلفية لا من النظام. */
@Composable
fun isDarkGlassScheme(): Boolean =
    MaterialTheme.colorScheme.background.luminance() < 0.5f

/** تدرج سطح زجاجي: أفتح وأشفّ من الأعلى كزجاج يلتقط الضوء. */
@Composable
fun glassBrush(strength: Float = 1f): Brush {
    val scheme = MaterialTheme.colorScheme
    val dark = isDarkGlassScheme()
    val top = if (dark) {
        Color.White.copy(alpha = 0.14f * strength)
    } else {
        Color.White.copy(alpha = 0.72f * strength)
    }
    val bottom = scheme.surfaceContainer.copy(
        alpha = (if (dark) 0.72f else 0.62f) * strength
    )
    return Brush.verticalGradient(listOf(top, bottom))
}

/** حدّ ضوئي رقيق: خط ضوء علوي يخفت نحو الأسفل. */
@Composable
fun glassBorderBrush(): Brush {
    val dark = isDarkGlassScheme()
    return Brush.verticalGradient(
        listOf(
            Color.White.copy(alpha = if (dark) 0.34f else 0.85f),
            Color.White.copy(alpha = if (dark) 0.08f else 0.35f)
        )
    )
}

/**
 * سطح زجاجي كامل لعنصر عائم: ظل ناعم + قصّ + تدرج
 * شفاف + حدّ ضوئي. المحتوى يُرسم فوقه كالمعتاد.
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

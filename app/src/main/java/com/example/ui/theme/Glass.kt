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
 * نظام «الزجاج الهادئ» (حكم علي 2026-12-26 على
 * v1.0.75: «الواجهة حاليا مشتتة جدا»): لون تمييز
 * واحد، أسطح رمادية/كحلية شفافة منخفضة التشبع،
 * حدّ رقيق بلون واحد خافت، وظل ناعم واحد — بلا
 * توهجات ملونة ولا حدود متدرجة متنافسة ولا بطاقات
 * وردية/بنفسجية. الزخرفة التي لا تخدم الفهم حُذفت؛
 * بقي عمق خفيف يميّز السطح عن الخلفية فقط.
 *
 * الأداء: لا Blur لكل عنصر؛ الخلفية تدرج هادئ ثابت
 * (GeometricBackground) والبطاقات طبقات شفافة.
 * الشفافية محسوبة لبقاء تباين النص الأساسي AA.
 */

/** هل المخطط الحالي داكن؟ من إضاءة الخلفية لا من النظام. */
@Composable
fun isDarkGlassScheme(): Boolean =
    MaterialTheme.colorScheme.background.luminance() < 0.5f

/**
 * تدرج سطح هادئ: إضاءة علوية خفيفة جداً فوق حاوية
 * المخطط، بلا أي لون إضافي.
 */
@Composable
fun glassBrush(strength: Float = 1f): Brush {
    val scheme = MaterialTheme.colorScheme
    val dark = isDarkGlassScheme()
    return Brush.verticalGradient(
        colors = listOf(
            Color.White.copy(
                alpha = (if (dark) 0.05f else 0.55f) * strength
            ),
            scheme.surfaceContainer.copy(alpha = 0.88f * strength)
        )
    )
}

/** حدّ رقيق بلون واحد خافت، أقوى قليلاً في الأعلى. */
@Composable
fun glassBorderBrush(): Brush {
    val dark = isDarkGlassScheme()
    return Brush.verticalGradient(
        colors = if (dark) {
            listOf(
                Color.White.copy(alpha = 0.16f),
                Color.White.copy(alpha = 0.07f)
            )
        } else {
            listOf(
                Color.White.copy(alpha = 0.90f),
                Color.Black.copy(alpha = 0.08f)
            )
        }
    )
}

/**
 * سطح زجاجي هادئ لعنصر عائم: ظل ناعم واحد + قصّ +
 * سطح شفاف + حدّ رقيق.
 */
@Composable
fun Modifier.glassSurface(
    shape: Shape,
    elevation: Dp = 6.dp,
    strength: Float = 1f
): Modifier = this
    .shadow(elevation, shape, clip = false)
    .clip(shape)
    .background(glassBrush(strength), shape)
    .border(1.dp, glassBorderBrush(), shape)

/** حدّ رقيق فقط لبطاقة قائمة أصلاً (حاويتها شفافة من المخطط). */
@Composable
fun Modifier.glassBorder(shape: Shape): Modifier =
    this.border(1.dp, glassBorderBrush(), shape)

/** بطاقة هادئة: إضاءة علوية خفيفة + حدّ رقيق، بلا لون. */
@Composable
fun Modifier.glassCard(shape: Shape): Modifier = this
    .clip(shape)
    .background(
        Brush.verticalGradient(
            listOf(
                Color.White.copy(
                    alpha = if (isDarkGlassScheme()) 0.04f else 0.30f
                ),
                Color.Transparent
            )
        ),
        shape
    )
    .border(1.dp, glassBorderBrush(), shape)

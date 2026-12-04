package com.example.media

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * اختبارات لاحقة المدة الإجمالية لقائمة التشغيل (v1.0.15، البند 231).
 * `formatTotalDurationSuffix` درز نقي بلا Android يعيش في
 * `MediaClassification.kt` بجانب `formatTotalDurationArabic`:
 * مدة صفر أو سالبة (كل المقاطع بلا مدة معروفة) تعني لا لاحقة
 * أصلاً — فلا يظهر «0 دقيقة» في بطاقة القائمة ولا في رأس
 * تفاصيلها؛ أي مدة موجبة تعني « • <الصياغة العربية نفسها>».
 */
class PlaylistDurationSuffixTest {

    @Test
    fun `zero or negative total duration hides the duration part`() {
        assertEquals("", formatTotalDurationSuffix(0L))
        assertEquals("", formatTotalDurationSuffix(-5000L))
    }

    @Test
    fun `less than a minute keeps the existing wording after the bullet`() {
        assertEquals(" • أقل من دقيقة", formatTotalDurationSuffix(30_000L))
    }

    @Test
    fun `positive durations use the bullet plus the Arabic wording`() {
        assertEquals(" • 5 دقائق", formatTotalDurationSuffix(300_000L))
        assertEquals(" • ساعة واحدة", formatTotalDurationSuffix(3_600_000L))
        assertEquals(" • 3 ساعات 20 دقيقة", formatTotalDurationSuffix(12_000_000L))
    }
}

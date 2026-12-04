package com.example.media

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * اختبارات صياغة المدة الإجمالية بالعربية (v1.0.13، البند 152).
 * اختبار JVM عادٍ: `formatTotalDurationArabic` درز نقي بلا Android
 * يعيش في `MediaClassification.kt`، وتستخدمه رؤوس الموسيقى
 * والفيديوهات وقوائم التشغيل على `sumOf { durationMs }`.
 */
class TotalDurationFormatTest {

    @Test
    fun `zero or negative duration shows zero minutes`() {
        assertEquals("0 دقيقة", formatTotalDurationArabic(0L))
        assertEquals("0 دقيقة", formatTotalDurationArabic(-5000L))
    }

    @Test
    fun `less than a minute shows less than a minute`() {
        assertEquals("أقل من دقيقة", formatTotalDurationArabic(30_000L))
        assertEquals("أقل من دقيقة", formatTotalDurationArabic(59_999L))
    }

    @Test
    fun `one and two minutes use the singular and dual forms`() {
        assertEquals("دقيقة واحدة", formatTotalDurationArabic(60_000L))
        assertEquals("دقيقتان", formatTotalDurationArabic(120_000L))
    }

    @Test
    fun `three to ten minutes use the plural form`() {
        assertEquals("5 دقائق", formatTotalDurationArabic(300_000L))
        assertEquals("10 دقائق", formatTotalDurationArabic(600_000L))
    }

    @Test
    fun `eleven minutes and more use the singular noun with the number`() {
        assertEquals("11 دقيقة", formatTotalDurationArabic(660_000L))
        assertEquals("59 دقيقة", formatTotalDurationArabic(3_540_000L))
    }

    @Test
    fun `one and two hours use the singular and dual forms`() {
        assertEquals("ساعة واحدة", formatTotalDurationArabic(3_600_000L))
        assertEquals("ساعتان", formatTotalDurationArabic(7_200_000L))
    }

    @Test
    fun `hours and minutes combine with both plurals`() {
        assertEquals("3 ساعات 20 دقيقة", formatTotalDurationArabic(12_000_000L))
        assertEquals("ساعة واحدة دقيقة واحدة", formatTotalDurationArabic(3_660_000L))
        assertEquals("ساعة واحدة 30 دقيقة", formatTotalDurationArabic(5_400_000L))
        assertEquals("ساعتان 10 دقائق", formatTotalDurationArabic(7_800_000L))
        assertEquals("11 ساعة 5 دقائق", formatTotalDurationArabic(39_900_000L))
    }

    @Test
    fun `seconds are ignored and minutes are floored`() {
        assertEquals("دقيقة واحدة", formatTotalDurationArabic(61_500L))
        assertEquals("ساعة واحدة", formatTotalDurationArabic(3_659_999L))
    }
}

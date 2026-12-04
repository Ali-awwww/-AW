package com.example.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * اختبارات رأس المكتبة (v1.0.16، البند 245 / N4).
 * `formatCountWithDurationSuffix` تركيب من خط واحد فوق درز
 * `formatTotalDurationSuffix` الموجود: مدة صفر أو سالبة (كل
 * المقاطع بلا مدة معروفة) تعني نص العدد وحده بلا « • 0 دقيقة».
 */
class LibraryHeaderDurationTest {

    @Test
    fun `zero total duration shows the count text only`() {
        val header = formatCountWithDurationSuffix("3 فيديو متاح", 0L)
        assertEquals("3 فيديو متاح", header)
        assertFalse(header.contains(" • "))
        assertFalse(header.contains("0 دقيقة"))
    }

    @Test
    fun `positive total duration keeps the bullet plus the Arabic wording`() {
        assertEquals(
            "3 فيديو متاح • 5 دقائق",
            formatCountWithDurationSuffix("3 فيديو متاح", 300_000L)
        )
    }

    @Test
    fun `negative total duration shows the count text only`() {
        val header = formatCountWithDurationSuffix("5 مقطع صوتي", -1000L)
        assertEquals("5 مقطع صوتي", header)
        assertFalse(header.contains(" • "))
    }
}

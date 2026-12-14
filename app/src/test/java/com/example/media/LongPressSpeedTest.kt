package com.example.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * اختبارات سرعة الضغط المطوّل المؤقتة (v1.0.12، البند 191).
 * اختبار JVM عادٍ: الهدف 2.0x وقاعدة العودة درزان نقيان.
 * الإيماءة نفسها (pointerInput في VideoPlayerScreen) لا تعمل
 * في JVM — تُتتبَّع يدوياً: ضغط ثابت بعد مهلة الضغط المطوّل
 * → 2x، والرفع → السرعة السابقة عبر restoreSpeedAfterLongPress.
 */
class LongPressSpeedTest {

    @Test
    fun `long press target is exactly 2x`() {
        assertEquals(2.0f, LONG_PRESS_TEMP_SPEED)
    }

    @Test
    fun `long press target is within the existing speed cap`() {
        // الجولة 26: قائمة السرعة 0.25x–3.0x — 2x ضمنها.
        assertTrue(LONG_PRESS_TEMP_SPEED <= MAX_PLAYBACK_SPEED)
        assertTrue(LONG_PRESS_TEMP_SPEED >= MIN_PLAYBACK_SPEED)
    }

    @Test
    fun `release restores the previous speed unchanged`() {
        assertEquals(1.0f, restoreSpeedAfterLongPress(1.0f))
        assertEquals(1.5f, restoreSpeedAfterLongPress(1.5f))
        assertEquals(0.5f, restoreSpeedAfterLongPress(0.5f))
        assertEquals(2.0f, restoreSpeedAfterLongPress(2.0f))
    }

    @Test
    fun `release clamps a previous speed outside the cap`() {
        // الجولة 26: 3.0x و0.25x داخل المدى فيعودان كما هما،
        // وما خرج عنه يُقصّ إلى حدّيه.
        assertEquals(3.0f, restoreSpeedAfterLongPress(3.0f))
        assertEquals(0.25f, restoreSpeedAfterLongPress(0.25f))
        assertEquals(3.0f, restoreSpeedAfterLongPress(4.0f))
        assertEquals(0.25f, restoreSpeedAfterLongPress(0.1f))
    }
}

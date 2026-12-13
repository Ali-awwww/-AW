package com.example.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * الجولة 23 (حزمة D) — مشغّل وواجهة ضد قمة الفئة:
 * حفظ إيقاف عند التخطي اليدوي، «شغّله تالياً» بنقرة،
 * ترجيع ويدجت، منحنى/نقرة معادل بمدى الجهاز، حفظ
 * سجل الاستئناف عند الإيقاف/البحث، وخطوة ترجمة ثانية.
 */
class ContinuousRound23dTest {

    @Test
    fun `manual skip wraps at both ends`() {
        assertEquals(1, manualSkipTargetIndex(0, 3, true))
        assertEquals(0, manualSkipTargetIndex(2, 3, true))
        assertEquals(2, manualSkipTargetIndex(0, 3, false))
        assertEquals(0, manualSkipTargetIndex(1, 3, false))
        assertEquals(0, manualSkipTargetIndex(0, 1, true))
    }

    @Test
    fun `manual skip with empty or stale index goes nowhere`() {
        assertNull(manualSkipTargetIndex(0, 0, true))
        assertNull(manualSkipTargetIndex(5, 3, true))
        assertNull(manualSkipTargetIndex(-1, 3, false))
    }

    @Test
    fun `manual skip preserves paused state`() {
        assertTrue(shouldPlayAfterManualSkip(true))
        assertFalse(shouldPlayAfterManualSkip(false))
    }

    @Test
    fun `play next target only for far upcoming items`() {
        // الجاري 2: التالي 3، فالبعيد 7 ينتقل إلى 3.
        assertEquals(3, queueMoveToNextTarget(7, 2, 30))
        assertEquals(3, queueMoveToNextTarget(4, 2, 30))
        // التالي أصلاً والجاري والسابق لا نقل لهم.
        assertNull(queueMoveToNextTarget(3, 2, 30))
        assertNull(queueMoveToNextTarget(2, 2, 30))
        assertNull(queueMoveToNextTarget(1, 2, 30))
        assertNull(queueMoveToNextTarget(30, 2, 30))
        assertNull(queueMoveToNextTarget(1, 0, 0))
    }

    @Test
    fun `widget rewind action maps and unknown is ignored`() {
        assertEquals(
            HomeWidgetCommand.REWIND,
            homeWidgetCommandFor(ACTION_WIDGET_REWIND)
        )
        assertNull(homeWidgetCommandFor("com.example.NOPE"))
    }

    @Test
    fun `equalizer curve uses device range not assumed ten`() {
        // جهاز ±15: +15 أعلى المنحنى و-15 أسفله وصفر وسطه.
        assertEquals(
            1f, equalizerCurveNormalized(15, -15, 15), 0.001f
        )
        assertEquals(
            0f, equalizerCurveNormalized(-15, -15, 15), 0.001f
        )
        assertEquals(
            0.5f, equalizerCurveNormalized(0, -15, 15), 0.001f
        )
        // جهاز ±6: +6 يبلغ القمة (كان يقف عند 0.8).
        assertEquals(
            1f, equalizerCurveNormalized(6, -6, 6), 0.001f
        )
        // خارج المدى يُقصّ لا يتجاوز.
        assertEquals(
            1f, equalizerCurveNormalized(99, -10, 10), 0.001f
        )
    }

    @Test
    fun `equalizer tap sets band at tap position`() {
        assertEquals(10, equalizerTapTargetDb(0f, 200f))
        assertEquals(-10, equalizerTapTargetDb(200f, 200f))
        assertEquals(0, equalizerTapTargetDb(100f, 200f))
        assertEquals(5, equalizerTapTargetDb(50f, 200f))
        // مدى جهاز آخر وارتفاع صفر آمن.
        assertEquals(15, equalizerTapTargetDb(0f, 200f, -15, 15))
        assertEquals(0, equalizerTapTargetDb(10f, 0f))
        // نقرة خارج المسار تُقصّ لطرفيه.
        assertEquals(10, equalizerTapTargetDb(-50f, 200f))
        assertEquals(-10, equalizerTapTargetDb(999f, 200f))
    }

    @Test
    fun `history flushes on pause with new position`() {
        assertTrue(
            shouldFlushHistoryEntry(
                sameItem = true,
                isPlaying = false,
                lastPersistedPosMs = 60_000L,
                posMs = 61_000L,
                lastPersistMs = 1_000L,
                nowMs = 1_500L
            )
        )
        // إيقاف بموضع محفوظ أصلاً لا كتابة عبثية.
        assertFalse(
            shouldFlushHistoryEntry(
                sameItem = true,
                isPlaying = false,
                lastPersistedPosMs = 60_000L,
                posMs = 60_000L,
                lastPersistMs = 1_000L,
                nowMs = 1_500L
            )
        )
    }

    @Test
    fun `history flushes on seek jump while playing`() {
        assertTrue(
            shouldFlushHistoryEntry(
                sameItem = true,
                isPlaying = true,
                lastPersistedPosMs = 60_000L,
                posMs = 3_000_000L,
                lastPersistMs = 1_000L,
                nowMs = 1_500L
            )
        )
        // تقدم طبيعي داخل نافذة الخمس ثوانٍ لا يُحفظ فوراً.
        assertFalse(
            shouldFlushHistoryEntry(
                sameItem = true,
                isPlaying = true,
                lastPersistedPosMs = 60_000L,
                posMs = 61_000L,
                lastPersistMs = 1_000L,
                nowMs = 2_000L
            )
        )
        // وبعدها يُحفظ دورياً كما كان.
        assertTrue(
            shouldFlushHistoryEntry(
                sameItem = true,
                isPlaying = true,
                lastPersistedPosMs = 60_000L,
                posMs = 65_000L,
                lastPersistMs = 1_000L,
                nowMs = 6_000L
            )
        )
        // مقطع جديد يُحفظ فوراً دائماً.
        assertTrue(
            shouldFlushHistoryEntry(
                sameItem = false,
                isPlaying = true,
                lastPersistedPosMs = 60_000L,
                posMs = 0L,
                lastPersistMs = 1_000L,
                nowMs = 1_100L
            )
        )
    }

    @Test
    fun `subtitle second step is four quarter steps clamped`() {
        assertEquals(1_000L, steppedSubtitleDelayMs(0L, 4))
        assertEquals(-1_000L, steppedSubtitleDelayMs(0L, -4))
        assertEquals(
            SUBTITLE_DELAY_MAX_MS,
            steppedSubtitleDelayMs(9_800L, 4)
        )
        assertEquals(
            -SUBTITLE_DELAY_MAX_MS,
            steppedSubtitleDelayMs(-9_800L, -4)
        )
    }
}

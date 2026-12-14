package com.example.media

import com.example.ui.screens.volumeStepForFraction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * الجولة 29 (حزمة C) — مشغّل/طابور/ترجمة:
 * معالج خطأ التشغيل داخل مزامنة الطابور، ونسبة
 * دمج/فصل الصوت الحقيقية، ودرجة صوت الإيماءة.
 */
class Round29cPlayerQueueTest {

    @Test
    fun `error skip synced queue targets next`() {
        val plan = resolvePlaybackErrorSkip(
            queueIds = listOf("a", "b", "c"),
            playerIds = listOf("a", "b", "c"),
            playerIndex = 1,
            queueIndex = 1,
            repeat = RepeatState.OFF
        )
        assertEquals(1, plan.failedQueueIndex)
        assertEquals(2, plan.playerTargetIndex)
    }

    @Test
    fun `error skip desynced shorter player stays in bounds`() {
        // الحدّ نفسه: معروض 5 ومشغّل 2، الفاشل آخر
        // المشغّل — مؤشر المعروض (4) كان قفزاً خارج
        // حدود المشغّل ينهار في المستمع.
        val plan = resolvePlaybackErrorSkip(
            queueIds = listOf("a", "b", "c", "d", "e"),
            playerIds = listOf("x", "y"),
            playerIndex = 1,
            queueIndex = 4,
            repeat = RepeatState.OFF
        )
        assertNull(plan.playerTargetIndex)
        assertNull(plan.failedQueueIndex)
    }

    @Test
    fun `error skip desynced names actual failed item`() {
        val plan = resolvePlaybackErrorSkip(
            queueIds = listOf("a", "b", "c"),
            playerIds = listOf("c", "a", "b"),
            playerIndex = 0,
            queueIndex = 0,
            repeat = RepeatState.OFF
        )
        // الفاشل c (موضعه المعروض 2) لا a، والتالي
        // في المشغّل 1 لا في المعروض.
        assertEquals(2, plan.failedQueueIndex)
        assertEquals(1, plan.playerTargetIndex)
    }

    @Test
    fun `error skip duplicate occurrence maps by ordinal`() {
        val plan = resolvePlaybackErrorSkip(
            queueIds = listOf("a", "b", "a"),
            playerIds = listOf("b", "a", "a"),
            playerIndex = 2,
            queueIndex = 0,
            repeat = RepeatState.ALL
        )
        assertEquals(2, plan.failedQueueIndex)
        assertEquals(0, plan.playerTargetIndex)
    }

    @Test
    fun `error skip repeat one escapes to next`() {
        val plan = resolvePlaybackErrorSkip(
            queueIds = listOf("a", "b"),
            playerIds = listOf("a", "b"),
            playerIndex = 0,
            queueIndex = 0,
            repeat = RepeatState.ONE
        )
        assertEquals(1, plan.playerTargetIndex)
    }

    @Test
    fun `error skip single corrupt item does not loop`() {
        val plan = resolvePlaybackErrorSkip(
            queueIds = listOf("a"),
            playerIds = listOf("a"),
            playerIndex = 0,
            queueIndex = 0,
            repeat = RepeatState.ALL
        )
        assertNull(plan.playerTargetIndex)
        assertEquals(0, plan.failedQueueIndex)
    }

    @Test
    fun `mux percent from sample time within phase`() {
        assertEquals(0, muxPhasePercent(0L, 100L, 0, 50))
        assertEquals(25, muxPhasePercent(50L, 100L, 0, 50))
        assertEquals(75, muxPhasePercent(50L, 100L, 50, 100))
        // نهاية المرحلة لا تُقال قبل اكتمالها فعلاً.
        assertEquals(49, muxPhasePercent(100L, 100L, 0, 50))
        assertEquals(99, muxPhasePercent(100L, 100L, 0, 100))
        assertEquals(99, muxPhasePercent(500L, 100L, 0, 100))
        assertEquals(0, muxPhasePercent(-5L, 100L, 0, 100))
    }

    @Test
    fun `mux percent unknown duration stays indeterminate`() {
        assertNull(muxPhasePercent(50L, 0L, 0, 100))
        assertNull(muxPhasePercent(50L, -1L, 0, 100))
    }

    @Test
    fun `volume gesture step rounds to nearest`() {
        assertEquals(0, volumeStepForFraction(0f, 15))
        assertEquals(15, volumeStepForFraction(1f, 15))
        // 99% كانت درجة دون القصوى بالاقتطاع.
        assertEquals(15, volumeStepForFraction(0.99f, 15))
        assertEquals(8, volumeStepForFraction(0.5f, 15))
        assertEquals(0, volumeStepForFraction(Float.NaN, 15))
        assertEquals(0, volumeStepForFraction(0.5f, 0))
    }

    @Test
    fun `ass leading font colors border shadow spacing lift`() {
        val ass = """
            [V4+ Styles]
            Format: Name, Fontname, Fontsize, PrimaryColour, SecondaryColour, OutlineColour, BackColour, Bold, Italic, Underline, StrikeOut, ScaleX, ScaleY, Spacing, Angle, BorderStyle, Outline, Shadow, Alignment, MarginL, MarginR, MarginV, Encoding
            Style: Default,Arial,48,&H00FFFFFF,&H000000FF,&H00000000,&H00000000,0,0,0,0,100,100,0,0,1,2,0,2,10,10,10,1

            [Events]
            Format: Layer, Start, End, Style, Name, MarginL, MarginR, MarginV, Effect, Text
            Dialogue: 0,0:00:01.00,0:00:03.00,Default,,0,0,0,,{\fnCairo\3c&HFF0000&\3a&H80&\bord4\shad2\fsp1.5}سطر
        """.trimIndent()
        val out = enhanceAssSubtitle(ass)
        // خط وألوان حدّ بشفافية وحدّ وظل وتباعد في
        // النمط المولّد، والسطر يشير إليه.
        assertTrue(
            out.contains(
                "Style: AWGen1,Cairo,48,&H00FFFFFF," +
                    "&H000000FF,&H80FF0000,&H00000000"
            )
        )
        assertTrue(out.contains(",1.5,0,1,4,2,2,"))
        assertTrue(out.contains(",AWGen1,,0,0,0,,{\\fnCairo"))
        // ثابت عند التكرار: لا AWGen ثانٍ.
        assertEquals(out, enhanceAssSubtitle(out))
    }

    @Test
    fun `ass midline font change still blocks lift`() {
        val ass = """
            [V4+ Styles]
            Format: Name, Fontname, Fontsize, PrimaryColour, SecondaryColour, OutlineColour, BackColour, Bold, Italic, Underline, StrikeOut, ScaleX, ScaleY, Spacing, Angle, BorderStyle, Outline, Shadow, Alignment, MarginL, MarginR, MarginV, Encoding
            Style: Default,Arial,48,&H00FFFFFF,&H000000FF,&H00000000,&H00000000,0,0,0,0,100,100,0,0,1,2,0,2,10,10,10,1

            [Events]
            Format: Layer, Start, End, Style, Name, MarginL, MarginR, MarginV, Effect, Text
            Dialogue: 0,0:00:01.00,0:00:03.00,Default,,0,0,0,,{\fnCairo}أول {\fnArial}ثانٍ
        """.trimIndent()
        assertEquals(ass, enhanceAssSubtitle(ass))
    }
}

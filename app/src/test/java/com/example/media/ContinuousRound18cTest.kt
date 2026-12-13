package com.example.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * الجولة 18 (حزمة C) — درزات نقية لتأخير الترجمة
 * ولونها: تأخير موجب يؤخّر الظهور وسالب يقدّمه بخطوات
 * ربع ثانية حتى ±10 ثوانٍ، وقيم محفوظة فاسدة لا
 * تُستعاد كما هي، و«افتراضي» وحده بلا لون مفروض.
 */
class ContinuousRound18cTest {

    @Test
    fun resolveSubtitleDelayDefaultsAndClamps() {
        assertEquals(0L, resolveSubtitleDelayMs(null))
        assertEquals(750L, resolveSubtitleDelayMs(750L))
        assertEquals(-750L, resolveSubtitleDelayMs(-750L))
        assertEquals(
            SUBTITLE_DELAY_MAX_MS,
            resolveSubtitleDelayMs(999_999L)
        )
        assertEquals(
            -SUBTITLE_DELAY_MAX_MS,
            resolveSubtitleDelayMs(-999_999L)
        )
    }

    @Test
    fun steppedDelayMovesQuarterSecondAndStopsAtLimit() {
        assertEquals(250L, steppedSubtitleDelayMs(0L, 1))
        assertEquals(-250L, steppedSubtitleDelayMs(0L, -1))
        assertEquals(0L, steppedSubtitleDelayMs(250L, -1))
        assertEquals(
            SUBTITLE_DELAY_MAX_MS,
            steppedSubtitleDelayMs(SUBTITLE_DELAY_MAX_MS, 1)
        )
        assertEquals(
            -SUBTITLE_DELAY_MAX_MS,
            steppedSubtitleDelayMs(-SUBTITLE_DELAY_MAX_MS, -1)
        )
    }

    @Test
    fun renderPositionShiftsOppositeToDelay() {
        // بلا تأخير: الموضع كما هو حرفياً.
        assertEquals(
            5_000_000L, subtitleRenderPositionUs(5_000_000L, 0L)
        )
        // تأخير موجب: العارض يرى موضعاً أبكر فتظهر
        // الجملة متأخرة عن الصوت.
        assertEquals(
            4_500_000L, subtitleRenderPositionUs(5_000_000L, 500L)
        )
        // سالب: يرى موضعاً لاحقاً فتظهر الجملة مبكرة.
        assertEquals(
            5_500_000L, subtitleRenderPositionUs(5_000_000L, -500L)
        )
        // أول المقطع مع تأخير موجب: موضع سالب يعني لا
        // جملة بعد، لا تقييد بصفر يُظهرها فوراً.
        assertEquals(
            -4_000_000L,
            subtitleRenderPositionUs(1_000_000L, 5_000L)
        )
        // تأخير خارج النطاق يُقيَّد قبل الإزاحة.
        assertEquals(
            5_000_000L - SUBTITLE_DELAY_MAX_MS * 1000L,
            subtitleRenderPositionUs(5_000_000L, 999_999L)
        )
    }

    @Test
    fun formatDelayIsHonestAndTrimmed() {
        assertEquals("بدون تأخير", formatSubtitleDelayMs(0L))
        assertEquals("+0.25 ث", formatSubtitleDelayMs(250L))
        assertEquals("-0.5 ث", formatSubtitleDelayMs(-500L))
        assertEquals("+1 ث", formatSubtitleDelayMs(1_000L))
        assertEquals("-1.5 ث", formatSubtitleDelayMs(-1_500L))
        assertEquals("+10 ث", formatSubtitleDelayMs(999_999L))
    }

    @Test
    fun subtitleColorsDefaultIsOnlyUnforcedOption() {
        val ids = SUBTITLE_COLOR_OPTIONS.map { it.id }
        assertEquals(ids.distinct(), ids)
        assertEquals("default", ids.first())
        assertNull(SUBTITLE_COLOR_OPTIONS.first().argb)
        assertTrue(
            SUBTITLE_COLOR_OPTIONS.drop(1).all { it.argb != null }
        )
        // كل لون مفروض معتم تماماً (ألفا FF) فلا ترجمة
        // شبه شفافة بالخطأ.
        assertTrue(
            SUBTITLE_COLOR_OPTIONS.mapNotNull { it.argb }
                .all { (it ushr 24) == 0xFF }
        )
    }

    @Test
    fun resolveSubtitleColorRejectsUnknownIds() {
        assertEquals("default", resolveSubtitleColorId(null))
        assertEquals("default", resolveSubtitleColorId("bogus"))
        assertEquals("yellow", resolveSubtitleColorId("yellow"))
        assertEquals(
            "yellow", subtitleColorOption("yellow").id
        )
        assertEquals(
            "default", subtitleColorOption("bogus").id
        )
    }
}

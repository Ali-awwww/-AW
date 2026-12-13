package com.example.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * الجولة 17 (حزمة C، تدقيق P3 بندا 48 و51) — درزات
 * نقية لحجم خط الترجمة: مضاعفات لحجم Media3 الافتراضي
 * (0.0533 من ارتفاع الفيديو)، وقيمة محفوظة فاسدة لا
 * تُستعاد كما هي.
 */
class ContinuousRound17cTest {

    @Test
    fun subtitleSizeOptionsIncludeDefaultAndAreOrdered() {
        assertTrue(1.0f in SUBTITLE_TEXT_SIZE_OPTIONS)
        assertEquals(
            SUBTITLE_TEXT_SIZE_OPTIONS.sorted(),
            SUBTITLE_TEXT_SIZE_OPTIONS
        )
    }

    @Test
    fun resolveSubtitleScaleDefaultsAndClamps() {
        assertEquals(1.0f, resolveSubtitleTextSizeScale(null), 0f)
        assertEquals(1.25f, resolveSubtitleTextSizeScale(1.25f), 0f)
        assertEquals(
            SUBTITLE_TEXT_SIZE_OPTIONS.first(),
            resolveSubtitleTextSizeScale(0f),
            0f
        )
        assertEquals(
            SUBTITLE_TEXT_SIZE_OPTIONS.last(),
            resolveSubtitleTextSizeScale(99f),
            0f
        )
        assertEquals(
            SUBTITLE_TEXT_SIZE_OPTIONS.first(),
            resolveSubtitleTextSizeScale(-3f),
            0f
        )
    }

    @Test
    fun fractionalTextSizeIsDefaultTimesScale() {
        assertEquals(
            SUBTITLE_DEFAULT_TEXT_SIZE_FRACTION,
            subtitleFractionalTextSize(1.0f),
            0.000001f
        )
        assertEquals(
            SUBTITLE_DEFAULT_TEXT_SIZE_FRACTION * 1.5f,
            subtitleFractionalTextSize(1.5f),
            0.000001f
        )
        // خارج النطاق يُقيَّد قبل الضرب فلا خط عملاق/معدوم.
        assertEquals(
            SUBTITLE_DEFAULT_TEXT_SIZE_FRACTION * 2.0f,
            subtitleFractionalTextSize(99f),
            0.000001f
        )
    }
}

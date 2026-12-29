package com.example.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * قرار علي 2026-12-28: عند مشاركة رابط للتنزيل تفتح
 * شاشة اختيار الجودة والجودة الأصلية محددة افتراضياً،
 * والمستخدم يستطيع تغييرها من القائمة نفسها.
 */
class OriginalQualityDefaultTest {

    private fun option(
        quality: FacebookVideoQuality,
        url: String,
        size: Long = -1L,
        label: String? = null,
        width: Int = 0,
        height: Int = 0
    ) = ResolvedMediaOption(quality, url, size, label = label, width = width, height = height)

    @Test
    fun `original quality is the highest rung not the smallest`() {
        val sd = option(FacebookVideoQuality.SD, "https://x/sd.mp4", 10_000_000L)
        val hd = option(FacebookVideoQuality.HD, "https://x/hd.mp4", 50_000_000L)
        assertEquals(hd, selectOriginalQualityOption(listOf(sd, hd)))
        assertEquals(hd, selectOriginalQualityOption(listOf(hd, sd)))
    }

    @Test
    fun `original quality picks 1080 over lower dash rungs`() {
        val options = listOf(
            option(FacebookVideoQuality.P360, "https://x/360.mp4"),
            option(FacebookVideoQuality.P1080, "https://x/1080.mp4"),
            option(FacebookVideoQuality.P720, "https://x/720.mp4")
        )
        assertEquals(FacebookVideoQuality.P1080, selectOriginalQualityOption(options)?.quality)
    }

    @Test
    fun `unknown original file wins over measured rungs`() {
        val original = option(FacebookVideoQuality.UNKNOWN, "https://x/original.mp4")
        val p1080 = option(FacebookVideoQuality.P1080, "https://x/1080.mp4", 90_000_000L)
        assertEquals(original, selectOriginalQualityOption(listOf(p1080, original)))
    }

    @Test
    fun `measured height breaks a rank tie`() {
        val hd720 = option(FacebookVideoQuality.HD, "https://x/720.mp4", width = 1280, height = 720)
        val hd1080 = option(FacebookVideoQuality.HD, "https://x/1080.mp4", width = 1920, height = 1080)
        assertEquals(hd1080, selectOriginalQualityOption(listOf(hd720, hd1080)))
    }

    @Test
    fun `original quality never picks audio only and never from nothing`() {
        assertNull(
            selectOriginalQualityOption(
                listOf(option(FacebookVideoQuality.AUDIO_ONLY, "https://x/a.m4a"))
            )
        )
        assertNull(selectOriginalQualityOption(emptyList()))
    }

    @Test
    fun `original quality stays within the first labelled work`() {
        val firstSd = option(FacebookVideoQuality.SD, "https://x/1-sd.mp4", label = "فيديو 1")
        val firstHd = option(FacebookVideoQuality.HD, "https://x/1-hd.mp4", label = "فيديو 1")
        val second1080 = option(FacebookVideoQuality.P1080, "https://x/2.mp4", label = "فيديو 2")
        assertEquals(
            firstHd,
            selectOriginalQualityOption(listOf(firstSd, second1080, firstHd))
        )
    }
}

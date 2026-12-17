package com.example.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * الجولة 35 (حزمة أ) — عيبا كونان:
 * 1) نطاق تهيئة HLS بلا إزاحة BYTERANGE="720" صالح
 *    (RFC 8216: الإزاحة اختيارية وغيابها يعني 0).
 * 2) رابط إنستغرام المسبوق باسم المستخدم قانوني.
 */
class Round35aTest {

    @Test
    fun `hls init byte range without offset starts at zero`() {
        val media = """
            #EXTM3U
            #EXT-X-VERSION:7
            #EXT-X-MAP:URI="movie.mp4",BYTERANGE="720"
            #EXTINF:6.0,
            #EXT-X-BYTERANGE:100000@720
            movie.mp4
            #EXT-X-ENDLIST
        """.trimIndent()
        val parsed = parseHlsPlaylist(
            "https://c/v/index.m3u8", media
        )
        assertFalse(parsed.initRangeMalformed)
        assertEquals(
            HlsSegment("https://c/v/movie.mp4", 720L, 0L),
            parsed.initSegment
        )
    }

    @Test
    fun `hls init byte range with dangling at sign is malformed`() {
        val media = """
            #EXTM3U
            #EXT-X-MAP:URI="movie.mp4",BYTERANGE="720@"
            #EXTINF:6.0,
            seg1.m4s
            #EXT-X-ENDLIST
        """.trimIndent()
        val parsed = parseHlsPlaylist(
            "https://c/v/index.m3u8", media
        )
        assertTrue(parsed.initRangeMalformed)
    }

    @Test
    fun `instagram username prefixed post urls are canonical`() {
        assertTrue(
            isCanonicalVideoUrl(
                "Instagram",
                "https://www.instagram.com/some.user/reel/Cabc123XYZ/"
            )
        )
        assertTrue(
            isCanonicalVideoUrl(
                "Instagram",
                "https://www.instagram.com/some.user/p/Cabc123XYZ/"
            )
        )
        assertTrue(
            isCanonicalVideoUrl(
                "Instagram",
                "https://www.instagram.com/reel/Cabc123XYZ/"
            )
        )
        assertFalse(
            isCanonicalVideoUrl(
                "Instagram",
                "https://www.instagram.com/some.user/"
            )
        )
    }
}

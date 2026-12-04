package com.example.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * اختبارات اسم ملف التنزيل الاحتياطي حسب نوع الوسائط (v1.0.13، 203).
 * اختبار JVM عادٍ: الدرز النقية الثلاث — `fallbackExtensionForMediaType`
 * و`sanitizeFileName` و`retypeInventedFallbackName` — بلا Android.
 * الاختبار المميِّز: صوت بلا MIME معروف ينتهي بـ `.mp3` لا `.mp4` —
 * كود ما قبل الإصلاح كان يسقط على `mp4` دائماً في
 * `extractFileName` وعلى `media_<زمن>.mp4` في `sanitizeFileName`.
 */
class DownloadFileNameFallbackTest {

    // --- fallbackExtensionForMediaType: نوع MIME معروف أولاً ---

    @Test
    fun `known mime still wins over the media type`() {
        assertEquals("flac", fallbackExtensionForMediaType("audio/flac", MediaType.AUDIO))
        assertEquals("flac", fallbackExtensionForMediaType("audio/flac", null))
        assertEquals("mp4", fallbackExtensionForMediaType("video/mp4", MediaType.VIDEO))
        assertEquals("mpg", fallbackExtensionForMediaType("video/mpeg", MediaType.VIDEO))
    }

    @Test
    fun `unknown mime falls back to mp3 for audio and mp4 for video`() {
        assertEquals("mp3", fallbackExtensionForMediaType("audio/x-unknown", MediaType.AUDIO))
        assertEquals("mp3", fallbackExtensionForMediaType(null, MediaType.AUDIO))
        assertEquals("mp4", fallbackExtensionForMediaType(null, MediaType.VIDEO))
        assertEquals("mp4", fallbackExtensionForMediaType(null, null))
        assertEquals("mp3", fallbackExtensionForMediaType("application/octet-stream", MediaType.AUDIO))
        assertEquals("mp4", fallbackExtensionForMediaType("application/octet-stream", MediaType.VIDEO))
    }

    // --- sanitizeFileName: الاسم الفارغ حسب نوع الوسائط ---

    @Test
    fun `blank name becomes media timestamp with mp3 for audio`() {
        val name = sanitizeFileName("", MediaType.AUDIO)
        assertTrue(name.startsWith("media_"))
        assertTrue(name.endsWith(".mp3"))
    }

    @Test
    fun `blank name becomes media timestamp with mp4 for video`() {
        val name = sanitizeFileName("   ", MediaType.VIDEO)
        assertTrue(name.startsWith("media_"))
        assertTrue(name.endsWith(".mp4"))
    }

    @Test
    fun `real names are cleaned but never retyped`() {
        assertEquals("song.mp3", sanitizeFileName("song.mp3", MediaType.AUDIO))
        assertEquals("song.mp3", sanitizeFileName("song.mp3", MediaType.VIDEO))
        assertEquals("a_b_c.mp3", sanitizeFileName("a/b:c.mp3", MediaType.AUDIO))
        assertEquals("song.mp3", sanitizeFileName("  song.mp3  ", MediaType.VIDEO))
    }

    // --- retypeInventedFallbackName: الاسم المخترَع وحده يُعاد تنميطه ---

    @Test
    fun `invented fallback name is retyped to the chosen media type`() {
        assertEquals("media_1234.mp3", retypeInventedFallbackName("media_1234.mp4", MediaType.AUDIO))
        assertEquals("media_1234.mp4", retypeInventedFallbackName("media_1234.mp3", MediaType.VIDEO))
    }

    @Test
    fun `invented fallback name is unchanged when it already matches the type`() {
        assertEquals("media_1234.mp3", retypeInventedFallbackName("media_1234.mp3", MediaType.AUDIO))
        assertEquals("media_1234.mp4", retypeInventedFallbackName("media_1234.mp4", MediaType.VIDEO))
    }

    @Test
    fun `server or user names are never retyped`() {
        assertEquals("my-song.mp4", retypeInventedFallbackName("my-song.mp4", MediaType.AUDIO))
        assertEquals("download_1234.mp4", retypeInventedFallbackName("download_1234.mp4", MediaType.AUDIO))
        assertEquals("media_live.mp4", retypeInventedFallbackName("media_live.mp4", MediaType.AUDIO))
    }
}

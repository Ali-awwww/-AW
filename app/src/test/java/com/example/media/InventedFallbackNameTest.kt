package com.example.media

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * اختبارات كشف الاسم الاحتياطي المخترَع (v1.0.14، البند 203 — بقية).
 * `isInventedFallbackName` درز نقي يعيش في `MediaPlayerViewModel.kt`
 * ويشارك نمطه مع `retypeInventedFallbackName` (مصدر واحد)؛
 * تستخدمه بطاقة فحص الرابط لإخفاء الاسم الملفَّق
 * (`media_<أرقام>.mp4`) حتى يختار المستخدم «فيديو» أو «صوت».
 */
class InventedFallbackNameTest {

    @Test
    fun `invented fallback names are detected`() {
        assertTrue(isInventedFallbackName("media_1234.mp4"))
        assertTrue(isInventedFallbackName("media_0.mp3"))
        assertTrue(isInventedFallbackName("media_99999.mp4"))
        assertTrue(isInventedFallbackName("media_7.mp3"))
    }

    @Test
    fun `other extensions are not invented names`() {
        assertFalse(isInventedFallbackName("media_1234.mkv"))
        assertFalse(isInventedFallbackName("media_1234.mp3.bak"))
    }

    @Test
    fun `names without digits or without extension are not invented`() {
        assertFalse(isInventedFallbackName("media_abc.mp4"))
        assertFalse(isInventedFallbackName("media_.mp4"))
        assertFalse(isInventedFallbackName("media_1234"))
        assertFalse(isInventedFallbackName("media.mp4"))
    }

    @Test
    fun `server and user names are not invented`() {
        assertFalse(isInventedFallbackName("song.mp3"))
        assertFalse(isInventedFallbackName("my media_1234.mp4"))
        assertFalse(isInventedFallbackName("download_1234.mp4"))
        assertFalse(isInventedFallbackName("media_1234.mp4 "))
        assertFalse(isInventedFallbackName(""))
    }

    @Test
    fun `trailing newline is not an invented name`() {
        // v1.0.15 (QA F3): `$` قبل سطر جديد أخير لا يطابق في
        // Kotlin لأن `matches()` تستهلك الإدخال كاملاً؛ هذا
        // الاختبار يحرس السلوك بعد التثبيت بـ `\z` أيضاً.
        assertFalse(isInventedFallbackName("media_1234.mp4\n"))
        assertFalse(isInventedFallbackName("media_1234.mp4\r\n"))
    }
}

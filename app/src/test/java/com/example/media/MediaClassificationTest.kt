package com.example.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * اختبارات المصدر الواحد للتصنيف (البنود 131 و132 و146، v1.0.8).
 * اختبار JVM عادٍ: `MediaClassification.kt` خالٍ من Android.
 */
class MediaClassificationTest {

    // --- البند 131: مطابقة المضيف لا السلسلة النصية ---

    @Test
    fun `box com and firefox com are NOT X pages`() {
        assertNull(detectExternalPlatform("https://box.com/s/abc123/file.mp4"))
        assertNull(detectExternalPlatform("https://www.box.com/shared/file.mp4"))
        assertNull(detectExternalPlatform("https://firefox.com/en-US/download.mp3"))
        assertNull(detectExternalPlatform("https://www.firefox.com/file.mp4"))
        // مسار يحوي x.com داخل نطاق آخر ليس X.
        assertNull(detectExternalPlatform("https://example.com/x.com/video.mp4"))
        assertNull(detectExternalPlatform("https://example.com/download?next=x.com"))
    }

    @Test
    fun `x com and twitter com are still detected as X`() {
        assertEquals("X / Twitter", detectExternalPlatform("https://x.com/user/status/123"))
        assertEquals("X / Twitter", detectExternalPlatform("https://mobile.x.com/user/status/123"))
        assertEquals("X / Twitter", detectExternalPlatform("https://sub.x.com/video.mp4"))
        assertEquals("X / Twitter", detectExternalPlatform("https://twitter.com/user/status/123"))
        assertEquals("X / Twitter", detectExternalPlatform("https://mobile.twitter.com/user/status/123"))
        // مضيف بأحرف كبيرة ما زال يُكتشف.
        assertEquals("X / Twitter", detectExternalPlatform("https://X.COM/user/status/123"))
    }

    @Test
    fun `other platforms keep their mapping and substring lookalikes are rejected`() {
        assertEquals("YouTube", detectExternalPlatform("https://www.youtube.com/watch?v=abc"))
        assertEquals("YouTube", detectExternalPlatform("https://youtu.be/abc"))
        assertNull(detectExternalPlatform("https://notyoutube.com/watch?v=abc"))
        assertNull(detectExternalPlatform("https://youtube.com.evil.com/watch"))
        assertEquals("Instagram", detectExternalPlatform("https://www.instagram.com/p/abc/"))
        assertNull(detectExternalPlatform("https://notinstagram.com/p/abc/"))
        assertEquals("TikTok", detectExternalPlatform("https://www.tiktok.com/@user/video/1"))
        assertEquals("Facebook", detectExternalPlatform("https://www.facebook.com/watch/?v=1"))
        assertEquals("Facebook", detectExternalPlatform("https://fb.watch/abc/"))
        assertNull(detectExternalPlatform("https://example.com/video.mp4"))
        assertNull(detectExternalPlatform("not a url"))
    }

    @Test
    fun `host extraction handles port userinfo and query`() {
        assertEquals("x.com", extractUrlHost("https://user:pass@x.com:8443/status/1?x=2"))
        assertEquals("box.com", extractUrlHost("https://box.com:443/s/file.mp4"))
        assertNull(extractUrlHost("x.com/no-scheme"))
        assertNull(extractUrlHost(""))
    }

    // --- البند 132: فيديو يُصنَّف فيديو لا صوتاً ---

    @Test
    fun `mov avi flv 3gp classify as video`() {
        assertEquals(MediaType.VIDEO, classifyMedia("clip.mov", ""))
        assertEquals(MediaType.VIDEO, classifyMedia("clip.avi", ""))
        assertEquals(MediaType.VIDEO, classifyMedia("clip.flv", ""))
        assertEquals(MediaType.VIDEO, classifyMedia("clip.3gp", ""))
        // والكشف نفسه الذي يستخدمه الاستيراد المتعدد:
        assertEquals(true, isVideoFile("clip.mov", null))
        assertEquals(true, isVideoFile("clip.avi", null))
        assertEquals(true, isVideoFile("clip.flv", "application/octet-stream"))
        assertEquals(true, isVideoFile("clip.3gp", ""))
        assertEquals(false, isVideoFile("song.mp3", null))
        assertEquals(false, isVideoFile("song.flac", "audio/flac"))
    }

    @Test
    fun `flac opus mka wma aiff resolve to their correct MIME types`() {
        assertEquals("audio/flac", resolveMimeTypeForFile("song.flac", null, MediaType.AUDIO))
        assertEquals("audio/opus", resolveMimeTypeForFile("song.opus", null, MediaType.AUDIO))
        assertEquals("audio/x-matroska", resolveMimeTypeForFile("song.mka", null, MediaType.AUDIO))
        assertEquals("audio/x-ms-wma", resolveMimeTypeForFile("song.wma", null, MediaType.AUDIO))
        assertEquals("audio/aiff", resolveMimeTypeForFile("song.aiff", null, MediaType.AUDIO))
        assertEquals("video/quicktime", resolveMimeTypeForFile("clip.mov", null, MediaType.VIDEO))
        assertEquals("video/x-msvideo", resolveMimeTypeForFile("clip.avi", null, MediaType.VIDEO))
        assertEquals("video/x-flv", resolveMimeTypeForFile("clip.flv", null, MediaType.VIDEO))
        assertEquals("video/3gpp", resolveMimeTypeForFile("clip.3gp", null, MediaType.VIDEO))
    }

    @Test
    fun `server mime wins and octet-stream falls back to extension`() {
        assertEquals(
            "audio/mpeg",
            resolveMimeTypeForFile("song.flac", "audio/mpeg", MediaType.AUDIO)
        )
        assertEquals(
            "audio/flac",
            resolveMimeTypeForFile("song.flac", "application/octet-stream", MediaType.AUDIO)
        )
        assertEquals(
            "audio/flac",
            resolveMimeTypeForFile("song.flac", "", MediaType.AUDIO)
        )
        // امتداد غير معروف: الاحتياطي حسب نوع الوسائط كما كان.
        assertEquals("audio/mpeg", resolveMimeTypeForFile("mystery.bin", null, MediaType.AUDIO))
        assertEquals("video/mp4", resolveMimeTypeForFile("mystery.bin", null, MediaType.VIDEO))
    }

    // --- البند 146: تصنيف MIME غير حساس لحالة الأحرف ---

    @Test
    fun `uppercase MIME types classify correctly`() {
        assertEquals(MediaType.AUDIO, classifyMedia("mystery.bin", "AUDIO/MPEG"))
        assertEquals(MediaType.VIDEO, classifyMedia("mystery.bin", "VIDEO/MP4"))
        assertEquals(MediaType.AUDIO, classifyMedia("mystery.bin", "Audio/Mpeg"))
        assertEquals(true, isVideoFile("mystery.bin", "VIDEO/MP4"))
        // ملف بلا امتداد معروف ونوع بأحرف كبيرة كان يسقط قبل الإصلاح.
        assertEquals(MediaType.AUDIO, classifyMedia("noext", "AUDIO/MPEG"))
    }

    // --- الاتساق: القوائم القديمة مرايا للمصدر الواحد ---

    @Test
    fun `legacy folder extension sets mirror the single source of truth`() {
        assertEquals(MEDIA_AUDIO_EXTENSIONS, FOLDER_AUDIO_EXTENSIONS)
        assertEquals(MEDIA_VIDEO_EXTENSIONS, FOLDER_VIDEO_EXTENSIONS)
        assertEquals(MediaType.VIDEO, classifyFolderMedia("clip.mov", ""))
        assertEquals(MediaType.AUDIO, classifyFolderMedia("song.flac", "AUDIO/FLAC"))
    }

    // --- البند 132 (إصلاح D1): فحص الرابط المباشر يستخدم المصدر الواحد ---

    @Test
    fun `direct url inspection classifies flac opus mka wma aiff as audio with generic mime`() {
        // هذا بالضبط ما يستدعيه inspectDirectUrl الآن في الفرع العادي:
        // classifyMedia(fileName, mime ?: "") — فالخادم الذي يرسل
        // application/octet-stream لا يخفي صوتاً عن التصنيف بعد الآن.
        assertEquals(MediaType.AUDIO, classifyMedia("song.flac", "application/octet-stream"))
        assertEquals(MediaType.AUDIO, classifyMedia("song.opus", "application/octet-stream"))
        assertEquals(MediaType.AUDIO, classifyMedia("song.mka", "application/octet-stream"))
        assertEquals(MediaType.AUDIO, classifyMedia("song.wma", "application/octet-stream"))
        assertEquals(MediaType.AUDIO, classifyMedia("song.aiff", "application/octet-stream"))
        // بلا MIME إطلاقاً (mime ?: "") — الاحتياط بالامتداد.
        assertEquals(MediaType.AUDIO, classifyMedia("song.flac", ""))
        // والفيديو ما زال فيديو مع MIME عام.
        assertEquals(MediaType.VIDEO, classifyMedia("clip.mov", "application/octet-stream"))
        assertEquals(MediaType.VIDEO, classifyMedia("clip.mp4", ""))
    }

    @Test
    fun `catch branch extension classification covers opus mka and wav`() {
        // هذا بالضبط ما يستدعيه فرع catch في inspectDirectUrl الآن:
        // classifyMediaByExtension(fallbackName) — وكان قبل الإصلاح
        // يفحص mp3/m4a فقط فيسقط حتى .wav إلى فيديو.
        assertEquals(MediaType.AUDIO, classifyMediaByExtension("song.opus"))
        assertEquals(MediaType.AUDIO, classifyMediaByExtension("song.mka"))
        assertEquals(MediaType.AUDIO, classifyMediaByExtension("song.wav"))
        assertEquals(MediaType.AUDIO, classifyMediaByExtension("song.flac"))
        assertEquals(MediaType.VIDEO, classifyMediaByExtension("clip.mov"))
        assertNull(classifyMediaByExtension("mystery.bin"))
    }

    // --- البند 156: نوع MIME ← امتداد من المصدر الواحد ---

    @Test
    fun `audio flac mime maps to flac not mp4`() {
        assertEquals("flac", extensionForMimeType("audio/flac"))
    }

    @Test
    fun `common mime types map to their own extensions`() {
        assertEquals("mp3", extensionForMimeType("audio/mpeg"))
        assertEquals("m4a", extensionForMimeType("audio/mp4"))
        assertEquals("mp4", extensionForMimeType("video/mp4"))
        assertEquals("webm", extensionForMimeType("video/webm"))
        assertEquals("aac", extensionForMimeType("audio/aac"))
        assertEquals("wav", extensionForMimeType("audio/wav"))
        assertEquals("opus", extensionForMimeType("audio/opus"))
        assertEquals("mkv", extensionForMimeType("video/x-matroska"))
        assertEquals("mov", extensionForMimeType("video/quicktime"))
    }

    @Test
    fun `mime lookup ignores case parameters and known aliases`() {
        assertEquals("flac", extensionForMimeType("Audio/FLAC"))
        assertEquals("flac", extensionForMimeType("audio/flac; charset=utf-8"))
        assertEquals("webm", extensionForMimeType("audio/webm"))
        assertEquals("wav", extensionForMimeType("audio/x-wav"))
    }

    @Test
    fun `unknown mime types return null`() {
        assertNull(extensionForMimeType("application/octet-stream"))
        assertNull(extensionForMimeType("text/html"))
        assertNull(extensionForMimeType(""))
    }

    // --- v1.0.11 (N2): تصحيح تعييني video/mpeg و audio/mp3 ---

    @Test
    fun `video mpeg maps to mpg not mp4 or mp3`() {
        // `video/mpeg` نوع MPEG-1/2 القياسي وامتداده الصحيح `mpg`:
        // كان قبل الإصلاح يعود null فيسقط على الاحتياطي `mp4` في
        // `extractFileName`، والمطابقة النصية القديمة كانت تعطي `mp3`.
        assertEquals("mpg", extensionForMimeType("video/mpeg"))
        assertEquals("mpg", extensionForMimeType("Video/MPEG"))
        assertEquals("mpg", extensionForMimeType("video/mpeg; charset=binary"))
    }

    @Test
    fun `audio mp3 alias maps to mp3`() {
        // نوع شائع فعلياً لدى الخوادم لملفات MP3 (القياسي `audio/mpeg`
        // موجود أصلاً) — كان قبل الإصلاح يسقط على الاحتياطي `mp4`.
        assertEquals("mp3", extensionForMimeType("audio/mp3"))
        assertEquals("mp3", extensionForMimeType("Audio/MP3"))
    }

    @Test
    fun `audio mp4 still maps to m4a`() {
        // N2: تحقّق صريح أن هذا التعيين كان صحيحاً أصلاً وبقي كما هو.
        assertEquals("m4a", extensionForMimeType("audio/mp4"))
    }

    // --- v1.0.12 (F4): mpg/mpeg صيغة مكتبة لا تسمية تنزيل فقط ---

    @Test
    fun `mpg and mpeg classify as video by extension`() {
        assertEquals(MediaType.VIDEO, classifyMediaByExtension("clip.mpg"))
        assertEquals(MediaType.VIDEO, classifyMediaByExtension("clip.mpeg"))
        assertEquals(MediaType.VIDEO, classifyMediaByExtension("CLIP.MPG"))
        assertEquals(MediaType.VIDEO, classifyMedia("clip.mpg", ""))
        assertTrue(isVideoFile("clip.mpg", null))
        assertTrue(isVideoFile("clip.mpeg", "application/octet-stream"))
        // إصلاح جولة المراجعة (QA §7 obs 1): نوع MIME صوتي
        // صريح يغلب امتداد mpg — ملف صوتي المحتوى لا يُستورَد
        // فيديو عند الاستيراد المتعدد.
        assertEquals(false, isVideoFile("clip.mpg", "audio/mpeg"))
        assertEquals(false, isVideoFile("clip.mpeg", "AUDIO/MPEG"))
    }

    @Test
    fun `mpg and mpeg resolve to video mpeg not the mp4 fallback`() {
        // كان قبل الإصلاح يسقط على video/mp4 عند غياب نوع الخادم.
        assertEquals("video/mpeg", resolveMimeTypeForFile("clip.mpg", null, MediaType.VIDEO))
        assertEquals("video/mpeg", resolveMimeTypeForFile("clip.mpeg", null, MediaType.VIDEO))
        assertEquals("video/mpeg", resolveMimeTypeForFile("clip.mpg", "application/octet-stream", MediaType.VIDEO))
        assertEquals("video/mpeg", mimeTypeForExtension("mpg"))
        assertEquals("video/mpeg", mimeTypeForExtension("mpeg"))
    }

    // --- v1.0.21 (الشريحة 1): النطاقات المختصرة/البديلة للمنصات ---

    @Test
    fun `short and alternate platform domains classify to their platform`() {
        assertEquals("Facebook", detectExternalPlatform("https://fb.com/watch/?v=1"))
        assertEquals("Facebook", detectExternalPlatform("https://www.fb.com/share/abc"))
        assertEquals("Instagram", detectExternalPlatform("https://instagr.am/p/abc/"))
        assertEquals("Instagram", detectExternalPlatform("https://www.instagr.am/reel/abc/"))
        assertEquals("YouTube", detectExternalPlatform("https://www.youtube-nocookie.com/embed/abc"))
        assertEquals("YouTube", detectExternalPlatform("https://youtube-nocookie.com/embed/abc"))
    }

    @Test
    fun `short domain lookalikes are still rejected`() {
        assertNull(detectExternalPlatform("https://notfb.com/watch/?v=1"))
        assertNull(detectExternalPlatform("https://fb.com.evil.com/watch"))
        assertNull(detectExternalPlatform("https://notinstagr.am/p/abc/"))
        assertNull(detectExternalPlatform("https://youtube-nocookie.com.evil.com/embed/abc"))
    }

    @Test
    fun `t co is never classified as X`() {
        // C-8: t.co يغلّف كل رابط خارجي من X — بما فيه ملف
        // وسائط مباشر — فتصنيفه X كان سيرفض روابط قابلة
        // للتنزيل اليوم. يُحلّ أولاً (الشريحة 5) ثم يُصنَّف
        // المضيف المحلول.
        assertNull(detectExternalPlatform("https://t.co/abc123"))
        assertNull(detectExternalPlatform("https://t.co/abc123/file.mp4"))
        assertNull(detectExternalPlatform("https://www.t.co/abc123"))
    }
}

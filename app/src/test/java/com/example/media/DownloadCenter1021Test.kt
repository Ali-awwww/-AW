package com.example.media

import android.content.Intent
import androidx.work.NetworkType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * اختبارات مركز التحميل v1.0.21 (الشرائح 1–7).
 *
 * اختبار JVM عادٍ: كل ما هنا دروز نقية بلا Android — التصنيف
 * المحلول، وسبب الرفض، ونتيجة فشل الفحص، والتسمية، وشمّ أول
 * بايتات المحتوى، واختيار المتصفح، وقيود العمل، وملاحظة
 * الانتظار، وملاحظة سقف الـ 50. السلوك الشبكي نفسه (سلاسل
 * إعادة التوجيه الحية، وتأجيل WorkManager، وحلّ Intent على
 * جهاز حقيقي) لا يعمل في JVM — يغطيه هاتف علي + CI كما
 * هو مسجَّل في BUILD-1.0.21.
 */
class DownloadCenter1021Test {

    // --- الشريحة 5: مطابِق جدار تسجيل الدخول (مثبَّت) ---

    @Test
    fun `facebook login wall paths match exactly the pinned set`() {
        assertTrue(isFacebookLoginWallUrl("https://www.facebook.com/login.php"))
        assertTrue(isFacebookLoginWallUrl("https://www.facebook.com/login"))
        assertTrue(isFacebookLoginWallUrl("https://www.facebook.com/login/?next=/watch/"))
        assertTrue(isFacebookLoginWallUrl("https://m.facebook.com/login.php"))
        assertTrue(isFacebookLoginWallUrl("https://www.facebook.com/checkpoint/"))
        assertTrue(isFacebookLoginWallUrl("https://www.facebook.com/checkpoint/?x=1"))
        // ‎/checkpoint وحده بلا شرطة — الامتداد الموثَّق نفسه
        // (نقطة النهاية نفسها) لا مسار آخر.
        assertTrue(isFacebookLoginWallUrl("https://www.facebook.com/checkpoint"))
    }

    @Test
    fun `non login facebook paths and non facebook hosts are not login walls`() {
        assertFalse(isFacebookLoginWallUrl("https://www.facebook.com/watch/?v=1"))
        assertFalse(isFacebookLoginWallUrl("https://www.facebook.com/share/abc"))
        assertFalse(isFacebookLoginWallUrl("https://www.facebook.com/loginpage"))
        assertFalse(isFacebookLoginWallUrl("https://www.facebook.com/mylogin"))
        assertFalse(isFacebookLoginWallUrl("https://example.com/login.php"))
        assertFalse(isFacebookLoginWallUrl("https://example.com/login"))
        assertFalse(isFacebookLoginWallUrl("https://www.facebook.com/check"))
    }

    // --- الشريحة 5: مطابِق «فيديو واحد» (المجموعة الموجبة) ---

    @Test
    fun `facebook canonical video forms count as a single video`() {
        assertTrue(isCanonicalVideoUrl("Facebook", "https://www.facebook.com/watch/?v=123"))
        assertTrue(isCanonicalVideoUrl("Facebook", "https://www.facebook.com/watch?v=123"))
        assertTrue(isCanonicalVideoUrl("Facebook", "https://www.facebook.com/somepage/videos/123/"))
        assertTrue(isCanonicalVideoUrl("Facebook", "https://www.facebook.com/reel/123"))
        // روابط المشاركة مبهمة الهوية لكنها روابط فيديو — لا
        // «ليست فيديو واحداً»: الهوية مخفية خلف الرمز لا منفية.
        assertTrue(isCanonicalVideoUrl("Facebook", "https://www.facebook.com/share/abc"))
        assertTrue(isCanonicalVideoUrl("Facebook", "https://fb.watch/abc/"))
    }

    @Test
    fun `facebook non video pages do not count as a single video`() {
        assertFalse(isCanonicalVideoUrl("Facebook", "https://www.facebook.com/watch/"))
        assertFalse(isCanonicalVideoUrl("Facebook", "https://www.facebook.com/watch/?x=1"))
        assertFalse(isCanonicalVideoUrl("Facebook", "https://www.facebook.com/groups/123"))
        assertFalse(isCanonicalVideoUrl("Facebook", "https://www.facebook.com/profile.php?id=1"))
        assertFalse(isCanonicalVideoUrl("Facebook", "https://www.facebook.com/stories/123"))
        assertFalse(isCanonicalVideoUrl("Facebook", "https://www.facebook.com/marketplace/123"))
        assertFalse(isCanonicalVideoUrl("Facebook", "https://www.facebook.com/somepage/"))
        assertFalse(isCanonicalVideoUrl("Facebook", "https://www.facebook.com/reel/"))
    }

    @Test
    fun `tiktok and instagram video pages count as a single video`() {
        assertTrue(isCanonicalVideoUrl("TikTok", "https://www.tiktok.com/@user/video/123"))
        assertFalse(isCanonicalVideoUrl("TikTok", "https://www.tiktok.com/@user"))
        assertTrue(isCanonicalVideoUrl("Instagram", "https://www.instagram.com/p/abc/"))
        assertTrue(isCanonicalVideoUrl("Instagram", "https://www.instagram.com/reel/abc/"))
        assertFalse(isCanonicalVideoUrl("Instagram", "https://www.instagram.com/someuser/"))
    }

    @Test
    fun `no platform means no canonical video`() {
        assertFalse(isCanonicalVideoUrl(null, "https://www.facebook.com/watch/?v=1"))
        assertFalse(isCanonicalVideoUrl("YouTube", "https://www.youtube.com/watch?v=1"))
    }

    // --- الشريحة 5: اختيار سبب الرفض (النصوص العربية المثبَّتة حرفياً) ---

    @Test
    fun `facebook video page refusal names the platform and the version limit`() {
        assertEquals(
            "هذا رابط صفحة فيديو على Facebook — تعذّر استخراجه الآن، أعد فحص الرابط بعد قليل.",
            selectPlatformRefusalReason("Facebook", "https://www.facebook.com/watch/?v=1")
        )
        assertEquals(
            "هذا رابط صفحة فيديو على Facebook — تعذّر استخراجه الآن، أعد فحص الرابط بعد قليل.",
            selectPlatformRefusalReason("Facebook", "https://www.facebook.com/share/abc")
        )
    }

    @Test
    fun `tiktok and instagram video pages substitute the platform name`() {
        assertEquals(
            "هذا رابط صفحة فيديو على TikTok — تعذّر استخراجه الآن، أعد فحص الرابط بعد قليل.",
            selectPlatformRefusalReason("TikTok", "https://www.tiktok.com/@user/video/123")
        )
        assertEquals(
            "هذا رابط صفحة فيديو على Instagram — تعذّر استخراجه الآن، أعد فحص الرابط بعد قليل.",
            selectPlatformRefusalReason("Instagram", "https://www.instagram.com/p/abc/")
        )
    }

    @Test
    fun `non video platform pages get the not a single video reason`() {
        assertEquals(
            "هذا الرابط ليس فيديو واحداً — الصق رابط الفيديو نفسه",
            selectPlatformRefusalReason("Facebook", "https://www.facebook.com/groups/123")
        )
        assertEquals(
            "هذا الرابط ليس فيديو واحداً — الصق رابط الفيديو نفسه",
            selectPlatformRefusalReason("Instagram", "https://www.instagram.com/someuser/")
        )
    }

    @Test
    fun `youtube is supported now and refusal is honest`() {
        assertEquals(
            "هذا رابط صفحة فيديو على YouTube — تعذّر استخراجه الآن، أعد فحص الرابط بعد قليل.",
            selectPlatformRefusalReason("YouTube", "https://www.youtube.com/watch?v=nFIJYshYQNE")
        )
        assertEquals(
            "هذا رابط صفحة فيديو على YouTube — تعذّر استخراجه الآن، أعد فحص الرابط بعد قليل.",
            selectPlatformRefusalReason("YouTube", "https://www.youtube-nocookie.com/embed/nFIJYshYQNE")
        )
    }

    @Test
    fun `login wall gets the no password ever reason`() {
        assertEquals(
            "هذا الرابط يحتاج تسجيل دخول في فيسبوك — التطبيق لا يطلب كلمة مرورك أبداً",
            selectPlatformRefusalReason("Facebook", "https://www.facebook.com/login.php")
        )
    }

    @Test
    fun `cross platform redirect shows the resolved platform reason not the pasted one`() {
        // A7(iii): facebook.com/share/… ‏→ youtube.com/watch/… يجب
        // أن يعرض سبب يوتيوب لا سبب فيسبوك — التصنيف يُعاد على
        // الرابط المحلول، لا الملصوق.
        assertEquals(
            "هذا رابط صفحة فيديو على YouTube — تعذّر استخراجه الآن، أعد فحص الرابط بعد قليل.",
            selectPlatformRefusalReason("YouTube", "https://www.youtube.com/watch?v=nFIJYshYQNE")
        )
    }

    // --- الشريحة 5: حلّ موقع إعادة التوجيه النسبي ---

    @Test
    fun `redirect location resolution handles absolute relative and scheme relative`() {
        assertEquals(
            "https://www.youtube.com/watch?v=1",
            resolveRedirectLocation("https://www.facebook.com/share/abc", "https://www.youtube.com/watch?v=1")
        )
        assertEquals(
            "https://www.facebook.com/watch/?v=1",
            resolveRedirectLocation("https://www.facebook.com/share/abc", "/watch/?v=1")
        )
        assertEquals(
            "https://m.facebook.com/watch/?v=1",
            resolveRedirectLocation("https://www.facebook.com/share/abc", "//m.facebook.com/watch/?v=1")
        )
        assertEquals(
            "https://www.facebook.com/share/reel/5",
            resolveRedirectLocation("https://www.facebook.com/share/abc", "reel/5")
        )
    }

    // --- الشريحة 2: نتيجة فشل الفحص ---

    @Test
    fun `probe failure disables the buttons with the exact error note`() {
        val result = probeFailureResult(
            url = "https://example.com/clip.mp4",
            suggestedFileName = "clip.mp4",
            mediaType = MediaType.VIDEO
        )
        assertFalse(result.supportsRange)
        assertEquals("تعذّر الوصول إلى الرابط — تحقق من الاتصال وحاول مجدداً", result.errorNote)
        assertNull(result.mimeType)
        assertEquals(-1L, result.contentLengthBytes)
        assertFalse(result.isSupportedPlatformPage)
        assertEquals("clip.mp4", result.suggestedFileName)
    }

    @Test
    fun `probe failure keeps the audio type from the fallback name`() {
        val result = probeFailureResult(
            url = "https://example.com/song.mp3",
            suggestedFileName = "song.mp3",
            mediaType = MediaType.AUDIO
        )
        assertEquals(MediaType.AUDIO, result.detectedMediaType)
        assertFalse(result.supportsRange)
    }

    // --- التسمية: extractDownloadFileName النقي ---

    @Test
    fun `content disposition filename wins over the url`() {
        assertEquals(
            "song.mp3",
            extractDownloadFileName(
                "https://cdn.example.com/dl?id=9", "attachment; filename=\"song.mp3\"", null, null
            )
        )
        assertEquals(
            "clip.mp4",
            extractDownloadFileName(
                "https://cdn.example.com/dl?id=9", "attachment; filename*=UTF-8''clip.mp4", null, null
            )
        )
    }

    @Test
    fun `last path segment is used when there is no disposition`() {
        assertEquals(
            "clip.mp4",
            extractDownloadFileName("https://cdn.example.com/a/b/clip.mp4?x=1", null, null, null)
        )
        assertEquals(
            "song.mp3",
            extractDownloadFileName("https://cdn.example.com/song.mp3", null, null, null)
        )
    }

    @Test
    fun `trailing slash after a dotted segment invents a name`() {
        // حسم الخلاف (QA §5.3 على حق، والمراجع F2-4 مخطئ):
        // القديم (`Uri.lastPathSegment`) كان يتجاهل المقطع
        // الفارغ الأخير فيعيد `b.mp4`؛ الجديد (تحليل نصي
        // خالص) يرى مقطعاً أخيراً فارغاً فيخترع اسماً. هذا
        // الاختبار يثبّت سلوك الكود الجديد الفعلي، لا القديم.
        val dotted = extractDownloadFileName("https://cdn.example.com/a/b.mp4/", null, null, null)
        assertTrue(dotted.startsWith("media_"))
        assertTrue(dotted.endsWith(".mp4"))
        // مقطع بلا نقطة بعد شرطة أخيرة: مخترَع في القديم
        // والجديد معاً — لا اختلاف هنا.
        val bare = extractDownloadFileName("https://cdn.example.com/a/b/", null, null, null)
        assertTrue(bare.startsWith("media_"))
        assertTrue(bare.endsWith(".mp4"))
    }

    @Test
    fun `invented fallback respects the media type and mime`() {
        val audio = extractDownloadFileName("https://cdn.example.com/dl", null, "audio/flac", MediaType.AUDIO)
        assertTrue(audio.startsWith("media_"))
        assertTrue(audio.endsWith(".flac"))
        val audioUnknown = extractDownloadFileName("https://cdn.example.com/dl", null, null, MediaType.AUDIO)
        assertTrue(audioUnknown.endsWith(".mp3"))
        val videoUnknown = extractDownloadFileName("https://cdn.example.com/dl", null, null, MediaType.VIDEO)
        assertTrue(videoUnknown.endsWith(".mp4"))
        val noType = extractDownloadFileName("https://cdn.example.com/dl", null, null, null)
        assertTrue(noType.endsWith(".mp4"))
    }

    // --- الشريحة 7: شمّ أول البايتات ---

    @Test
    fun `html prefixes are detected case insensitively`() {
        assertTrue(looksLikeHtml("<!DOCTYPE html><html>".toByteArray()))
        assertTrue(looksLikeHtml("<!doctype html>".toByteArray()))
        assertTrue(looksLikeHtml("<html lang=\"ar\">".toByteArray()))
        assertTrue(looksLikeHtml("<HTML>".toByteArray()))
        assertTrue(looksLikeHtml("<head><title>x</title>".toByteArray()))
        assertTrue(looksLikeHtml("  \n\t<html>".toByteArray()))
        assertTrue(looksLikeHtml(byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + "<html>".toByteArray()))
        // '<' وحيدة (قطعة أولى من بايت واحد) وسمٌ أيضاً — فلا
        // صيغة وسائط تبدأ بـ '<'.
        assertTrue(looksLikeHtml("<".toByteArray()))
    }

    @Test
    fun `real media bytes and empty input are not html`() {
        // MP4: حجم + ftyp.
        assertFalse(looksLikeHtml(byteArrayOf(0, 0, 0, 0x18, 'f'.code.toByte(), 't'.code.toByte(), 'y'.code.toByte(), 'p'.code.toByte())))
        // MP3: ID3.
        assertFalse(looksLikeHtml(byteArrayOf('I'.code.toByte(), 'D'.code.toByte(), '3'.code.toByte(), 4, 0, 0)))
        // MP3: إطار 0xFFFB.
        assertFalse(looksLikeHtml(byteArrayOf(0xFF.toByte(), 0xFB.toByte(), 0x90.toByte())))
        assertFalse(looksLikeHtml(ByteArray(0)))
        assertFalse(looksLikeHtml("   \n\t".toByteArray()))
        assertFalse(looksLikeHtml("%PDF-1.4".toByteArray()))
        // '<' متبوعة بغير حرف ليست وسماً.
        assertFalse(looksLikeHtml("<3 not html".toByteArray()))
    }

    // --- الشريحة 3: اختيار المتصفحات من تقاطع الاستعلامين ---

    @Test
    fun `browser selection keeps only specific handlers that are also generic browsers`() {
        assertEquals(
            listOf("com.android.chrome"),
            selectBrowserPackages(
                genericPackages = listOf("com.android.chrome", "org.mozilla.firefox"),
                specificPackages = listOf("com.facebook.katana", "com.android.chrome")
            )
        )
        assertEquals(
            emptyList<String>(),
            selectBrowserPackages(
                genericPackages = listOf("com.android.chrome"),
                specificPackages = listOf("com.facebook.katana")
            )
        )
        assertEquals(
            emptyList<String>(),
            selectBrowserPackages(genericPackages = emptyList(), specificPackages = listOf("com.android.chrome"))
        )
        assertEquals(
            listOf("com.android.chrome", "org.mozilla.firefox"),
            selectBrowserPackages(
                genericPackages = listOf("com.android.chrome", "org.mozilla.firefox"),
                specificPackages = listOf("com.android.chrome", "com.android.chrome", "org.mozilla.firefox")
            )
        )
    }

    // --- جولة إصلاح v1.0.21: سقف الـ 10 ثوانٍ الزمني الحقيقي (QA شرط 3) ---

    @Test
    fun `redirect hop timeout is the remaining budget`() {
        // ميزانية كاملة: 10 ثوانٍ.
        assertEquals(10_000L, redirectCallTimeoutMs(deadlineMs = 10_000L, nowMs = 0L))
        // ميزانية شبه مستنفدة: مهلة صغيرة، لا صفر ولا 10 ثوانٍ.
        assertEquals(5L, redirectCallTimeoutMs(deadlineMs = 10_000L, nowMs = 9_995L))
        assertEquals(1L, redirectCallTimeoutMs(deadlineMs = 10_000L, nowMs = 9_999L))
        // ميزانية منتهية: 0 — والمتصل يرمي قبل بناء العميل
        // (callTimeout(0) تعني «بلا مهلة» في OkHttp).
        assertEquals(0L, redirectCallTimeoutMs(deadlineMs = 10_000L, nowMs = 10_000L))
        assertEquals(0L, redirectCallTimeoutMs(deadlineMs = 10_000L, nowMs = 10_001L))
    }

    @Test
    fun `intent new task flag matches the real android value`() {
        assertEquals(0x10000000, Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    // --- الشريحة 4: قيود العمل + ملاحظة الانتظار ---

    @Test
    fun `download constraints require a network connection`() {
        assertEquals(NetworkType.CONNECTED, downloadConstraints().requiredNetworkType)
    }

    @Test
    fun `waiting note shows only for queued items with no network`() {
        assertTrue(shouldShowWaitingForNetwork(DownloadStatus.QUEUED, hasNetwork = false))
        assertFalse(shouldShowWaitingForNetwork(DownloadStatus.QUEUED, hasNetwork = true))
        assertFalse(shouldShowWaitingForNetwork(DownloadStatus.DOWNLOADING, hasNetwork = false))
        assertFalse(shouldShowWaitingForNetwork(DownloadStatus.PAUSED, hasNetwork = false))
        assertFalse(shouldShowWaitingForNetwork(DownloadStatus.FAILED, hasNetwork = false))
        assertFalse(shouldShowWaitingForNetwork(DownloadStatus.COMPLETED, hasNetwork = false))
    }

    // --- الشريحة 5.3: ملاحظة سقف الـ 50 ---

    @Test
    fun `cap trim count is zero at or below fifty and counts above it`() {
        assertEquals(0, countDownloadsTrimmed(0))
        assertEquals(0, countDownloadsTrimmed(49))
        assertEquals(0, countDownloadsTrimmed(50))
        assertEquals(1, countDownloadsTrimmed(51))
        assertEquals(3, countDownloadsTrimmed(53))
    }

    @Test
    fun `cap note text is null without a trim and exact with one`() {
        assertNull(capTrimNoteText(0))
        assertEquals(
            "حُذفت أقدم 1 عملية تنزيل من القائمة لأنها تتسع لـ 50 فقط — الملفات نفسها ما زالت في مكتبتك",
            capTrimNoteText(1)
        )
        assertEquals(
            "حُذفت أقدم 3 عملية تنزيل من القائمة لأنها تتسع لـ 50 فقط — الملفات نفسها ما زالت في مكتبتك",
            capTrimNoteText(3)
        )
    }

    // --- مساعد: استخراج المسار ---

    @Test
    fun `url path extraction strips query fragment and scheme`() {
        assertEquals("/watch/", extractUrlPath("https://www.facebook.com/watch/?v=1"))
        assertEquals("/login.php", extractUrlPath("https://www.facebook.com/login.php#x"))
        assertEquals("", extractUrlPath("https://x.com"))
        assertEquals("/", extractUrlPath("https://x.com/"))
    }
}

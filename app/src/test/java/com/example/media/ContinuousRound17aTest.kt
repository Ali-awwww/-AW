package com.example.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * الجولة 17 حزمة A (منصات/استئناف):
 * 1. استئناف وسيط غير الأول من وسائط متعددة يعود لنفس
 *    الوسيط بهويته المحفوظة، وغيابها رفض صادق.
 * 2. `expiresAtMs` يُقارَن فعلاً: غير المنتهي استئناف
 *    مباشر، والمنتهي إعادة استخراج، وقراءته من كل صيغ
 *    الروابط الموقَّعة لا `oe` وحده.
 * 3. تحقق Pinterest الحي (2026-12-13، pin عام بلا كوكيز
 *    وgzip فقط): مؤلف `fullName`، جودة من الأبعاد
 *    المقاسة لا اسم درجة المسار، عنوان بلا حشو بحث.
 * دروز نقية.
 */
class ContinuousRound17aTest {

    private fun option(
        url: String,
        quality: FacebookVideoQuality = FacebookVideoQuality.P720,
        label: String? = null,
        sizeBytes: Long = -1L,
        expiresAtMs: Long = 0L
    ) = ResolvedMediaOption(
        quality = quality, url = url, sizeBytes = sizeBytes,
        expiresAtMs = expiresAtMs, label = label
    )

    // --- 1) هوية الوسيط عند الاستئناف ---

    @Test
    fun `resume identity scopes to chosen media not first`() {
        val options = listOf(
            option("https://cdn.example.com/v1-720.mp4", label = "فيديو 1"),
            option(
                "https://cdn.example.com/v2-360.mp4",
                FacebookVideoQuality.P360, label = "فيديو 2"
            ),
            option("https://cdn.example.com/v2-720.mp4", label = "فيديو 2"),
            option("https://cdn.example.com/v3-720.mp4", label = "فيديو 3")
        )
        val scoped = optionsForResumeIdentity(options, "فيديو 2")
        assertEquals(
            listOf(
                "https://cdn.example.com/v2-360.mp4",
                "https://cdn.example.com/v2-720.mp4"
            ),
            scoped!!.map { it.url }
        )
        // قرار الاستئناف نفسه داخل النطاق: لا يعود للأول.
        val choice = resumeChoiceForMediaType(
            scoped, MediaType.VIDEO, totalBytes = -1L,
            bytesDownloaded = 0L
        )
        val chosen = when (choice) {
            is GenericResumeChoice.SameFile -> choice.option
            is GenericResumeChoice.Restart -> choice.option
            null -> null
        }
        assertEquals("فيديو 2", chosen!!.label)
    }

    @Test
    fun `resume identity missing is honest refusal not first media`() {
        val options = listOf(
            option("https://cdn.example.com/v1.mp4", label = "فيديو 1"),
            option("https://cdn.example.com/v2.mp4", label = "فيديو 2")
        )
        // الوسيط الثالث حُذف من المنشور: لا بديل صامت.
        assertNull(optionsForResumeIdentity(options, "فيديو 3"))
        assertTrue(
            resumeIdentityMissingMessage("فيديو 3")
                .contains("فيديو 3")
        )
        // بلا هوية محفوظة (وسيط وحيد/عنصر قديم): كما كانت.
        assertEquals(options, optionsForResumeIdentity(options, ""))
        assertEquals(options, optionsForResumeIdentity(options, "  "))
    }

    @Test
    fun `archive track identity matches by name`() {
        val options = listOf(
            option(
                "https://archive.org/download/item/01.mp3",
                FacebookVideoQuality.AUDIO_ONLY, label = "المقدمة"
            ),
            option(
                "https://archive.org/download/item/02.mp3",
                FacebookVideoQuality.AUDIO_ONLY, label = "الدرس الثاني"
            )
        )
        assertEquals(
            listOf("https://archive.org/download/item/02.mp3"),
            optionsForResumeIdentity(options, "الدرس الثاني")!!
                .map { it.url }
        )
        assertNull(optionsForResumeIdentity(options, "درس محذوف"))
    }

    @Test
    fun `download choices carry media identity`() {
        val options = listOf(
            option("https://cdn.example.com/v1.mp4", label = "فيديو 1"),
            option(
                "https://cdn.example.com/v2-360.mp4",
                FacebookVideoQuality.P360, label = "فيديو 2"
            ),
            option("https://cdn.example.com/v2-720.mp4", label = "فيديو 2")
        )
        // اختيار صريح للثاني: الهوية تعبر لعنصر التنزيل.
        val video = videoDownloadChoice(options, options[1])
            as DownloadKindChoice.Available
        assertEquals("فيديو 2", video.label)
        assertEquals("https://cdn.example.com/v2-360.mp4", video.url)
        // بلا اختيار: أول وسيط بدرجته الافتراضية، لا أعلى
        // درجة في وسيط آخر.
        val default = videoDownloadChoice(options)
            as DownloadKindChoice.Available
        assertEquals("فيديو 1", default.label)
        // زر الصوت من الوسيط المختار بهويته أيضاً.
        val audio = audioDownloadChoice(options, options[2])
            as DownloadKindChoice.Available
        assertEquals("فيديو 2", audio.label)
    }

    @Test
    fun `redownload options name and carry media identity`() {
        val inspection = LinkInspectionResult(
            url = "https://x.com/u/status/1",
            isSupportedPlatformPage = true,
            platformName = "X / Twitter",
            suggestedFileName = "تغريدة.mp4",
            mimeType = null,
            contentLengthBytes = -1L,
            supportsRange = true,
            detectedMediaType = MediaType.VIDEO,
            resolvedOptions = listOf(
                option("https://cdn.example.com/v1.mp4", label = "فيديو 1"),
                option("https://cdn.example.com/v2.mp4", label = "فيديو 2")
            ),
            originUrl = "https://x.com/u/status/1"
        )
        val formats = redownloadFormatOptions(inspection)
        val second = formats.first {
            it.url == "https://cdn.example.com/v2.mp4"
        }
        assertEquals("فيديو 2", second.mediaLabel)
        assertTrue(second.label.contains("فيديو 2"))
    }

    // --- 2) مقارنة انتهاء الرابط الموقَّع ---

    @Test
    fun `expiry read from signed url shapes`() {
        // oe سداسي (fbcdn): 0x70dbd880 = 1893456000 ثانية.
        assertEquals(
            1893456000000L,
            extractMediaUrlExpiryMs(
                "https://video.xx.fbcdn.net/v/a.mp4?oe=70DBD880"
            )
        )
        // expire عشري بالثواني (googlevideo).
        assertEquals(
            1893456000000L,
            extractMediaUrlExpiryMs(
                "https://rr.googlevideo.com/videoplayback?expire=1893456000&id=x"
            )
        )
        // expires بالمللي.
        assertEquals(
            1893456000000L,
            extractMediaUrlExpiryMs(
                "https://cdn.example.com/a.mp4?expires=1893456000000"
            )
        )
        // سياسة CloudFront الموقَّعة (SoundCloud).
        assertEquals(
            1893456000000L,
            extractMediaUrlExpiryMs(
                "https://cf.example.com/a.mp3?Policy=" +
                    "eyJTdGF0ZW1lbnQiOlt7IlJlc291cmNlIjoiaHR0cHM6Ly9jZi5leGFtcGxlLmNvbS9hLm1wMyIsIkNvbmRpdGlvbiI6eyJEYXRlTGVzc1RoYW4iOnsiQVdTOkVwb2NoVGltZSI6MTg5MzQ1NjAwMH19fV19" +
                    "&Signature=abc&Key-Pair-Id=XYZ"
            )
        )
        // قيمة غير معقولة بنفس الاسم لا تصنع انتهاءً كاذباً.
        assertNull(
            extractMediaUrlExpiryMs(
                "https://cdn.example.com/a.mp4?expires=3600"
            )
        )
        assertNull(
            extractMediaUrlExpiryMs("https://cdn.example.com/a.mp4")
        )
    }

    @Test
    fun `unexpired resumes direct expired reextracts`() {
        val now = 1_800_000_000_000L
        // غير منتهٍ بهامش أمان: استئناف مباشر بلا استخراج.
        assertTrue(signedUrlStillValid(now + 3_600_000L, now))
        assertFalse(signedUrlKnownExpired(now + 3_600_000L, now))
        // منتهٍ: لا مباشر، وإعادة استخراج حتماً.
        assertFalse(signedUrlStillValid(now - 1_000L, now))
        assertTrue(signedUrlKnownExpired(now - 1_000L, now))
        // قريب من الانتهاء داخل الهامش: إعادة استخراج.
        assertFalse(signedUrlStillValid(now + 60_000L, now))
        assertFalse(signedUrlKnownExpired(now + 60_000L, now))
        // مجهول (رابط غير موقَّع): لا مباشر ادّعاءً، وليس
        // منتهياً بيقين فيُجرَّب عند فشل استخراج عابر.
        assertFalse(signedUrlStillValid(0L, now))
        assertFalse(signedUrlKnownExpired(0L, now))
    }

    @Test
    fun `generic outcome expiry filled centrally`() {
        val outcome = PlatformMediaOutcome.Resolved(
            options = listOf(
                option(
                    "https://rr.googlevideo.com/videoplayback?expire=1893456000"
                ),
                option(
                    "https://cdn.example.com/b.mp4",
                    expiresAtMs = 123L
                )
            ),
            title = "عنوان"
        )
        val filled = withFilledExpiry(outcome)
            as PlatformMediaOutcome.Resolved
        assertEquals(1893456000000L, filled.options[0].expiresAtMs)
        // قيمة المستخرج الصريحة لا تُستبدَل.
        assertEquals(123L, filled.options[1].expiresAtMs)
    }

    // --- 3) Pinterest بالشكل الحي المثبت ---

    @Test
    fun `pinterest live shape author measured quality clean title`() {
        // مقتطف مبسّط من صفحة pin حية (2026-12-13): pinner
        // بـfullName، وVideoDetail بأبعاد 1080×1920 تحت
        // درجة مسار /720p/، وog:title بحشو بحث.
        val html = """
            <meta content="Potato Soup recipe [Video] | soup, potato soup" data-app="true" name="og:title" property="og:title"/>
            <meta content="https://i.pinimg.com/736x/cover.jpg" data-app="true" name="og:image" property="og:image"/>
            {"pinner":{"id":"VXNlcjox","__typename":"User","fullName":"Jordan Friedman","username":"jehoffman82"},
            "title":"Potato Soup recipe","videos":{"videoList":{"__typename":"VideoList",
            "vHLSV4":{"__typename":"VideoDetail","width":1080,"height":1920,"url":"https://v1.pinimg.com/videos/mc/hls/2e/17/81/abc.m3u8"},
            "v720P":{"__typename":"VideoDetail","width":1080,"height":1920,"url":"https://v1.pinimg.com/videos/mc/720p/2e/17/81/abc.mp4","duration":96096}}}}
        """.trimIndent()
        val outcome = pinterestPageOutcome(html, "136445063706375039")
            as PlatformMediaOutcome.Resolved
        assertEquals("Jordan Friedman", outcome.author)
        assertEquals("Potato Soup recipe", outcome.title)
        assertEquals(1, outcome.options.size)
        // المقاس 1080 لا اسم الدرجة 720.
        assertEquals(
            FacebookVideoQuality.P1080, outcome.options[0].quality
        )
        assertEquals(
            "https://v1.pinimg.com/videos/mc/720p/2e/17/81/abc.mp4",
            outcome.options[0].url
        )
    }

    @Test
    fun `pinterest path quality fallback without dimensions`() {
        val html = """
            {"url":"https://v1.pinimg.com/videos/mc/480p/aa/bb/cc/abc.mp4"}
        """.trimIndent()
        val outcome = pinterestPageOutcome(html)
            as PlatformMediaOutcome.Resolved
        assertEquals(
            FacebookVideoQuality.P480, outcome.options[0].quality
        )
    }
}

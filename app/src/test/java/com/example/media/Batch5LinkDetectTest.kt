package com.example.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * دفعة 5 (طلب علي 2026-12-27): التطبيق يعرف روابط
 * الفيديو/الصوت بمجرد الدخول له — كشف الحافظة
 * والمشاركة الواردة ببطاقة تحميل/تجاهل، بلا تحميل
 * صامت وبلا شبكة قبل الموافقة، وبلا تكرار عرض.
 * المنطق نقي (LinkDetect) فيُختبر هنا بلا Android؛
 * قراءة الحافظة في الواجهة فقط وحكم هاتف علي فصلها.
 */
class Batch5LinkDetectTest {

    private fun clipboardCard(
        text: String?,
        enabled: Boolean = true,
        seen: Set<String> = emptySet(),
        currentDownloadUrl: String = ""
    ): DetectedLink? = decideDetectedLinkCard(
        text = text,
        source = DetectedLinkSource.CLIPBOARD,
        autoDetectEnabled = enabled,
        seenFingerprints = seen,
        currentDownloadUrl = currentDownloadUrl
    )

    private fun shareCard(
        text: String?,
        subject: String? = null,
        enabled: Boolean = true,
        seen: Set<String> = emptySet()
    ): DetectedLink? = decideDetectedLinkCard(
        text = text,
        source = DetectedLinkSource.SHARE,
        autoDetectEnabled = enabled,
        seenFingerprints = seen,
        currentDownloadUrl = "",
        sharedTitle = subject
    )

    // ---- روابط مدعومة: منصات متعددة بالكشف القائم ----

    @Test
    fun `supported platform links are detected with platform name`() {
        val cases = mapOf(
            "https://www.youtube.com/watch?v=dQw4w9WgXcQ" to "YouTube",
            "https://youtu.be/dQw4w9WgXcQ?si=abc123" to "YouTube",
            "https://www.youtube.com/shorts/dQw4w9WgXcQ" to "YouTube",
            "https://www.instagram.com/reel/Cabc123XYZ/" to "Instagram",
            "https://www.tiktok.com/@user/video/7300000000000000000" to "TikTok",
            // صيغة «نسخ الرابط» في تيك توك نفسها.
            "https://vm.tiktok.com/ZMabc123/" to "TikTok",
            "https://www.facebook.com/reel/1234567890" to "Facebook",
            "https://fb.watch/abc123XYZ/" to "Facebook",
            "https://www.facebook.com/share/r/abc123XYZ/" to "Facebook",
            "https://x.com/user/status/1234567890" to "X / Twitter",
            "https://t.me/channel/123" to "Telegram",
            "https://soundcloud.com/artist/track-name" to "SoundCloud",
            "https://vimeo.com/123456789" to "Vimeo",
            "https://www.dailymotion.com/video/x8abc12" to "Dailymotion",
            "https://dai.ly/x8abc12" to "Dailymotion",
            "https://www.reddit.com/r/videos/comments/abc123/title/" to "Reddit",
            "https://redd.it/abc123" to "Reddit",
            "https://archive.org/details/BigBuckBunny_124" to "Archive.org",
            "https://podcasts.apple.com/us/podcast/x/id1434243584?i=1000805143809" to
                "Apple Podcasts"
        )
        for ((url, platform) in cases) {
            val detected = clipboardCard(url)
            assertNotNull("لم يُكشَف: $url", detected)
            assertEquals("منصة خاطئة: $url", platform, detected!!.platform)
            assertEquals(url, detected.url)
        }
    }

    @Test
    fun `direct media file links are detected by existing extensions`() {
        val video = clipboardCard("https://example.com/media/lecture.mp4?token=abc")
        assertNotNull(video)
        assertNull(video!!.platform)
        assertEquals(MediaType.VIDEO, video.mediaType)
        assertEquals("lecture.mp4", video.title)

        val audio = clipboardCard("https://example.com/audio/lesson%20one.mp3")
        assertNotNull(audio)
        assertEquals(MediaType.AUDIO, audio!!.mediaType)
        assertEquals("lesson one.mp3", audio.title)
    }

    // ---- غير مدعوم/بلا رابط: صمت تام ----

    @Test
    fun `unsupported links and plain text stay silent`() {
        val silent = listOf(
            "https://example.com/some/page",
            "https://example.com/file.pdf",
            // صيغة معروفة غير مدعومة التشغيل: لا وعد كاذب.
            "https://example.com/old.wma",
            "https://example.com/old.rm",
            // صفحات رئيسية وملفات شخصية ليست فيديو واحداً.
            "https://www.youtube.com/",
            "https://www.instagram.com/someuser/",
            "https://www.facebook.com/",
            "https://x.com/someuser",
            // تمويه مضيف لا يُصنَّف منصة.
            "https://notyoutube.com/watch?v=dQw4w9WgXcQ",
            "https://youtube.com.evil.example/watch?v=dQw4w9WgXcQ",
            "نص عربي بلا أي رابط",
            "",
            "   "
        )
        for (text in silent) {
            assertNull("كان يجب الصمت: $text", clipboardCard(text))
        }
        assertNull(clipboardCard(null))
    }

    // ---- نص مختلط: الرابط يُستخرَج من بين الكلام ----

    @Test
    fun `mixed text extracts the supported link`() {
        val arabic = clipboardCard(
            "شاهد هذا المقطع https://youtu.be/dQw4w9WgXcQ؟ رائع"
        )
        assertNotNull(arabic)
        assertEquals("https://youtu.be/dQw4w9WgXcQ", arabic!!.url)
        assertEquals("YouTube", arabic.platform)

        val quoted = clipboardCard(
            "«https://www.instagram.com/reel/Cabc123XYZ/»"
        )
        assertNotNull(quoted)
        assertEquals(
            "https://www.instagram.com/reel/Cabc123XYZ/",
            quoted!!.url
        )

        // قوس متوازن جزء شرعي من اسم الملف لا يُقصّ.
        val paren = clipboardCard(
            "حمّل https://example.com/video_(1).mp4 الآن"
        )
        assertNotNull(paren)
        assertEquals("https://example.com/video_(1).mp4", paren!!.url)

        // أول رابط غير مدعوم لا يحجب مدعوماً بعده.
        val second = clipboardCard(
            "موقع https://example.com/page ثم " +
                "https://soundcloud.com/artist/track-name"
        )
        assertNotNull(second)
        assertEquals("SoundCloud", second!!.platform)
    }

    // ---- لا تكرار عرض، والتجاهل يبقى ----

    @Test
    fun `same link is not shown again after display or ignore`() {
        val url = "https://youtu.be/dQw4w9WgXcQ?si=share1"
        val first = clipboardCard(url)
        assertNotNull(first)

        // العرض نفسه يسجّل البصمة (showDetectedLinkCard)
        // والتجاهل يبقيها — فالدخول التالي صامت.
        val seen = rememberSeenFingerprint(
            emptyList(), first!!.fingerprint
        ).toSet()
        assertNull(clipboardCard(url, seen = seen))

        // نفس المحتوى بمعامل تتبّع/جزء/شرطة أخيرة مختلف:
        // بصمة واحدة فلا تعود البطاقة.
        assertNull(
            clipboardCard(
                "https://youtu.be/dQw4w9WgXcQ?si=other#t=10",
                seen = seen
            )
        )
        assertEquals(
            linkFingerprint("https://www.youtube.com/watch?v=abc12345678&utm_source=x"),
            linkFingerprint("http://www.youtube.com/watch?v=abc12345678")
        )
        assertEquals(
            linkFingerprint("https://www.instagram.com/reel/Cabc123XYZ/"),
            linkFingerprint("https://www.instagram.com/reel/Cabc123XYZ?igsh=zz")
        )
        // محتوى مختلف بصمة مختلفة.
        assertTrue(
            linkFingerprint("https://youtu.be/dQw4w9WgXcQ") !=
                linkFingerprint("https://youtu.be/aaaaaaaaaaa")
        )
    }

    @Test
    fun `seen memory round trips and stays capped`() {
        val fingerprints = (1..250).map {
            linkFingerprint("https://youtu.be/video$it")
        }
        var seen = emptyList<String>()
        for (fingerprint in fingerprints) {
            seen = rememberSeenFingerprint(seen, fingerprint)
        }
        assertEquals(MAX_SEEN_LINK_FINGERPRINTS, seen.size)
        // الأحدث باقٍ والأقدم خرج.
        assertTrue(fingerprints.last() in seen)
        assertTrue(fingerprints.first() !in seen)

        val decoded = decodeSeenFingerprints(encodeSeenFingerprints(seen))
        assertEquals(seen, decoded)
        // قمامة في التفضيلات تُتجاهَل لا تكسر الذاكرة.
        assertEquals(
            listOf(fingerprints.last()),
            decodeSeenFingerprints("junk,,${fingerprints.last()},xyz")
        )
        assertTrue(decodeSeenFingerprints(null).isEmpty())
    }

    @Test
    fun `link already in download field shows no card`() {
        val url = "https://youtu.be/dQw4w9WgXcQ"
        assertNull(clipboardCard(url, currentDownloadUrl = url))
    }

    // ---- إعداد الإيقاف ----

    @Test
    fun `disabling auto detect stops clipboard check`() {
        assertNull(
            clipboardCard(
                "https://youtu.be/dQw4w9WgXcQ",
                enabled = false
            )
        )
    }

    // ---- مشاركة واردة ----

    @Test
    fun `incoming share shows card with local subject title`() {
        val detected = shareCard(
            text = "شاهد https://www.tiktok.com/@user/video/7300000000000000000",
            subject = "عنوان المقطع من التطبيق المشارِك"
        )
        assertNotNull(detected)
        assertEquals("TikTok", detected!!.platform)
        assertEquals(
            "عنوان المقطع من التطبيق المشارِك",
            detected.title
        )
        assertEquals(DetectedLinkSource.SHARE, detected.source)
    }

    @Test
    fun `explicit share overrides ignore memory and off setting`() {
        val url = "https://youtu.be/dQw4w9WgXcQ"
        val seen = setOf(linkFingerprint(url))
        // تجاهله من الحافظة ثم شاركه صراحة: فعل مقصود الآن.
        assertNotNull(shareCard(url, seen = seen))
        // وإيقاف الفحص التلقائي لا يلغي مشاركة صريحة.
        assertNotNull(shareCard(url, enabled = false))
        // لكن غير المدعوم يبقى صامتاً حتى بالمشاركة.
        assertNull(shareCard("https://example.com/page"))
        assertNull(shareCard("نص بلا رابط"))
    }

    @Test
    fun `share subject that is the url itself is not a title`() {
        val url = "https://youtu.be/dQw4w9WgXcQ"
        val detected = shareCard(text = url, subject = url)
        assertNotNull(detected)
        assertNull(detected!!.title)
    }
}

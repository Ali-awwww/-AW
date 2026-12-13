package com.example.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * الجولة 23 (حزمة B) — منصات التحميل: تحقق حي يحاكي
 * الهاتف (gzip فقط، بلا كوكيز، بلا Accept-Encoding يدوي —
 * 2026-12-13) لعيّنة واسعة من المنصات الـ25 بمستخرجات
 * التطبيق نفسها، ومنصة جديدة بتحقق حي: PeerTube
 * (المنصة 26) بواجهة الفيديو العامة بلا مصادقة على ثماني
 * نسخ. الأشكال أدناه من الرد الحي نفسه
 * (video.blender.org: files تقدمية 1080/480 وصوت فقط،
 * وtilvids.com: HLS مجزأة فقط عدا الصوت). VK وLikee
 * فُحصا حياً واستُبعدا وموثقان في PeerTubeExtractor.
 */
class ContinuousRound23bTest {

    private val watchUrl =
        "https://video.blender.org/videos/watch/" +
            "1a45063d-669d-4390-97dd-9f09d6892f98"
    private val shortUrl =
        "https://video.blender.org/w/v3kudnbEWnLVG5Fzormny6"

    // ---- كشف وتسجيل وقانونية ----

    @Test
    fun `peertube detection registry and canonical`() {
        assertEquals("PeerTube", detectExternalPlatform(watchUrl))
        assertEquals("PeerTube", detectExternalPlatform(shortUrl))
        assertEquals(
            ExtractorSite.PEERTUBE,
            extractorSiteForPlatform("PeerTube")
        )
        assertTrue(hasRegisteredExtractor("PeerTube"))
        assertTrue(isCanonicalVideoUrl("PeerTube", watchUrl))
        assertTrue(isCanonicalVideoUrl("PeerTube", shortUrl))
        assertTrue(shouldSkipRedirectResolve("PeerTube", shortUrl))
        // نسخة غريبة بصيغة مميزة تُكشف؛ التحقق من واجهتها.
        assertEquals(
            "PeerTube",
            detectExternalPlatform(
                "https://tube.example.org/w/iAhG8MzWp1JvZiL8pckt4D"
            )
        )
        assertEquals(
            "PeerTube",
            detectExternalPlatform(
                "https://example.org/videos/embed/" +
                    "1a45063d-669d-4390-97dd-9f09d6892f98"
            )
        )
        // صفحة رئيسية/قناة ليست فيديو واحداً.
        assertNull(detectExternalPlatform("https://video.blender.org/"))
        assertFalse(
            isCanonicalVideoUrl(
                "PeerTube",
                "https://video.blender.org/video-channels/blender_studio"
            )
        )
        // معرّف قصير أو بمحارف خارج base58 لا يُصنَّف.
        assertNull(
            extractPeerTubeVideoRef("https://example.org/w/abc123")
        )
        assertNull(
            extractPeerTubeVideoRef(
                "https://example.org/w/0OIl0OIl0OIl0OIl0OIl0O"
            )
        )
        assertNull(
            extractPeerTubeVideoRef(
                "https://example.org/videos/watch/not-a-uuid"
            )
        )
    }

    // ---- تحليل الرد الحي الشكل ----

    private fun blenderJson(
        privacyId: Int = 1,
        isLive: Boolean = false,
        files: String = """
            [
              {"resolution":{"id":1080,"label":"1080p"},
               "width":1920,"height":1080,"size":3560092,
               "fileUrl":"https://video.blender.org/object-storage/web_videos/a-1080.mp4"},
              {"resolution":{"id":480,"label":"480p"},
               "width":854,"height":480,"size":1548471,
               "fileUrl":"https://video.blender.org/object-storage/web_videos/b-480.mp4"},
              {"resolution":{"id":0,"label":"Audio only"},
               "width":0,"height":0,"size":799434,
               "fileUrl":"https://video.blender.org/object-storage/web_videos/c-0.mp4"}
            ]
        """.trimIndent(),
        playlists: String = "[]"
    ): String = """
        {"id":59310,
         "uuid":"1a45063d-669d-4390-97dd-9f09d6892f98",
         "shortUUID":"4f9qYWd4X5gE1Ffr2knZGL",
         "name":"Bowie Unleashed: Clay Pencil Showcase",
         "privacy":{"id":$privacyId,"label":"Public"},
         "isLive":$isLive,
         "channel":{"displayName":"Blender Studio"},
         "account":{"displayName":"Blender"},
         "previewPath":"/lazy-static/thumbnails/x.png",
         "files":$files,
         "streamingPlaylists":$playlists}
    """.trimIndent()

    @Test
    fun `peertube progressive files resolve with measured options`() {
        val ref = extractPeerTubeVideoRef(watchUrl)!!
        val outcome = parsePeerTubeVideo(blenderJson(), ref)
        val resolved = outcome as PlatformMediaOutcome.Resolved
        assertEquals(3, resolved.options.size)
        assertEquals(
            FacebookVideoQuality.P1080, resolved.options[0].quality
        )
        assertEquals(3560092L, resolved.options[0].sizeBytes)
        assertEquals(1920, resolved.options[0].width)
        assertEquals(1080, resolved.options[0].height)
        assertEquals(
            FacebookVideoQuality.P480, resolved.options[1].quality
        )
        // الصوت فقط أخيراً دائماً.
        assertEquals(
            FacebookVideoQuality.AUDIO_ONLY,
            resolved.options[2].quality
        )
        assertEquals(
            "Bowie Unleashed: Clay Pencil Showcase", resolved.title
        )
        assertEquals("Blender Studio", resolved.author)
        assertEquals(
            "https://video.blender.org/lazy-static/thumbnails/x.png",
            resolved.thumbnailUrl
        )
    }

    @Test
    fun `peertube hls only instance uses fragmented files`() {
        // شكل tilvids الحي: ملف صوت تقدمي وحده، والدرجات
        // في streamingPlaylists مجزأة.
        val json = blenderJson(
            files = """
                [{"resolution":{"id":0,"label":"Audio only"},
                  "width":0,"height":0,"size":16412721,
                  "fileUrl":"https://tilvids.com/static/web-videos/a-0.mp4"}]
            """.trimIndent(),
            playlists = """
                [{"type":1,
                  "playlistUrl":"https://tilvids.com/static/streaming-playlists/hls/x/master.m3u8",
                  "files":[
                    {"resolution":{"id":720,"label":"720p"},
                     "width":1280,"height":720,"size":278622451,
                     "fileUrl":"https://tilvids.com/static/streaming-playlists/hls/x/720-fragmented.mp4"},
                    {"resolution":{"id":360,"label":"360p"},
                     "width":640,"height":360,"size":56710692,
                     "fileUrl":"https://tilvids.com/static/streaming-playlists/hls/x/360-fragmented.mp4"}
                  ]}]
            """.trimIndent()
        )
        val ref = PeerTubeVideoRef(
            "tilvids.com", "1a45063d-669d-4390-97dd-9f09d6892f98"
        )
        val resolved = parsePeerTubeVideo(json, ref)
            as PlatformMediaOutcome.Resolved
        assertEquals(3, resolved.options.size)
        assertEquals(
            FacebookVideoQuality.P720, resolved.options[0].quality
        )
        assertTrue(
            resolved.options[0].url.endsWith("720-fragmented.mp4")
        )
        assertEquals(
            FacebookVideoQuality.AUDIO_ONLY,
            resolved.options[2].quality
        )
    }

    @Test
    fun `peertube progressive wins over hls same resolution`() {
        val json = blenderJson(
            playlists = """
                [{"files":[
                  {"resolution":{"id":1080,"label":"1080p"},
                   "width":1920,"height":1080,"size":999,
                   "fileUrl":"https://video.blender.org/hls/1080-fragmented.mp4"}
                ]}]
            """.trimIndent()
        )
        val ref = extractPeerTubeVideoRef(watchUrl)!!
        val resolved = parsePeerTubeVideo(json, ref)
            as PlatformMediaOutcome.Resolved
        assertEquals(3, resolved.options.size)
        assertTrue(resolved.options[0].url.contains("web_videos"))
        assertEquals(3560092L, resolved.options[0].sizeBytes)
    }

    @Test
    fun `peertube pinning privacy and live honesty`() {
        val ref = extractPeerTubeVideoRef(watchUrl)!!
        // رد لفيديو آخر لا يُحلّ صامتاً.
        val other = blenderJson().replace(
            "1a45063d-669d-4390-97dd-9f09d6892f98",
            "eb2c8482-d8aa-4e21-893f-868d1df60869"
        ).replace("4f9qYWd4X5gE1Ffr2knZGL", "v3kudnbEWnLVG5Fzormny6")
        assertEquals(
            PlatformFailureKind.PAGE_STRUCTURE_CHANGED,
            (parsePeerTubeVideo(other, ref)
                as PlatformMediaOutcome.Failed).kind
        )
        // خاص/داخلي/بكلمة سر: جدار صادق.
        for (privacy in listOf(3, 4, 5)) {
            assertEquals(
                PlatformFailureKind.LOGIN_WALL_OR_PRIVATE,
                (parsePeerTubeVideo(blenderJson(privacyId = privacy), ref)
                    as PlatformMediaOutcome.Failed).kind
            )
        }
        // غير مدرج (2) عام الرابط فيُحلّ.
        assertTrue(
            parsePeerTubeVideo(blenderJson(privacyId = 2), ref)
                is PlatformMediaOutcome.Resolved
        )
        // بث جارٍ بلا ملفات: رسالة البث لا «لم أجد».
        assertEquals(
            PlatformFailureKind.LIVE_STREAM,
            (parsePeerTubeVideo(
                blenderJson(isLive = true, files = "[]"), ref
            ) as PlatformMediaOutcome.Failed).kind
        )
        // بلا ملفات وبلا بث (قيد التحويل): لا فيديو بصدق.
        assertEquals(
            PlatformFailureKind.NO_VIDEO_FOUND,
            (parsePeerTubeVideo(blenderJson(files = "[]"), ref)
                as PlatformMediaOutcome.Failed).kind
        )
        // جسم ليس JSON: تغيّر شكل الصفحة.
        assertEquals(
            PlatformFailureKind.PAGE_STRUCTURE_CHANGED,
            (parsePeerTubeVideo("<html>login</html>", ref)
                as PlatformMediaOutcome.Failed).kind
        )
    }

    // ---- كسور مثبتة حياً في العيّنة الواسعة ----

    @Test
    fun `media referer for hotlink blocked hosts`() {
        // Imgur مثبت حياً: بلا Referer يرد HTML، وبه mp4.
        assertEquals(
            "https://imgur.com/",
            mediaRefererForUrl("https://i.imgur.com/uOXPQwu.mp4")
        )
        assertEquals(
            "https://www.tiktok.com/",
            mediaRefererForUrl(
                "https://v16-webapp-prime.us.tiktok.com/video/tos/x"
            )
        )
        assertEquals(
            "https://rumble.com/",
            mediaRefererForUrl("https://hugh.cdn.rumble.cloud/video/x.mp4")
        )
        assertEquals(
            "https://www.dailymotion.com/",
            mediaRefererForUrl(
                "https://cdndirector.dailymotion.com/cdn/manifest/x.m3u8"
            )
        )
        // غيرها بلا Referer مخترع.
        assertNull(
            mediaRefererForUrl("https://video.blender.org/x-1080.mp4")
        )
        assertNull(mediaRefererForUrl("not a url"))
    }

    @Test
    fun `threads desktop page carries video versions`() {
        // شكل الصفحة الحية: video_versions قبل كود المنشور.
        val html = """
            {"video_versions":[{"type":101,"url":"https:\/\/scontent.cdninstagram.com\/v\/x.mp4?oe=1","width":720,"height":1280}],
             "code":"DgA_nk4kiBd"}
        """.trimIndent()
        val options = extractThreadsVideoOptions(html, "DgA_nk4kiBd")
        assertEquals(1, options.size)
        assertTrue(options[0].url.contains("scontent.cdninstagram.com"))
        // صفحة الزاحف الحية: كود بلا video_versions إطلاقاً.
        val crawler = """{"code":"DgA_nk4kiBd","text":"hi"}"""
        assertTrue(
            extractThreadsVideoOptions(crawler, "DgA_nk4kiBd").isEmpty()
        )
    }

    @Test
    fun `peertube short uuid ref matches response short uuid`() {
        val ref = PeerTubeVideoRef(
            "video.blender.org", "4f9qYWd4X5gE1Ffr2knZGL"
        )
        assertTrue(
            parsePeerTubeVideo(blenderJson(), ref)
                is PlatformMediaOutcome.Resolved
        )
    }
}

package com.example.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * الجولة 27 (حزمة B): ثلاث منصات جديدة مثبتة حياً —
 * VK Video (32) بتضمينها العام وواجهتها بالرمز
 * المجهول، وVocaroo (33) بفحص Range على قاعدة
 * وسائطها المعلنة، وiFunny (34) من صفحة منشورها.
 * الأشكال أدناه من بنى الردود الحية المثبتة في
 * التصميم. 9GAG مستبعدة موثّقاً (403 جدار
 * Cloudflare) وCoub موجودة منذ الجولة 25، في
 * VkVocarooIFunnyExtractors.
 */
class ContinuousRound27bTest {

    // ---- VK Video: كشف وتسجيل وقانونية ----

    private val vkUrl =
        "https://vkvideo.ru/video-8906758_456239217"
    private val vkRef = VkVideoRef(-8906758L, 456239217L)

    @Test
    fun `vk detection registry and canonical`() {
        assertEquals("VK Video", detectExternalPlatform(vkUrl))
        assertEquals(
            ExtractorSite.VK_VIDEO,
            extractorSiteForPlatform("VK Video")
        )
        assertTrue(hasRegisteredExtractor("VK Video"))
        assertEquals(38, ExtractorSite.values().size)
        assertTrue(isCanonicalVideoUrl("VK Video", vkUrl))
        assertTrue(shouldSkipRedirectResolve("VK Video", vkUrl))
        assertEquals(vkRef, extractVkVideoRef(vkUrl))
        assertEquals(
            vkRef,
            extractVkVideoRef(
                "https://vk.com/video-8906758_456239217"
            )
        )
        assertEquals(
            vkRef,
            extractVkVideoRef(
                "https://vk.com/clip-8906758_456239217"
            )
        )
        assertEquals(
            vkRef,
            extractVkVideoRef(
                "https://vkvideo.ru/video_ext.php" +
                    "?oid=-8906758&id=456239217&hd=1"
            )
        )
        assertEquals(
            vkRef,
            extractVkVideoRef(
                "https://vk.com/wall-8906758_1" +
                    "?z=video-8906758_456239217"
            )
        )
        // قناة وقائمة ليستا فيديو واحداً.
        assertFalse(
            isCanonicalVideoUrl(
                "VK Video", "https://vkvideo.ru/@channel"
            )
        )
        assertFalse(
            isCanonicalVideoUrl(
                "VK Video",
                "https://vkvideo.ru/playlist/-8906758_1"
            )
        )
        // مضيفا الوسائط والواجهة لا يُصنَّفان صفحة.
        assertNull(
            detectExternalPlatform(
                "https://vkvd660.okcdn.ru/?expires=1"
            )
        )
        assertNull(
            detectExternalPlatform(
                "https://api.vkvideo.ru/method/video.get"
            )
        )
        assertNull(
            detectExternalPlatform(
                "https://vkvideo.ru.evil.example/" +
                    "video-8906758_456239217"
            )
        )
    }

    private fun vkJson(
        itemExtra: String = "",
        files: String = """
            "files":{
              "mp4_144":"https://vkvd660.okcdn.ru/?expires=1797483380276&type=4",
              "mp4_360":"https://vkvd660.okcdn.ru/?expires=1797483380276&type=1",
              "mp4_720":"https://vkvd660.okcdn.ru/?expires=1797483380276&type=3",
              "hls":"https://vkvd660.okcdn.ru/video.m3u8?expires=1797483380276"
            },
            "trailer":{
              "mp4_720":"https://vkvd660.okcdn.ru/trailer?expires=1797483380276"
            },
        """.trimIndent()
    ): String = """
        {"response":{"count":1,"items":[{
          "id":456239217,"owner_id":-8906758,
          "title":"عنوان الفيديو","type":"video",
          "width":1280,"height":720,"duration":60,
          $files
          "image":[
            {"width":320,"height":180,"url":"https://iv.okcdn.ru/small.jpg"},
            {"width":720,"height":405,"url":"https://iv.okcdn.ru/big.jpg"}
          ]$itemExtra
        }],"groups":[
          {"id":8906758,"name":"قناة الاختبار"}
        ]}}
    """.trimIndent()

    @Test
    fun `vk response resolves pinned tiers without trailer`() {
        val outcome = parseVkVideoResponse(vkJson(), vkRef)
        assertTrue(outcome is PlatformMediaOutcome.Resolved)
        outcome as PlatformMediaOutcome.Resolved
        assertEquals("عنوان الفيديو", outcome.title)
        assertEquals("قناة الاختبار", outcome.author)
        assertEquals(
            "https://iv.okcdn.ru/big.jpg", outcome.thumbnailUrl
        )
        // ثلاث درجات mp4 تنازلياً؛ HLS والمقتطف لا يُقدَّمان.
        assertEquals(3, outcome.options.size)
        assertTrue(
            outcome.options.none { "trailer" in it.url }
        )
        val best = outcome.options.first()
        assertEquals(FacebookVideoQuality.P720, best.quality)
        assertEquals(1280, best.width)
        assertEquals(720, best.height)
        assertEquals(1797483380276L, best.expiresAtMs)
        val mid = outcome.options[1]
        assertEquals(FacebookVideoQuality.P360, mid.quality)
        assertEquals(640, mid.width)
        assertEquals(360, mid.height)
        assertEquals(
            FacebookVideoQuality.SD,
            outcome.options.last().quality
        )
    }

    @Test
    fun `vk walls classified honestly`() {
        fun kind(json: String): PlatformFailureKind =
            (parseVkVideoResponse(json, vkRef)
                as PlatformMediaOutcome.Failed).kind
        // غير الموجود حياً: قيد محتوى «Video deleted».
        assertEquals(
            PlatformFailureKind.NO_VIDEO_FOUND,
            kind(
                vkJson(
                    itemExtra =
                        ""","content_restricted":1,""" +
                        """"content_restricted_message":""" +
                        """"Video deleted",""" +
                        """"restriction":{"can_play":0,""" +
                        """"text":"Video deleted"}""",
                    files = ""
                )
            )
        )
        // خاص وبث مباشر وعمر وبلد.
        assertEquals(
            PlatformFailureKind.LOGIN_WALL_OR_PRIVATE,
            kind(vkJson(itemExtra = ""","is_private":1"""))
        )
        assertEquals(
            PlatformFailureKind.LIVE_STREAM,
            kind(
                vkJson().replace(
                    "\"type\":\"video\"", "\"type\":\"live\""
                )
            )
        )
        assertEquals(
            PlatformFailureKind.AGE_RESTRICTED,
            kind(
                vkJson(
                    itemExtra =
                        ""","content_restricted":1,""" +
                        """"content_restricted_message":""" +
                        """"Age restricted 18+"""",
                    files = ""
                )
            )
        )
        assertEquals(
            PlatformFailureKind.GEO_BLOCKED,
            kind(
                vkJson(
                    itemExtra =
                        ""","content_restricted":1,""" +
                        """"content_restricted_message":""" +
                        """"Not available in your country"""",
                    files = ""
                )
            )
        )
        // خطأ واجهة وصول مرفوض = جدار دخول.
        assertEquals(
            PlatformFailureKind.LOGIN_WALL_OR_PRIVATE,
            kind(
                """{"error":{"error_code":15,""" +
                    """"error_msg":"Access denied"}}"""
            )
        )
        // عنصر فيديو آخر لا يُقدَّم (تثبيت المعرّف).
        assertEquals(
            PlatformFailureKind.PAGE_STRUCTURE_CHANGED,
            kind(
                vkJson().replace(
                    "\"id\":456239217", "\"id\":111"
                )
            )
        )
        // ملفات على مضيف غريب لا تُقدَّم.
        assertEquals(
            PlatformFailureKind.NO_VIDEO_FOUND,
            kind(
                vkJson(
                    files = """
                        "files":{"mp4_720":
                          "https://evil.example/v.mp4"},
                    """.trimIndent()
                )
            )
        )
    }

    // ---- Vocaroo: كشف وتسجيل وقانونية ----

    @Test
    fun `vocaroo detection registry and canonical`() {
        val url = "https://vocaroo.com/147ihPjEAgR1"
        assertEquals("Vocaroo", detectExternalPlatform(url))
        assertEquals(
            ExtractorSite.VOCAROO,
            extractorSiteForPlatform("Vocaroo")
        )
        assertTrue(hasRegisteredExtractor("Vocaroo"))
        assertTrue(isCanonicalVideoUrl("Vocaroo", url))
        assertTrue(shouldSkipRedirectResolve("Vocaroo", url))
        assertEquals("147ihPjEAgR1", extractVocarooId(url))
        assertEquals(
            "147ihPjEAgR1",
            extractVocarooId("https://voca.ro/147ihPjEAgR1")
        )
        assertEquals(
            "14vPHpVBy2mc",
            extractVocarooId(
                "https://vocaroo.com/embed/14vPHpVBy2mc"
            )
        )
        // القديم /i/s<id> يحوّل حياً إلى /<id>.
        assertEquals(
            "RjYAtuB6NW",
            extractVocarooId(
                "https://vocaroo.com/i/sRjYAtuB6NW"
            )
        )
        assertFalse(
            isCanonicalVideoUrl(
                "Vocaroo", "https://vocaroo.com/privacy"
            )
        )
        assertFalse(
            isCanonicalVideoUrl(
                "Vocaroo", "https://vocaroo.com/"
            )
        )
        // مضيف الوسائط لا يُصنَّف صفحة.
        assertNull(
            detectExternalPlatform(
                "https://media.vocaroo.com/mp3/147ihPjEAgR1"
            )
        )
    }

    @Test
    fun `vocaroo probe outcome pinned and honest`() {
        val resolved = vocarooProbeOutcome(
            code = 206,
            contentType = "audio/mpeg",
            sizeBytes = 758016L,
            recordingId = "147ihPjEAgR1"
        )
        assertTrue(resolved is PlatformMediaOutcome.Resolved)
        resolved as PlatformMediaOutcome.Resolved
        assertEquals(1, resolved.options.size)
        assertEquals(
            FacebookVideoQuality.AUDIO_ONLY,
            resolved.options[0].quality
        )
        assertEquals(
            "https://media.vocaroo.com/mp3/147ihPjEAgR1",
            resolved.options[0].url
        )
        assertEquals(758016L, resolved.options[0].sizeBytes)
        assertEquals("Vocaroo 147ihPjEAgR1", resolved.title)
        assertNull(resolved.author)
        fun kind(code: Int, type: String?) =
            (vocarooProbeOutcome(code, type, -1L, "147ihPjEAgR1")
                as PlatformMediaOutcome.Failed).kind
        assertEquals(
            PlatformFailureKind.NO_VIDEO_FOUND,
            kind(404, "application/json")
        )
        assertEquals(
            PlatformFailureKind.LOGIN_WALL_OR_PRIVATE,
            kind(403, "text/html")
        )
        // ردّ HTML بـ200 ليس التسجيل.
        assertEquals(
            PlatformFailureKind.PAGE_STRUCTURE_CHANGED,
            kind(200, "text/html")
        )
        assertEquals(
            PlatformFailureKind.PLATFORM_BLOCKED,
            kind(500, "text/html")
        )
    }

    // ---- iFunny: كشف وتسجيل وقانونية ----

    private val ifunnyUrl = "https://ifunny.co/video/" +
        "abdul-el-sayed-slams-trump-s-tariff-war-with-canada-LhZz423pD"
    private val ifunnyRef = IFunnyRef(
        "video",
        "abdul-el-sayed-slams-trump-s-tariff-war-with-canada-LhZz423pD",
        "LhZz423pD"
    )

    @Test
    fun `ifunny detection registry and canonical`() {
        assertEquals("iFunny", detectExternalPlatform(ifunnyUrl))
        assertEquals(
            ExtractorSite.IFUNNY,
            extractorSiteForPlatform("iFunny")
        )
        assertTrue(hasRegisteredExtractor("iFunny"))
        assertTrue(isCanonicalVideoUrl("iFunny", ifunnyUrl))
        assertTrue(
            shouldSkipRedirectResolve("iFunny", ifunnyUrl)
        )
        assertEquals(ifunnyRef, extractIFunnyRef(ifunnyUrl))
        assertEquals(
            "WYEmXoctD",
            extractIFunnyRef(
                "https://ifunny.co/picture/WYEmXoctD"
            )?.id
        )
        assertFalse(
            isCanonicalVideoUrl(
                "iFunny", "https://ifunny.co/user/someone"
            )
        )
        // مضيف الوسائط لا يُصنَّف صفحة.
        assertNull(
            detectExternalPlatform(
                "https://img.getfn.io/videos/abc_1.mp4"
            )
        )
    }

    private fun ifunnyHtml(
        ogUrl: String = ifunnyUrl,
        video: String? =
            "https://img.getfn.io/videos/840af1ca_1.mp4",
        extra: String = ""
    ): String = """
        <html><head>
        <meta property="og:url" content="$ogUrl"/>
        <meta property="og:title" content="عنوان المنشور - iFunny"/>
        <meta property="og:image" content="https://imageproxy.getfn.io/images/840af1ca_3.jpg"/>
        ${if (video != null) {
            """<meta property="og:video" content="$video"/>
               <meta property="og:video:width" content="640"/>
               <meta property="og:video:height" content="1138"/>"""
        } else {
            ""
        }}
        <meta name="author" content="TreatyOakLover911"/>
        $extra
        </head></html>
    """.trimIndent()

    @Test
    fun `ifunny page resolves pinned measured video`() {
        val outcome = parseIFunnyPage(ifunnyHtml(), ifunnyRef)
        assertTrue(outcome is PlatformMediaOutcome.Resolved)
        outcome as PlatformMediaOutcome.Resolved
        assertEquals("عنوان المنشور", outcome.title)
        assertEquals("TreatyOakLover911", outcome.author)
        assertEquals(
            "https://imageproxy.getfn.io/images/840af1ca_3.jpg",
            outcome.thumbnailUrl
        )
        assertEquals(1, outcome.options.size)
        val option = outcome.options[0]
        assertEquals(
            "https://img.getfn.io/videos/840af1ca_1.mp4",
            option.url
        )
        assertEquals(640, option.width)
        assertEquals(1138, option.height)
        // البعد الأقصر المقاس 640 = P480 بصدق.
        assertEquals(FacebookVideoQuality.P480, option.quality)
    }

    @Test
    fun `ifunny walls and pinning`() {
        fun kind(html: String): PlatformFailureKind =
            (parseIFunnyPage(html, ifunnyRef)
                as PlatformMediaOutcome.Failed).kind
        // منشور صورة: ليس ملف وسائط.
        assertEquals(
            PlatformFailureKind.NOT_MEDIA_FILE,
            kind(ifunnyHtml(video = null))
        )
        // og:url لمنشور آخر لا يُقدَّم (تثبيت المعرّف).
        assertEquals(
            PlatformFailureKind.PAGE_STRUCTURE_CHANGED,
            kind(
                ifunnyHtml(
                    ogUrl = "https://ifunny.co/video/other-Zzzzzzz99"
                )
            )
        )
        // فيديو على مضيف غريب لا يُقدَّم.
        assertEquals(
            PlatformFailureKind.PAGE_STRUCTURE_CHANGED,
            kind(
                ifunnyHtml(
                    video = "https://evil.example/v.mp4"
                )
            )
        )
        // تقييد عمر صريح بصيغة بيانات.
        assertEquals(
            PlatformFailureKind.AGE_RESTRICTED,
            kind(
                ifunnyHtml(
                    extra = """<script>{"nsfw":true}</script>"""
                )
            )
        )
    }
}

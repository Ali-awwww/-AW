package com.example.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * الجولة 24 (حزمة B) — منصات التحميل: تحقق حي يحاكي
 * الهاتف (gzip فقط، بلا كوكيز، بلا Accept-Encoding
 * يدوي — 2026-12-14) لعيّنة من المنصات الـ26
 * بمستخرجات التطبيق نفسها، ومنصة جديدة بتحقق حي:
 * Rutube (المنصة 27) بواجهة مشغّلها العامة بلا
 * مصادقة. الأشكال أدناه من الرد الحي نفسه (فيديو
 * عادي وShorts وبث مباشر وحجب بلد 404).
 */
class ContinuousRound24bTest {

    private val videoId = "681b8a29200208fa330eb427af69c12d"
    private val videoUrl = "https://rutube.ru/video/$videoId/"

    // ---- كشف وتسجيل وقانونية ----

    @Test
    fun `rutube detection registry and canonical`() {
        assertEquals("Rutube", detectExternalPlatform(videoUrl))
        assertEquals(
            ExtractorSite.RUTUBE, extractorSiteForPlatform("Rutube")
        )
        assertTrue(hasRegisteredExtractor("Rutube"))
        assertEquals(41, ExtractorSite.values().size) // الجولة 27ب: VK Video وVocaroo وiFunny
        assertTrue(isCanonicalVideoUrl("Rutube", videoUrl))
        assertTrue(shouldSkipRedirectResolve("Rutube", videoUrl))
        // أشكال حيّة: Shorts والتضمين بمعرّف 32 سداسياً نفسه.
        assertEquals(
            "b8d093f9b21cf58df94bcc2068a3f9ce",
            extractRutubeVideoId(
                "https://rutube.ru/shorts/" +
                    "b8d093f9b21cf58df94bcc2068a3f9ce/"
            )
        )
        assertEquals(
            videoId,
            extractRutubeVideoId(
                "https://rutube.ru/play/embed/$videoId"
            )
        )
        assertEquals(
            videoId,
            extractRutubeVideoId("https://www.rutube.ru/embed/$videoId")
        )
        // الخاص يُكشف ويُعدّ قانوني الشكل ليصل رسالة الجدار
        // الصادقة، ولا يُستخرج منه معرّف عام أبداً.
        val privateUrl =
            "https://rutube.ru/video/private/$videoId/?p=secret"
        assertEquals("Rutube", detectExternalPlatform(privateUrl))
        assertTrue(isCanonicalVideoUrl("Rutube", privateUrl))
        assertTrue(isRutubePrivateVideoUrl(privateUrl))
        assertNull(extractRutubeVideoId(privateUrl))
        // صفحة مؤلف ورئيسية ليستا فيديو واحداً.
        assertFalse(
            isCanonicalVideoUrl(
                "Rutube", "https://rutube.ru/video/person/39093978/"
            )
        )
        assertFalse(
            isCanonicalVideoUrl("Rutube", "https://rutube.ru/")
        )
        // مضيف غريب بمسار مشابه لا يُصنَّف، ومعرّف ناقص يُرفض.
        assertNull(
            detectExternalPlatform(
                "https://rutube.ru.evil.com/video/$videoId/"
            )
        )
        assertNull(
            extractRutubeVideoId("https://rutube.ru/video/abc123/")
        )
    }

    // ---- تحليل الرد الحي الشكل ----

    private fun playJson(
        id: String = videoId,
        extra: String = "",
        balancer: String =
            """{"default":"https://bl.rutube.ru/route/$videoId.m3u8?expire=1797802942",""" +
                """"m3u8":"https://bl.rutube.ru/route/$videoId.m3u8?expire=1797802942"}"""
    ): String = """
        {"acl_access":{"allowed":true,"err_code":null,"err_text":""},
         "author":{"id":39093978,"name":"RUTUBE TV"},
         "duration":1527600,"has_video":true,"is_adult":false,
         "is_hidden":false,"live_streams":{},
         "stream_type":null,
         "thumbnail_url":"https://pic.rtbcdn.ru/video/x.jpg",
         "title":"На высоте, 1 сезон, 11 выпуск",
         "video_balancer":$balancer,
         "video_id":"$id",
         "video_url":"https://rutube.ru/video/$videoId/"$extra}
    """.trimIndent()

    @Test
    fun `rutube play options resolve with pinning`() {
        val parsed = parseRutubePlayOptions(playJson(), videoId)
        val info = (parsed as RutubeParseResult.Info).info
        assertEquals("На высоте, 1 сезон, 11 выпуск", info.title)
        assertEquals("RUTUBE TV", info.author)
        assertEquals(
            "https://pic.rtbcdn.ru/video/x.jpg", info.thumbnailUrl
        )
        assertTrue(info.masterUrl.contains("bl.rutube.ru"))
        // ردّ لفيديو آخر لا يُحلّ صامتاً.
        val other = parseRutubePlayOptions(
            playJson(id = "19df14b989e4a73cc8e7a90119a91135"), videoId
        )
        assertEquals(
            PlatformFailureKind.PAGE_STRUCTURE_CHANGED,
            (other as RutubeParseResult.Failed).kind
        )
        // جسم غير JSON = تغيّر شكل، لا «لا فيديو» كاذبة.
        val garbage = parseRutubePlayOptions("<html>login</html>", videoId)
        assertEquals(
            PlatformFailureKind.PAGE_STRUCTURE_CHANGED,
            (garbage as RutubeParseResult.Failed).kind
        )
    }

    @Test
    fun `rutube walls live and blocked honesty`() {
        fun kind(json: String): PlatformFailureKind =
            (parseRutubePlayOptions(json, videoId)
                as RutubeParseResult.Failed).kind
        // مخفي/مرفوض الوصول = جدار؛ بالغ = تقييد عمر.
        assertEquals(
            PlatformFailureKind.LOGIN_WALL_OR_PRIVATE,
            kind(playJson().replace(
                "\"is_hidden\":false", "\"is_hidden\":true"
            ))
        )
        assertEquals(
            PlatformFailureKind.LOGIN_WALL_OR_PRIVATE,
            kind(playJson().replace(
                "\"allowed\":true", "\"allowed\":false"
            ))
        )
        assertEquals(
            PlatformFailureKind.AGE_RESTRICTED,
            kind(playJson().replace(
                "\"is_adult\":false", "\"is_adult\":true"
            ))
        )
        // بث جارٍ حي الشكل: broadcast وlive_streams وبلا موازن.
        val live = playJson(balancer = "{}")
            .replace("\"stream_type\":null", "\"stream_type\":\"broadcast\"")
            .replace(
                "\"live_streams\":{}",
                "\"live_streams\":{\"hls\":[{\"url\":\"https://bl.rutube.ru/livestream/x/index.m3u8\"}]}"
            )
        assertEquals(PlatformFailureKind.LIVE_STREAM, kind(live))
        // 404 الحي: حجب بلد/حقوق مقابل رابط غير موجود.
        val blocked = """
            {"detail":{"id":20258106,"name":"blocking_rule_20258106",
             "type":"blocking_rule"}}
        """.trimIndent()
        assertEquals(PlatformFailureKind.GEO_BLOCKED, kind(blocked))
        val missing = """
            {"detail":{"id":11,"name":"default_does_not_exists_video",
             "type":"action_reason"}}
        """.trimIndent()
        assertEquals(PlatformFailureKind.NO_VIDEO_FOUND, kind(missing))
    }

    @Test
    fun `rutube master playlist options measured and deduped`() {
        // شكل القائمة الحية: كل ارتفاع مكرر على شبكتي توصيل.
        val master = """
            #EXTM3U
            #EXT-X-STREAM-INF:PROGRAM-ID=1,BANDWIDTH=312000,RESOLUTION=256x144
            https://salam-us-iptp-81.rtbcdn.ru/hls-vod/a/144.mp4.m3u8?i=256x144_312
            #EXT-X-STREAM-INF:PROGRAM-ID=1,BANDWIDTH=312000,RESOLUTION=256x144
            https://river-1.rutube.ru/hls-vod/b/144.mp4.m3u8?i=256x144_312
            #EXT-X-STREAM-INF:PROGRAM-ID=1,BANDWIDTH=549000,RESOLUTION=426x240
            https://salam-us-iptp-81.rtbcdn.ru/hls-vod/a/240.mp4.m3u8?i=426x240_549
            #EXT-X-STREAM-INF:PROGRAM-ID=1,BANDWIDTH=2454493,RESOLUTION=1920x800
            https://salam-us-iptp-81.rtbcdn.ru/hls-vod/a/800.mp4.m3u8?i=1920x800
        """.trimIndent()
        val masterUrl =
            "https://bl.rutube.ru/route/$videoId.m3u8?expire=1797802942"
        val options = parseRutubeMasterPlaylist(master, masterUrl)
        assertEquals(3, options.size)
        // تنازلي الارتفاع، أبعاد مقاسة، أول شبكة توصيل تبقى.
        assertEquals(800, options[0].height)
        assertEquals(1920, options[0].width)
        assertEquals(
            FacebookVideoQuality.P720, options[0].quality
        )
        assertEquals(240, options[1].height)
        assertEquals(144, options[2].height)
        assertTrue(options[2].url.contains("rtbcdn.ru"))
        // انتهاء الموقّع محفوظ من expire، والحجم مجهول بصدق.
        assertEquals(1797802942000L, options[0].expiresAtMs)
        assertEquals(-1L, options[0].sizeBytes)
        assertTrue(options.all { isHlsPlaylistUrl(it.url) })
    }
}

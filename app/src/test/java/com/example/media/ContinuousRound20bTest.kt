package com.example.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * الجولة 20 (حزمة B) — منصات التحميل: إعادة تحقق حي
 * يحاكي الهاتف (gzip فقط، بلا كوكيز، بلا Accept-Encoding
 * يدوي — 2026-12-13) لعيّنة من المنصات الـ23، ومنصة
 * جديدة بتحقق حي: Bluesky (المنصة 24) بواجهة AppView
 * العامة بلا مصادقة. الأشكال أدناه من الردود الحية
 * نفسها (resolveHandle/getPosts/قائمة HLS بدرجات
 * RESOLUTION)، والفشل الصادق لكل شكل بلا فيديو.
 * مستبعَدة حياً وموثقة في BlueskyExtractor: Mixcloud
 * وBilibili وTwitch clips.
 */
class ContinuousRound20bTest {

    // ---- كشف وتسجيل وقانونية ----

    @Test
    fun `bluesky detection registry and canonical`() {
        assertEquals(
            "Bluesky",
            detectExternalPlatform(
                "https://bsky.app/profile/bsky.app/post/3myi3k45jh22z"
            )
        )
        assertEquals(
            ExtractorSite.BLUESKY,
            extractorSiteForPlatform("Bluesky")
        )
        assertTrue(hasRegisteredExtractor("Bluesky"))
        assertTrue(
            isCanonicalVideoUrl(
                "Bluesky",
                "https://bsky.app/profile/bsky.app/post/3myi3k45jh22z"
            )
        )
        assertTrue(
            shouldSkipRedirectResolve(
                "Bluesky",
                "https://bsky.app/profile/bsky.app/post/3myi3k45jh22z"
            )
        )
        // صفحة ملف ليست منشوراً واحداً.
        assertFalse(
            isCanonicalVideoUrl(
                "Bluesky", "https://bsky.app/profile/bsky.app"
            )
        )
    }

    @Test
    fun `bluesky media host and lookalikes are not platform pages`() {
        // مضيف الوسائط المستخرَجة لا يُصنَّف صفحة منصة
        // فيرفضه بدء التحميل بعد استخراج ناجح.
        assertNull(
            detectExternalPlatform(
                "https://video.bsky.app/watch/did%3Aplc%3Ax/" +
                    "bafkrei/playlist.m3u8"
            )
        )
        assertNull(
            detectExternalPlatform(
                "https://public.api.bsky.app/xrpc/app.bsky.feed.getPosts"
            )
        )
        assertNull(
            detectExternalPlatform(
                "https://bsky.app.evil.com/profile/a.b/post/3myi3k45jh22z"
            )
        )
        assertNull(
            extractBlueskyPostRef(
                "https://bsky.app.evil.com/profile/a.b/post/3myi3k45jh22z"
            )
        )
    }

    @Test
    fun `bluesky post ref shapes`() {
        assertEquals(
            BlueskyPostRef("bsky.app", "3myi3k45jh22z"),
            extractBlueskyPostRef(
                "https://bsky.app/profile/bsky.app/post/3myi3k45jh22z"
            )
        )
        assertEquals(
            BlueskyPostRef(
                "did:plc:z72i7hdynmk6r22z27h6tvur", "3myi3k45jh22z"
            ),
            extractBlueskyPostRef(
                "https://bsky.app/profile/" +
                    "did:plc:z72i7hdynmk6r22z27h6tvur/post/3myi3k45jh22z"
            )
        )
        assertEquals(
            BlueskyPostRef("nytimes.com", "3l7n7hlp6bd2t"),
            extractBlueskyPostRef(
                "https://www.bsky.app/profile/nytimes.com/post/3l7n7hlp6bd2t"
            )
        )
        // بلا نقطة في المعرّف، ومفتاح قصير، ومسار زائد.
        assertNull(
            extractBlueskyPostRef(
                "https://bsky.app/profile/bsky/post/3myi3k45jh22z"
            )
        )
        assertNull(
            extractBlueskyPostRef(
                "https://bsky.app/profile/bsky.app/post/abc"
            )
        )
        assertNull(
            extractBlueskyPostRef(
                "https://bsky.app/profile/bsky.app/post/3myi3k45jh22z/likes"
            )
        )
    }

    // ---- تحليل الردود الحية ----

    @Test
    fun `resolved did parse`() {
        assertEquals(
            "did:plc:z72i7hdynmk6r22z27h6tvur",
            parseBlueskyResolvedDid(
                """{"did":"did:plc:z72i7hdynmk6r22z27h6tvur"}"""
            )
        )
        assertNull(parseBlueskyResolvedDid("""{"error":"InvalidRequest"}"""))
        assertNull(parseBlueskyResolvedDid("not json"))
    }

    private val livePostJson = """
        {"posts":[{"uri":"at://did:plc:z72i7hdynmk6r22z27h6tvur/app.bsky.feed.post/3myi3k45jh22z",
        "author":{"did":"did:plc:z72i7hdynmk6r22z27h6tvur","handle":"bsky.app","displayName":"Bluesky"},
        "record":{"text":"Also new in today's v1.136 update: iPad support!\n\nOne of our most-requested features"},
        "embed":{"cid":"bafkreiew3laj2to7km3kli6g5dmb7xbqygqa7otzirszqvnousjallw6eq",
        "playlist":"https://video.bsky.app/watch/did%3Aplc%3Az72i7hdynmk6r22z27h6tvur/bafkreiew3laj2to7km3kli6g5dmb7xbqygqa7otzirszqvnousjallw6eq/playlist.m3u8",
        "thumbnail":"https://video.bsky.app/watch/did%3Aplc%3Az72i7hdynmk6r22z27h6tvur/bafkreiew3laj2to7km3kli6g5dmb7xbqygqa7otzirszqvnousjallw6eq/thumbnail.jpg",
        "aspectRatio":{"height":1610,"width":2800},
        "${'$'}type":"app.bsky.embed.video#view"}}]}
    """.trimIndent()

    @Test
    fun `live video post parse`() {
        val (info, failure) = parseBlueskyPostVideo(livePostJson)
        assertNull(failure)
        assertEquals("Bluesky", info!!.author)
        assertEquals(
            "Also new in today's v1.136 update: iPad support!",
            info.title
        )
        assertTrue(info.playlistUrl.endsWith("/playlist.m3u8"))
        assertTrue(info.thumbnailUrl!!.endsWith("/thumbnail.jpg"))
        assertEquals(2800, info.aspectWidth)
        assertEquals(1610, info.aspectHeight)
    }

    @Test
    fun `record with media video parse`() {
        val json = """
            {"posts":[{"author":{"handle":"a.bsky.social"},
            "record":{"text":"quote"},
            "embed":{"${'$'}type":"app.bsky.embed.recordWithMedia#view",
            "record":{"${'$'}type":"app.bsky.embed.record#view"},
            "media":{"${'$'}type":"app.bsky.embed.video#view",
            "playlist":"https://video.bsky.app/watch/x/y/playlist.m3u8",
            "aspectRatio":{"width":720,"height":1280}}}}]}
        """.trimIndent()
        val (info, failure) = parseBlueskyPostVideo(json)
        assertNull(failure)
        assertEquals("a.bsky.social", info!!.author)
        assertEquals(720, info.aspectWidth)
    }

    @Test
    fun `honest failures for non video posts`() {
        // شكل حي: منشور مفقود يعود posts فارغة بـ200.
        assertEquals(
            PlatformFailureKind.NO_VIDEO_FOUND,
            parseBlueskyPostVideo("""{"posts":[]}""").second
        )
        // منشور صور: ليس ملف فيديو، لا «قد يكون محذوفاً».
        val images = """
            {"posts":[{"author":{"handle":"a.b"},"record":{"text":"pic"},
            "embed":{"${'$'}type":"app.bsky.embed.images#view","images":[]}}]}
        """.trimIndent()
        assertEquals(
            PlatformFailureKind.NOT_MEDIA_FILE,
            parseBlueskyPostVideo(images).second
        )
        // اقتباس وحده: فيديو المقتبَس ليس فيديو المنشور.
        val quoteOnly = """
            {"posts":[{"author":{"handle":"a.b"},"record":{"text":"q"},
            "embed":{"${'$'}type":"app.bsky.embed.record#view",
            "record":{"embed":{"${'$'}type":"app.bsky.embed.video#view",
            "playlist":"https://video.bsky.app/watch/x/y/playlist.m3u8"}}}}]}
        """.trimIndent()
        assertEquals(
            PlatformFailureKind.NOT_MEDIA_FILE,
            parseBlueskyPostVideo(quoteOnly).second
        )
        assertEquals(
            PlatformFailureKind.PAGE_STRUCTURE_CHANGED,
            parseBlueskyPostVideo("<html>blocked</html>").second
        )
        // رسالة الفشل باسم المنصة.
        assertTrue(
            platformFailureMessage(
                "Bluesky", PlatformFailureKind.NOT_MEDIA_FILE
            ).contains("Bluesky")
        )
    }

    // ---- خيارات الدرجات ----

    @Test
    fun `hls variants become measured options`() {
        val (info, _) = parseBlueskyPostVideo(livePostJson)
        // شكل القائمة الحية: درجتان RESOLUTION صريحتان.
        val master = """
            #EXTM3U
            #EXT-X-VERSION:3
            #EXT-X-STREAM-INF:PROGRAM-ID=0,BANDWIDTH=710640,CODECS="avc1.64001e",RESOLUTION=626x360
            360p/video.m3u8?session_id=abc
            #EXT-X-STREAM-INF:PROGRAM-ID=0,BANDWIDTH=2835792,CODECS="avc1.64001f",RESOLUTION=1252x720
            720p/video.m3u8?session_id=abc
        """.trimIndent()
        val options = blueskyVideoOptions(info!!, master)
        assertEquals(2, options.size)
        assertEquals(FacebookVideoQuality.P720, options[0].quality)
        assertTrue(options[0].url.contains("/720p/video.m3u8"))
        assertEquals(FacebookVideoQuality.P360, options[1].quality)
        assertTrue(options[1].url.contains("/360p/video.m3u8"))
    }

    @Test
    fun `playlist fallback uses aspect ratio honestly`() {
        val (info, _) = parseBlueskyPostVideo(livePostJson)
        // بلا قائمة درجات: خيار القائمة الأصلية، والجودة
        // من البعد الأقصر المقاس (1610) لا ادّعاء.
        val options = blueskyVideoOptions(info!!, null)
        assertEquals(1, options.size)
        assertEquals(info.playlistUrl, options[0].url)
        assertEquals(FacebookVideoQuality.P1080, options[0].quality)
        // بلا أبعاد أصلاً: UNKNOWN بصدق.
        val noAspect = info.copy(aspectWidth = 0, aspectHeight = 0)
        assertEquals(
            FacebookVideoQuality.UNKNOWN,
            blueskyVideoOptions(noAspect, null)[0].quality
        )
    }

    // ---- Streamable: كسر مثبت حياً (moo) ----

    @Test
    fun `streamable three char id and doubled scheme`() {
        assertEquals(
            "moo", extractStreamableId("https://streamable.com/moo")
        )
        assertTrue(
            isCanonicalVideoUrl(
                "Streamable", "https://streamable.com/moo"
            )
        )
        assertEquals(
            "https://cdn-cf-west.streamable.com/video/x.mp4",
            normalizeStreamableFileUrl(
                "https:https://cdn-cf-west.streamable.com/video/x.mp4"
            )
        )
        // شكل حي: حجم mp4 صفر وoriginal بلا رابط.
        val outcome = parseStreamableVideo(
            """{"title":"Please don't eat me!","files":{
            "mp4":{"url":"https:https://cdn-cf-west.streamable.com/video/x.mp4?Expires=1","height":480,"size":0},
            "original":{"url":"","height":0,"size":34220382}}}"""
        )
        val resolved = outcome as PlatformMediaOutcome.Resolved
        assertEquals(1, resolved.options.size)
        assertEquals(
            "https://cdn-cf-west.streamable.com/video/x.mp4?Expires=1",
            resolved.options[0].url
        )
        assertEquals(FacebookVideoQuality.P480, resolved.options[0].quality)
        assertEquals(-1L, resolved.options[0].sizeBytes)
        assertTrue(isExtractedPlatformMediaUrl(resolved.options[0].url))
    }

    // ---- Rumble: كسر مثبت حياً (ua.tar) ----

    @Test
    fun `rumble tar hls variants and timeline excluded`() {
        // شكل حي 2026-12-13: ua.tar درجات chunklist،
        // والmp4 الوحيد timeline مصغّر 320x180.
        val html = """
            <html><head><title>Why I Don&apos;t - Rumble</title></head>
            <body><script>p.f["v7d7yck"]={"w":1920,"h":1080,
            "u":{"timeline":{"url":"https:\/\/hugh.cdn.rumble.cloud\/video\/x\/AUrXA.Faa.mp4",
            "meta":{"bitrate":11,"size":1058722,"w":320,"h":180}},
            "audio":{"url":"https:\/\/hugh.cdn.rumble.cloud\/video\/x\/AUrXA.Gaa.aac",
            "meta":{"bitrate":195,"size":17135155,"w":0,"h":0}},
            "hls":{"url":"https:\/\/rumble.com\/hls-vod\/trRI3IbeyaI\/playlist.m3u8"}},
            "ua":{"tar":{
            "360":{"url":"https:\/\/hugh.cdn.rumble.cloud\/video\/x\/AUrXA.baa.tar?r_file=chunklist.m3u8&r_type=application%2Fvnd.apple.mpegurl&r_range=1-2",
            "meta":{"bitrate":673,"size":60098560,"w":640,"h":360}},
            "720":{"url":"https:\/\/hugh.cdn.rumble.cloud\/video\/x\/AUrXA.gaa.tar?r_file=chunklist.m3u8&r_range=3-4",
            "meta":{"bitrate":2136,"size":190699520,"w":1280,"h":720}},
            "1080":{"url":"https:\/\/hugh.cdn.rumble.cloud\/video\/x\/AUrXA.haa.tar?r_file=chunklist.m3u8&r_range=5-6",
            "meta":{"bitrate":4098,"size":365772800,"w":1920,"h":1080}}},
            "aac":{"192":{"url":"https:\/\/hugh.cdn.rumble.cloud\/video\/x\/AUrXA.Gaa.aac",
            "meta":{"bitrate":195,"size":17135155,"w":0,"h":0}}}},
            "author":{"name":"Josh Holyfield"}}</script></body></html>
        """.trimIndent()
        val outcome = parseRumbleEmbedPage(html)
        val resolved = outcome as PlatformMediaOutcome.Resolved
        assertEquals(3, resolved.options.size)
        assertEquals(FacebookVideoQuality.P1080, resolved.options[0].quality)
        assertEquals(1920, resolved.options[0].width)
        assertEquals(1080, resolved.options[0].height)
        assertEquals(365772800L, resolved.options[0].sizeBytes)
        assertTrue(
            resolved.options.all { it.url.contains("r_file=chunklist.m3u8") }
        )
        assertTrue(resolved.options.none { it.url.contains("Faa.mp4") })
        assertEquals("Josh Holyfield", resolved.author)
    }
}

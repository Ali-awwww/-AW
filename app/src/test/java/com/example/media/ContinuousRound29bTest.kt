package com.example.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * الجولة 29 (حزمة B): Bilibili (المنصة 37) مثبتة حياً —
 * صفحة تحمل `videoData` مثبَّتاً وplayurl DASH بنسخ AVC
 * مقاسة حتى 480p بلا دخول. الأشكال أدناه من بنى الردود
 * الحية (BV1oMCozLEPz وBV1xx411c7mD). Mixcloud وLikee
 * وTwitch مستبعدة بالأدلة في BilibiliExtractor.
 */
class ContinuousRound29bTest {

    private val pageHtml = """
        <html><script>window.__INITIAL_STATE__={"videoData":{
        "bvid":"BV1oMCozLEPz","aid":117768305253721,"videos":1,
        "pic":"http://i1.hdslb.com/bfs/archive/cover.jpg",
        "title":"我逃离了全世界最恐怖的监狱","state":0,"duration":798,
        "rights":{"bp":0,"elec":0,"download":1,"movie":0,"pay":0,
        "ugc_pay":0,"arc_pay":0},
        "owner":{"mid":546195,"name":"老番茄"},
        "cid":44370628138,
        "dimension":{"width":3840,"height":2160,"rotate":0},
        "pages":[{"cid":44370628138,"page":1,
        "part":"我逃离了全世界最恐怖的监狱","duration":798,
        "dimension":{"width":3840,"height":2160,"rotate":0}}],
        "is_upower_exclusive":false},"upData":{}};</script></html>
    """.trimIndent()

    private val playUrlJson = """
        {"code":0,"message":"OK","ttl":1,"data":{"quality":64,
        "accept_quality":[120,116,80,64,32,16],"dash":{
        "duration":798,
        "video":[
        {"id":32,"baseUrl":"https://upos-sz-mirrorcosov.bilivideo.com/upgcxcode/38/81/44370628138/v32.m4s?deadline=1797246478&upsig=abc",
         "bandwidth":160551,"codecs":"avc1.64001F","width":852,"height":480},
        {"id":32,"baseUrl":"https://upos-hz-mirrorakam.akamaized.net/upgcxcode/38/81/44370628138/v32h.m4s?deadline=1797246478",
         "bandwidth":110419,"codecs":"hvc1.1.6.L120.90","width":852,"height":480},
        {"id":16,"baseUrl":"https://upos-hz-mirrorakam.akamaized.net/upgcxcode/38/81/44370628138/v16.m4s?deadline=1797246478",
         "bandwidth":109031,"codecs":"avc1.64001E","width":640,"height":360}],
        "audio":[
        {"id":30232,"baseUrl":"https://upos-sz-mirrorcosov.bilivideo.com/upgcxcode/38/81/44370628138/a32.m4s?deadline=1797246478",
         "bandwidth":84158,"codecs":"mp4a.40.2"},
        {"id":30280,"baseUrl":"https://upos-sz-mirrorcosov.bilivideo.com/upgcxcode/38/81/44370628138/a80.m4s?deadline=1797246478",
         "bandwidth":161054,"codecs":"mp4a.40.2"}]}}}
    """.trimIndent()

    @Test
    fun `bilibili detection registry and canonical`() {
        val url = "https://www.bilibili.com/video/BV1oMCozLEPz"
        assertEquals("Bilibili", detectExternalPlatform(url))
        assertEquals(
            "Bilibili",
            detectExternalPlatform("https://m.bilibili.com/video/av2")
        )
        assertEquals(
            "Bilibili",
            detectExternalPlatform("https://b23.tv/BV1xx411c7mD")
        )
        assertEquals(
            ExtractorSite.BILIBILI,
            extractorSiteForPlatform("Bilibili")
        )
        assertTrue(hasRegisteredExtractor("Bilibili"))
        assertEquals(38, ExtractorSite.values().size)
        assertTrue(isCanonicalVideoUrl("Bilibili", url))
        assertTrue(shouldSkipRedirectResolve("Bilibili", url))
        // المختصر يُحلّ توجيهه أولاً لا يُستخرج مباشرة.
        assertFalse(
            isCanonicalVideoUrl(
                "Bilibili", "https://b23.tv/BV1xx411c7mD"
            )
        )
        // قناة وbangumi وCDN الوسائط ليست فيديو واحداً/صفحة.
        assertFalse(
            isCanonicalVideoUrl(
                "Bilibili", "https://space.bilibili.com/546195"
            )
        )
        assertNull(
            detectExternalPlatform(
                "https://upos-sz-mirrorcosov.bilivideo.com/x.m4s"
            )
        )
        assertNull(
            detectExternalPlatform(
                "https://www.bilibili.com.evil.example/video/BV1oMCozLEPz"
            )
        )
        assertEquals(
            BilibiliRef("BV1oMCozLEPz", 2),
            extractBilibiliRef("$url?p=2")
        )
        assertEquals(
            BilibiliRef("av2", 1),
            extractBilibiliRef("https://www.bilibili.com/video/av2/")
        )
    }

    @Test
    fun `bilibili page pinned with author and cover`() {
        val (data, failure) = parseBilibiliPage(
            pageHtml, BilibiliRef("BV1oMCozLEPz")
        )
        assertNull(failure)
        assertEquals(44370628138L, data!!.cid)
        assertEquals("我逃离了全世界最恐怖的监狱", data.title)
        assertEquals("老番茄", data.author)
        assertEquals(
            "https://i1.hdslb.com/bfs/archive/cover.jpg",
            data.thumbnailUrl
        )
    }

    @Test
    fun `bilibili page walls classified honestly`() {
        // معرّف باطل: videoData فارغ في الصفحة الحية.
        val (none, noneFailure) = parseBilibiliPage(
            """<html><script>{"videoData":{"stat":{},
            "owner":{}},"availableVideoList":[{"aid":0,
            "bvid":"","cid":0}]}</script>视频不见了</html>""",
            BilibiliRef("BV1xx411c7mX")
        )
        assertNull(none)
        assertEquals(PlatformFailureKind.NO_VIDEO_FOUND, noneFailure)
        // videoData لغير المطلوب: لا حلّ لمحتوى آخر.
        val (other, otherFailure) = parseBilibiliPage(
            pageHtml, BilibiliRef("BV1xx411c7mD")
        )
        assertNull(other)
        assertEquals(
            PlatformFailureKind.PAGE_STRUCTURE_CHANGED, otherFailure
        )
        // مدفوع: جدار صادق.
        val paidHtml = pageHtml.replace(
            "\"pay\":0", "\"pay\":1"
        )
        val (paid, paidFailure) = parseBilibiliPage(
            paidHtml, BilibiliRef("BV1oMCozLEPz")
        )
        assertNull(paid)
        assertEquals(
            PlatformFailureKind.LOGIN_WALL_OR_PRIVATE, paidFailure
        )
    }

    @Test
    fun `bilibili multipart selects part cid and title`() {
        val multi = pageHtml.replace(
            "\"pages\":[{\"cid\":44370628138,\"page\":1,",
            "\"pages\":[{\"cid\":111,\"page\":1,\"part\":\"الأول\"}," +
                "{\"cid\":222,\"page\":2,\"part\":\"الثاني\"}," +
                "{\"cid\":44370628138,\"page\":3,"
        )
        val (data, failure) = parseBilibiliPage(
            multi, BilibiliRef("BV1oMCozLEPz", 2)
        )
        assertNull(failure)
        assertEquals(222L, data!!.cid)
        assertTrue(data.title!!.endsWith("الثاني"))
    }

    @Test
    fun `bilibili dash avc measured with mux audio`() {
        val page = BilibiliPageData(
            44370628138L, "عنوان", "老番茄", null
        )
        val outcome = parseBilibiliPlayUrl(playUrlJson, page)
        assertTrue(outcome is PlatformMediaOutcome.Resolved)
        outcome as PlatformMediaOutcome.Resolved
        // نسختا AVC مقاستان + صوت فقط؛ HEVC متخطاة.
        assertEquals(3, outcome.options.size)
        val p360 = outcome.options[0]
        assertEquals(FacebookVideoQuality.P360, p360.quality)
        assertEquals(640, p360.width)
        assertEquals(360, p360.height)
        assertTrue(p360.needsAudioMux)
        assertTrue(p360.audioUrl!!.contains("a80.m4s"))
        assertEquals(1797246478000L, p360.expiresAtMs)
        val p480 = outcome.options[1]
        assertEquals(FacebookVideoQuality.P480, p480.quality)
        assertEquals(852, p480.width)
        assertEquals(480, p480.height)
        assertEquals(
            FacebookVideoQuality.AUDIO_ONLY,
            outcome.options[2].quality
        )
        assertEquals("老番茄", outcome.author)
    }

    @Test
    fun `bilibili playurl error codes classified`() {
        val page = BilibiliPageData(1L, null, null, null)
        fun kind(json: String) =
            (parseBilibiliPlayUrl(json, page)
                as PlatformMediaOutcome.Failed).kind
        assertEquals(
            PlatformFailureKind.NO_VIDEO_FOUND,
            kind("""{"code":-404,"message":"啥都木有"}""")
        )
        assertEquals(
            PlatformFailureKind.LOGIN_WALL_OR_PRIVATE,
            kind("""{"code":-403,"message":"访问权限不足"}""")
        )
        assertEquals(
            PlatformFailureKind.PLATFORM_BLOCKED,
            kind("""{"code":-412,"message":"请求被拦截"}""")
        )
        assertEquals(
            PlatformFailureKind.NO_VIDEO_FOUND,
            kind("""{"code":0,"data":{}}""")
        )
    }

    @Test
    fun `bilibili cdn referer and deadline expiry`() {
        assertEquals(
            "https://www.bilibili.com/",
            mediaRefererForUrl(
                "https://upos-sz-mirrorcosov.bilivideo.com/upgcxcode/x.m4s"
            )
        )
        assertEquals(
            "https://www.bilibili.com/",
            mediaRefererForUrl(
                "https://upos-hz-mirrorakam.akamaized.net/upgcxcode/x.m4s"
            )
        )
        // مرآة akamaized العامة بلا مسار Bilibili: لا مرجع مخترع.
        assertNull(
            mediaRefererForUrl(
                "https://other.akamaized.net/video.mp4"
            )
        )
        assertEquals(
            1797246478000L,
            extractMediaUrlExpiryMs(
                "https://x.bilivideo.com/v.m4s?deadline=1797246478"
            )
        )
    }
}

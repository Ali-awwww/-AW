package com.example.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * الجولة 18 حزمة A (منصات): تسمية جودة إنستغرام وتيك
 * توك من أبعاد مقاسة فعلية في بيانات الاستخراج
 * (width/height بجانب رابط الوسيط) بدل ادعاء HD/SD،
 * مع سقوط صادق UNKNOWN عند غياب الأبعاد، وأبعاد
 * og:video احتياطاً للوسيط الوحيد فقط. دروز نقية.
 */
class ContinuousRound18aTest {

    // --- إنستغرام: أبعاد من بيانات الوسيط نفسه ---

    @Test
    fun `instagram dimensions object labels measured size`() {
        val html = """
            {"shortcode":"WantedPost1","dimensions":{"height":1280,"width":720},
             "video_url":"https://scontent.cdninstagram.com/v/a.mp4"}
        """.trimIndent()
        val option = extractInstagramMediaOptions(html, "WantedPost1")[0]
        assertEquals(720, option.width)
        assertEquals(1280, option.height)
        assertEquals(FacebookVideoQuality.P720, option.quality)
        assertEquals("720×1280", resolvedOptionQualityLabel(option))
        assertEquals(
            "720×1280 • 10 MB", resolvedOptionLabel(option, "10 MB")
        )
    }

    @Test
    fun `instagram dimensions reversed and original pair`() {
        val reversed = """
            {"dimensions":{"width":1080,"height":1080},
             "video_url":"https://scontent.cdninstagram.com/v/a.mp4"}
        """.trimIndent()
        val a = extractInstagramMediaOptions(reversed)[0]
        assertEquals(1080, a.width)
        assertEquals(1080, a.height)
        assertEquals(FacebookVideoQuality.P1080, a.quality)

        val original = """
            {"original_width":540,"original_height":960,
             "video_url":"https://scontent.cdninstagram.com/v/b.mp4"}
        """.trimIndent()
        val b = extractInstagramMediaOptions(original)[0]
        assertEquals(540, b.width)
        assertEquals(960, b.height)
        assertEquals(FacebookVideoQuality.P480, b.quality)
        assertEquals("540×960", resolvedOptionQualityLabel(b))
    }

    @Test
    fun `instagram small measured video is not labeled sd`() {
        val html = """
            {"dimensions":{"height":480,"width":270},
             "video_url":"https://scontent.cdninstagram.com/v/a.mp4"}
        """.trimIndent()
        val option = extractInstagramMediaOptions(html)[0]
        assertEquals("270×480", resolvedOptionQualityLabel(option))
        assertFalse(resolvedOptionLabel(option, "1 MB").contains("SD"))
        assertFalse(resolvedOptionLabel(option, "1 MB").contains("HD"))
    }

    @Test
    fun `instagram without dimensions falls back honestly`() {
        val html =
            """{"video_url":"https://scontent.cdninstagram.com/v/a.mp4"}"""
        val option = extractInstagramMediaOptions(html)[0]
        assertEquals(0, option.width)
        assertEquals(0, option.height)
        assertEquals(FacebookVideoQuality.UNKNOWN, option.quality)
        assertEquals("الملف الأصلي", resolvedOptionQualityLabel(option))
    }

    @Test
    fun `instagram og dimensions only for single video`() {
        val single = """
            <meta property="og:video:width" content="720"/>
            <meta property="og:video:height" content="1280"/>
            {"video_url":"https://scontent.cdninstagram.com/v/a.mp4"}
        """.trimIndent()
        val option = extractInstagramMediaOptions(single)[0]
        assertEquals(720, option.width)
        assertEquals(1280, option.height)
        assertEquals("720×1280", resolvedOptionQualityLabel(option))

        // كاروسيل: أبعاد og تصف المنشور لا كل وسيط —
        // وسيط بلا أبعاد خاصة يبقى UNKNOWN بصدق.
        val carousel = """
            <meta property="og:video:width" content="720"/>
            <meta property="og:video:height" content="1280"/>
            {"shortcode":"WantedPost1",
             "dimensions":{"height":1350,"width":1080},
             "video_url":"https://scontent.cdninstagram.com/v/one.mp4",
             "video_url":"https://scontent.cdninstagram.com/v/two.mp4"}
        """.trimIndent()
        val options = extractInstagramMediaOptions(carousel, "WantedPost1")
        assertEquals(2, options.size)
        assertEquals(1080, options[0].width)
        assertEquals(1350, options[0].height)
        assertEquals(0, options[1].width)
        assertEquals(FacebookVideoQuality.UNKNOWN, options[1].quality)
        assertEquals(
            "الملف الأصلي", resolvedOptionQualityLabel(options[1])
        )
    }

    @Test
    fun `instagram carousel each video keeps own dimensions`() {
        val html = """
            {"shortcode":"WantedPost1",
             "dimensions":{"height":1280,"width":720},
             "video_url":"https://scontent.cdninstagram.com/v/one.mp4",
             "dimensions":{"height":640,"width":640},
             "video_url":"https://scontent.cdninstagram.com/v/two.mp4"}
        """.trimIndent()
        val options = extractInstagramMediaOptions(html, "WantedPost1")
        assertEquals(2, options.size)
        assertEquals("720×1280", resolvedOptionQualityLabel(options[0]))
        assertEquals("640×640", resolvedOptionQualityLabel(options[1]))
        assertEquals("فيديو 1", options[0].label)
        assertEquals("فيديو 2", options[1].label)
    }

    @Test
    fun `instagram bare thumbnail width height not stolen`() {
        // width/height عارية لمرشح صورة مصغرة — لا تُنسب
        // للفيديو؛ بلا dimensions/original يبقى UNKNOWN.
        val html = """
            {"image_versions2":{"candidates":[
              {"width":320,"height":320,
               "url":"https://scontent.cdninstagram.com/t.jpg"}]},
             "video_url":"https://scontent.cdninstagram.com/v/a.mp4"}
        """.trimIndent()
        val option = extractInstagramMediaOptions(html)[0]
        assertEquals(0, option.width)
        assertEquals(FacebookVideoQuality.UNKNOWN, option.quality)
    }

    @Test
    fun `instagram polaris video versions with far unique dimensions`() {
        // الشكل الحي (2026-12-13): لا video_url؛
        // video_versions بإدخالات type/url، وoriginal_*
        // وحيدة في الصفحة بعيدة عنها بمرشحات صورة.
        val filler = "\"candidate\":\"" + "x".repeat(6000) + "\","
        val html = """
            {"code":"WantedPost1","original_height":1908,
             "original_width":1074,
             "display_uri":"https:\/\/scontent.cdninstagram.com\/cover.jpg",
             $filler
             "video_versions":[
               {"type":101,"url":"https:\/\/scontent.cdninstagram.com\/v\/a.mp4"},
               {"type":102,"url":"https:\/\/scontent.cdninstagram.com\/v\/b.mp4"}]}
        """.trimIndent()
        val options = extractInstagramMediaOptions(html, "WantedPost1")
        assertEquals(1, options.size)
        assertEquals(
            "https://scontent.cdninstagram.com/v/a.mp4", options[0].url
        )
        assertEquals(1074, options[0].width)
        assertEquals(1908, options[0].height)
        assertEquals("1074×1908", resolvedOptionQualityLabel(options[0]))
    }

    @Test
    fun `instagram polaris display uri image fallback`() {
        val html = """
            {"code":"WantedPost1","original_height":1350,
             "original_width":1080,
             "display_uri":"https:\/\/scontent.cdninstagram.com\/p.jpg"}
        """.trimIndent()
        val options = extractInstagramMediaOptions(html, "WantedPost1")
        assertEquals(1, options.size)
        assertEquals(
            "https://scontent.cdninstagram.com/p.jpg", options[0].url
        )
        assertEquals(1080, options[0].width)
        assertEquals(1350, options[0].height)
    }

    // --- تيك توك: أبعاد كائن video نفسه ---

    @Test
    fun `tiktok video width height labels measured size`() {
        val html = """
            {"itemStruct":{"id":"7300000000000000001","video":{
              "height":1024,"width":576,"duration":30,
              "cover":"https://p16.tiktok.com/cover.jpg",
              "playAddr":"https://v16.tiktok.com/play.mp4",
              "downloadAddr":"https://v16.tiktok.com/dl.mp4"}}}
        """.trimIndent()
        val option = extractTikTokVideoOptions(
            html, "7300000000000000001"
        )[0]
        assertEquals(576, option.width)
        assertEquals(1024, option.height)
        assertEquals(FacebookVideoQuality.P480, option.quality)
        assertEquals("576×1024", resolvedOptionQualityLabel(option))
    }

    @Test
    fun `tiktok width first and download addr fallback`() {
        val html = """
            {"video":{"width":720,"height":1280,
              "downloadAddr":"https://v16.tiktok.com/dl.mp4"}}
        """.trimIndent()
        val option = extractTikTokVideoOptions(html)[0]
        assertEquals(720, option.width)
        assertEquals(1280, option.height)
        assertEquals(FacebookVideoQuality.P720, option.quality)
        assertFalse(resolvedOptionLabel(option, "5 MB").contains("SD"))
    }

    @Test
    fun `tiktok without dimensions falls back honestly`() {
        val html = """{"playAddr":"https://v16.tiktok.com/play.mp4"}"""
        val option = extractTikTokVideoOptions(html)[0]
        assertEquals(0, option.width)
        assertEquals(0, option.height)
        assertEquals(FacebookVideoQuality.UNKNOWN, option.quality)
        assertEquals("الملف الأصلي", resolvedOptionQualityLabel(option))
    }

    @Test
    fun `tiktok og dimensions fallback when video object lacks them`() {
        val html = """
            <meta property="og:video:width" content="576"/>
            <meta property="og:video:height" content="1024"/>
            {"playAddr":"https://v16.tiktok.com/play.mp4"}
        """.trimIndent()
        val option = extractTikTokVideoOptions(html)[0]
        assertEquals(576, option.width)
        assertEquals(1024, option.height)
        assertEquals("576×1024", resolvedOptionQualityLabel(option))
    }

    @Test
    fun `tiktok embedded dimensions beat og page dimensions`() {
        val html = """
            <meta property="og:video:width" content="360"/>
            <meta property="og:video:height" content="640"/>
            {"video":{"height":1920,"width":1080,
              "playAddr":"https://v16.tiktok.com/play.mp4"}}
        """.trimIndent()
        val option = extractTikTokVideoOptions(html)[0]
        assertEquals(1080, option.width)
        assertEquals(1920, option.height)
        assertEquals(FacebookVideoQuality.P1080, option.quality)
    }

    @Test
    fun `tiktok cross border block classified blocked not structure`() {
        // الشكل الحي (2026-12-13): webapp.video-detail
        // برفض منطقة صريح وبلا playAddr.
        val html = """
            <title>TikTok - Make Your Day</title>
            {"webapp.video-detail":{"statusCode":10231,
             "statusMsg":"cross_border_violation"}}
        """.trimIndent()
        val outcome = tikTokPageOutcome(html, "7694284977655106824")
        assertTrue(outcome is TikTokPageOutcome.Failed)
        assertEquals(
            TikTokFailureKind.TIKTOK_BLOCKED,
            (outcome as TikTokPageOutcome.Failed).kind
        )
        assertTrue(tikTokFailureShowsRecheck(outcome.kind))
    }

    // --- تسمية عامة وريديت ---

    @Test
    fun `quality label without dimensions keeps rung label`() {
        val plain = ResolvedMediaOption(
            FacebookVideoQuality.P720, "https://example.com/a.mp4"
        )
        assertEquals("720p", resolvedOptionQualityLabel(plain))
        val half = plain.copy(width = 720)
        assertEquals("720p", resolvedOptionQualityLabel(half))
    }

    @Test
    fun `reddit dash representation dimensions carried to label`() {
        val mpd = """
            <MPD><Period><AdaptationSet mimeType="video/mp4">
            <Representation bandwidth="800000" width="480" height="854"
              mimeType="video/mp4"><BaseURL>CMAF_480.mp4</BaseURL>
            </Representation>
            <Representation bandwidth="200000" width="270" height="480"
              mimeType="video/mp4"><BaseURL>CMAF_270.mp4</BaseURL>
            </Representation>
            </AdaptationSet></Period></MPD>
        """.trimIndent()
        val options = redditDashOptions("abc123", mpd)
        assertEquals(2, options.size)
        // لا قراءة bandwidth عرضاً: 480×854 درجة P480 لا P720.
        assertTrue(options.any {
            it.quality == FacebookVideoQuality.P480 && it.width == 480
        })
        assertTrue(options.any {
            resolvedOptionQualityLabel(it) == "480×854"
        })
        assertTrue(options.any {
            resolvedOptionQualityLabel(it) == "270×480"
        })
    }
}

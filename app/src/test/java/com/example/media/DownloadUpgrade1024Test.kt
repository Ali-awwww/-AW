package com.example.media

import com.example.ui.screens.isDownloadableVideoLink
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v1.0.24 — اختبارات ترقية التنزيل على نمط SnapTube
 * (خطة ANALYSIS.md §8): دروز نقية خالصة (بلا Android
 * وبلا شبكة) — تُختَبَر باختبارات وحدة عادية.
 *
 * التغطية: حلّ الروابط القصيرة (خطوة 1)، طلب المتصفح
 * الكامل (خطوة 2)، سلسلة الاستخراج — بيان DASH ومفاتيح
 * التضمين والحالات الطرفية (خطوة 3)، سجل المستخرجات
 * وإنستغرام وتيك توك (خطوة 4)، سلّم الجودة والدمج
 * والاستئناف (خطوتا 5 و6)، كشف التوقف (خطوة 8)،
 * وكشف روابط المتصفح الداخلي (خطوة 9).
 */
class DownloadUpgrade1024Test {

    // ---------------------------------------------------------------
    // خطوة 1 — حلّ الروابط القصيرة والمغلَّفة
    // ---------------------------------------------------------------

    @Test
    fun `unwrapShareUrl strips share_url from share-r link`() {
        val wrapped = "https://www.facebook.com/share/r/1Abc/?share_url=https%3A%2F%2Fwww.facebook.com%2Fwatch%2F%3Fv%3D123"
        assertEquals(
            "https://www.facebook.com/watch/?v=123",
            unwrapShareUrl(wrapped)
        )
    }

    @Test
    fun `unwrapShareUrl unwraps l-facebook redirect link`() {
        val wrapped = "https://l.facebook.com/l.php?u=https%3A%2F%2Fwww.facebook.com%2Freel%2F42%2F"
        assertEquals("https://www.facebook.com/reel/42/", unwrapShareUrl(wrapped))
    }

    @Test
    fun `unwrapShareUrl leaves plain canonical urls untouched`() {
        val plain = "https://www.facebook.com/watch/?v=123"
        assertEquals(plain, unwrapShareUrl(plain))
    }

    @Test
    fun `unwrapLoginNext follows next param from Ali's screenshot case`() {
        // الحالة الحية من لقطة علي: صفحة تسجيل موبايل تحمل
        // `next` بالرابط الحقيقي.
        val loginUrl =
            "https://m.facebook.com/login/?next=https%3A%2F%2Fm.facebook.com%2Freel%2F1454916290118199%2F%3Frdid%3Dx%26share_url%3Dy"
        assertEquals(
            "https://m.facebook.com/reel/1454916290118199/?rdid=x&share_url=y",
            unwrapLoginNext(loginUrl)
        )
    }

    @Test
    fun `unwrapLoginNext leaves non-login urls untouched`() {
        val plain = "https://www.facebook.com/reel/42/"
        assertEquals(plain, unwrapLoginNext(plain))
    }

    @Test
    fun `unwrapLoginNext without next param leaves login url untouched`() {
        val login = "https://www.facebook.com/login.php"
        assertEquals(login, unwrapLoginNext(login))
    }

    @Test
    fun `preferDesktopFacebookHost converts m-facebook to www`() {
        assertEquals(
            "https://www.facebook.com/reel/42/?v=1",
            preferDesktopFacebookHost("https://m.facebook.com/reel/42/?v=1")
        )
        assertEquals(
            "https://www.facebook.com/watch/?v=1",
            preferDesktopFacebookHost("https://www.facebook.com/watch/?v=1")
        )
    }

    @Test
    fun `isShortLinkUrl covers fb-watch ig-me tt-site and share`() {
        assertTrue(isShortLinkUrl("https://fb.watch/abc123/"))
        assertTrue(isShortLinkUrl("https://ig.me/p/abc/"))
        assertTrue(isShortLinkUrl("https://tt.site/abc"))
        assertTrue(isShortLinkUrl("https://www.facebook.com/share/r/1Abc/"))
        assertFalse(isShortLinkUrl("https://www.facebook.com/watch/?v=123"))
        assertFalse(isShortLinkUrl("https://example.com/video.mp4"))
    }

    @Test
    fun `extractMediaUrlExpiryMs parses hex oe param`() {
        // 0x695A1234 = 1767510580 ثانية.
        val url = "https://scontent.xx.fbcdn.net/v/t42.1792-2/123.mp4?oe=695A1234&oh=abc"
        assertEquals(1767510580000L, extractMediaUrlExpiryMs(url))
        assertNull(extractMediaUrlExpiryMs("https://scontent.xx.fbcdn.net/v/123.mp4"))
        assertNull(extractMediaUrlExpiryMs("https://example.com/v.mp4?oe=nothex"))
    }

    @Test
    fun `extractFirstHttpUrl finds first url in share text`() {
        val text = "شاهد هذا الفيديو https://fb.watch/abc123/ رائع!"
        assertEquals("https://fb.watch/abc123/", extractFirstHttpUrl(text))
        assertNull(extractFirstHttpUrl("لا يوجد رابط هنا"))
    }

    // ---------------------------------------------------------------
    // خطوة 2 — طلب المتصفح الكامل
    // ---------------------------------------------------------------

    @Test
    fun `browserRequestHeaders carry desktop UA and sec-fetch headers`() {
        val headers = browserRequestHeaders()
        assertTrue(headers["User-Agent"]!!.contains("Chrome/138.0.0.0"))
        assertEquals("none", headers["sec-fetch-site"])
        assertEquals("navigate", headers["sec-fetch-mode"])
        assertEquals("?1", headers["sec-fetch-user"])
        assertTrue(headers["Accept"]!!.contains("text/html"))
        assertNull(headers["Cookie"])
    }

    @Test
    fun `browserRequestHeaders attach session cookies when given`() {
        val headers = browserRequestHeaders("c_user=123; xs=abc")
        assertEquals("c_user=123; xs=abc", headers["Cookie"])
    }

    // ---------------------------------------------------------------
    // خطوة 3 — بيان DASH والحالات الطرفية ومفاتيح التضمين
    // ---------------------------------------------------------------

    private fun dashHtml(): String {
        // بيان DASH كما يصل مضمّناً في HTML (مقتبس JSON).
        val manifest = "{\\\"video\\\":[" +
            "{\\\"codecs\\\":\\\"avc1.4d401e\\\",\\\"width\\\":640,\\\"height\\\":360,\\\"bandwidth\\\":800000,\\\"baseUrl\\\":\\\"https://scontent.xx.fbcdn.net/v/360.mp4?oe=695A1234\\\"}," +
            "{\\\"codecs\\\":\\\"avc1.4d401f\\\",\\\"width\\\":1280,\\\"height\\\":720,\\\"bandwidth\\\":2000000,\\\"baseUrl\\\":\\\"https://scontent.xx.fbcdn.net/v/720.mp4?oe=695A1234\\\"}," +
            "{\\\"codecs\\\":\\\"avc1.640028\\\",\\\"width\\\":1920,\\\"height\\\":1080,\\\"bandwidth\\\":4000000,\\\"baseUrl\\\":\\\"https://scontent.xx.fbcdn.net/v/1080.mp4?oe=695A1234\\\"}" +
            "],\\\"audio\\\":[" +
            "{\\\"codecs\\\":\\\"mp4a.40.2\\\",\\\"bandwidth\\\":128000,\\\"mimeType\\\":\\\"audio/mp4\\\",\\\"baseUrl\\\":\\\"https://scontent.xx.fbcdn.net/a/audio.mp4?oe=695A1234\\\"}" +
            "]}"
        return "<html><head><title>Test Video</title></head><body>" +
            "\"dash_manifest\":\"$manifest\"" +
            "</body></html>"
    }

    @Test
    fun `parseFacebookDashOptions returns ascending ladder with audio mux`() {
        val options = parseFacebookDashOptions(dashHtml())
        assertEquals(3, options.size)
        assertEquals(FacebookVideoQuality.P360, options[0].quality)
        assertEquals(FacebookVideoQuality.P720, options[1].quality)
        assertEquals(FacebookVideoQuality.P1080, options[2].quality)
        for (option in options) {
            assertTrue(option.needsAudioMux)
            assertEquals("https://scontent.xx.fbcdn.net/a/audio.mp4?oe=695A1234", option.audioUrl)
            assertEquals(1767510580000L, option.expiresAtMs)
        }
        assertEquals("https://scontent.xx.fbcdn.net/v/720.mp4?oe=695A1234", options[1].url)
    }

    @Test
    fun `parseFacebookDashOptions returns empty without manifest`() {
        assertTrue(parseFacebookDashOptions("<html><body>no video here</body></html>").isEmpty())
    }

    @Test
    fun `dashQualityRung maps heights to nearest standard rung`() {
        assertEquals(FacebookVideoQuality.P360, dashQualityRung(240))
        assertEquals(FacebookVideoQuality.P360, dashQualityRung(360))
        assertEquals(FacebookVideoQuality.P480, dashQualityRung(480))
        assertEquals(FacebookVideoQuality.P720, dashQualityRung(720))
        assertEquals(FacebookVideoQuality.P1080, dashQualityRung(1080))
        assertEquals(FacebookVideoQuality.P1080, dashQualityRung(2160))
    }

    @Test
    fun `extractFacebookVideoOptions prefers DASH over progressive`() {
        val html = dashHtml() +
            "\"browser_native_sd_url\":\"https://scontent.xx.fbcdn.net/v/sd.mp4?oe=695A1234\""
        val options = extractFacebookVideoOptions(html)
        assertEquals(3, options.size)
        assertEquals(FacebookVideoQuality.P360, options[0].quality)
    }

    @Test
    fun `extractFacebookVideoOptions falls back to embed keys`() {
        val html = "<html><head><title>Video</title></head><body>" +
            "\"hd_src\":\"https://scontent.xx.fbcdn.net/v/hd.mp4?oe=695A1234\"," +
            "\"sd_src\":\"https://scontent.xx.fbcdn.net/v/sd.mp4?oe=695A1234\"" +
            "</body></html>"
        val options = extractFacebookVideoOptions(html)
        assertEquals(2, options.size)
        assertEquals(FacebookVideoQuality.SD, options[0].quality)
        assertEquals(FacebookVideoQuality.HD, options[1].quality)
    }

    @Test
    fun `detectTerminalFacebookState classifies deleted and private pages`() {
        assertEquals(
            TerminalFacebookState.DELETED,
            detectTerminalFacebookState("<div>StoryAttachmentUnavailableStyleRenderer</div>")
        )
        assertEquals(
            TerminalFacebookState.DELETED,
            detectTerminalFacebookState("<p>This content isn't available right now</p>")
        )
        assertEquals(
            TerminalFacebookState.PRIVATE,
            detectTerminalFacebookState("{\"privacy\": true, \"id\": \"123\"}")
        )
        assertEquals(
            TerminalFacebookState.NONE,
            detectTerminalFacebookState("<html><head><title>Video</title></head></html>")
        )
    }

    @Test
    fun `facebookGateOutcome unwraps login-next to the real video`() {
        val loginUrl =
            "https://m.facebook.com/login/?next=https%3A%2F%2Fm.facebook.com%2Freel%2F1454916290118199%2F"
        val gate = facebookGateOutcome("Facebook", loginUrl)
        assertTrue(gate is FacebookGateOutcome.ResolveToDirect)
        assertEquals(
            "https://www.facebook.com/reel/1454916290118199/",
            (gate as FacebookGateOutcome.ResolveToDirect).url
        )
    }

    @Test
    fun `facebookGateOutcome still refuses bare login wall`() {
        val gate = facebookGateOutcome("Facebook", "https://www.facebook.com/login.php")
        assertTrue(gate is FacebookGateOutcome.Refuse)
    }

    @Test
    fun `selectDefaultQualityOption picks smallest DASH rung first`() {
        val options = parseFacebookDashOptions(dashHtml())
        assertEquals(FacebookVideoQuality.P360, selectDefaultQualityOption(options)?.quality)
    }

    // ---------------------------------------------------------------
    // خطوة 4 — سجل المستخرجات وإنستغرام وتيك توك
    // ---------------------------------------------------------------

    @Test
    fun `extractorSiteForPlatform maps the supported sites`() {
        assertEquals(ExtractorSite.FACEBOOK, extractorSiteForPlatform("Facebook"))
        assertEquals(ExtractorSite.INSTAGRAM, extractorSiteForPlatform("Instagram"))
        assertEquals(ExtractorSite.TIKTOK, extractorSiteForPlatform("TikTok"))
        assertEquals(ExtractorSite.YOUTUBE, extractorSiteForPlatform("YouTube"))
        assertNull(extractorSiteForPlatform("X"))
        assertNull(extractorSiteForPlatform(null))
    }

    @Test
    fun `hasRegisteredExtractor is true only for supported sites`() {
        assertTrue(hasRegisteredExtractor("Facebook"))
        assertTrue(hasRegisteredExtractor("Instagram"))
        assertTrue(hasRegisteredExtractor("TikTok"))
        assertTrue(hasRegisteredExtractor("YouTube"))
    }

    @Test
    fun `instagramShortcodeToId decodes base64 shortcode`() {
        // "B" وحده = 1؛ "BA" = 64.
        assertEquals(1L, instagramShortcodeToId("B"))
        assertEquals(64L, instagramShortcodeToId("BA"))
        assertNull(instagramShortcodeToId("not valid!"))
        assertNull(instagramShortcodeToId(""))
    }

    @Test
    fun `extractInstagramMediaOptions prefers video_url over display_url`() {
        val html = "<html><body>" +
            "\"video_url\":\"https://scontent.cdninstagram.com/v/123.mp4\"," +
            "\"display_url\":\"https://scontent.cdninstagram.com/p/123.jpg\"" +
            "</body></html>"
        val options = extractInstagramMediaOptions(html)
        assertEquals(1, options.size)
        assertEquals(FacebookVideoQuality.HD, options[0].quality)
        assertTrue(options[0].url.contains("123.mp4"))
    }

    @Test
    fun `extractInstagramMediaOptions falls back to display_url for photos`() {
        val html = "<html><body>" +
            "\"display_url\":\"https://scontent.cdninstagram.com/p/123.jpg\"" +
            "</body></html>"
        val options = extractInstagramMediaOptions(html)
        assertEquals(1, options.size)
        assertEquals(FacebookVideoQuality.SD, options[0].quality)
    }

    @Test
    fun `instagramPageOutcome refuses disallowed content`() {
        val html = "<html><body>\"content_ruling\":{\"is_allowed_for_public\":false}</body></html>"
        val outcome = instagramPageOutcome(html)
        assertTrue(outcome is InstagramPageOutcome.Failed)
        assertEquals(
            InstagramFailureKind.LOGIN_WALL_OR_PRIVATE,
            (outcome as InstagramPageOutcome.Failed).kind
        )
    }

    @Test
    fun `instagramPageOutcome resolves allowed media`() {
        val html = "<html><head><title>Post</title></head><body>" +
            "\"content_ruling\":{\"is_allowed_for_public\":true}," +
            "\"video_url\":\"https://scontent.cdninstagram.com/v/123.mp4\"" +
            "</body></html>"
        val outcome = instagramPageOutcome(html)
        assertTrue(outcome is InstagramPageOutcome.Resolved)
    }

    @Test
    fun `extractTikTokVideoOptions prefers playAddr over downloadAddr`() {
        val html = "<html><body>" +
            "\"playAddr\":\"https://v16-webapp-prime.tiktok.com/video/tos/123/play.mp4\"," +
            "\"downloadAddr\":\"https://v16-webapp-prime.tiktok.com/video/tos/123/dl.mp4\"" +
            "</body></html>"
        val options = extractTikTokVideoOptions(html)
        assertEquals(1, options.size)
        assertEquals(FacebookVideoQuality.HD, options[0].quality)
        assertTrue(options[0].url.contains("play.mp4"))
    }

    @Test
    fun `extractTikTokVideoOptions falls back to downloadAddr`() {
        val html = "<html><body>" +
            "\"downloadAddr\":\"https://v16-webapp-prime.tiktok.com/video/tos/123/dl.mp4\"" +
            "</body></html>"
        val options = extractTikTokVideoOptions(html)
        assertEquals(1, options.size)
        assertEquals(FacebookVideoQuality.SD, options[0].quality)
    }

    @Test
    fun `tikTokPageOutcome fails cleanly without video keys`() {
        val outcome = tikTokPageOutcome("<html><head><title>Video</title></head><body></body></html>")
        assertTrue(outcome is TikTokPageOutcome.Failed)
        assertEquals(
            TikTokFailureKind.PAGE_STRUCTURE_CHANGED,
            (outcome as TikTokPageOutcome.Failed).kind
        )
    }

    // ---------------------------------------------------------------
    // خطوتا 5 و6 — تكافؤ درجات الاستئناف
    // ---------------------------------------------------------------

    @Test
    fun `resumeQualityEquivalent maps DASH rungs to progressive qualities`() {
        assertTrue(resumeQualityEquivalent(FacebookVideoQuality.P720, FacebookVideoQuality.HD))
        assertTrue(resumeQualityEquivalent(FacebookVideoQuality.HD, FacebookVideoQuality.P720))
        assertTrue(resumeQualityEquivalent(FacebookVideoQuality.P360, FacebookVideoQuality.SD))
        assertTrue(resumeQualityEquivalent(FacebookVideoQuality.SD, FacebookVideoQuality.P360))
        assertFalse(resumeQualityEquivalent(FacebookVideoQuality.P1080, FacebookVideoQuality.HD))
        assertFalse(resumeQualityEquivalent(FacebookVideoQuality.P480, FacebookVideoQuality.SD))
    }

    @Test
    fun `selectResumeOption treats P720 as same file as HD`() {
        // `hdEfg` الموثَّق في DownloadResume1023Test: JSON
        // `{"vencode_tag":"...720p","xpv_asset_id":1817208419264415,...}`
        // بترميز base64url — الرابطان يحملان المعرّف نفسه
        // فيُعتبران الملف نفسه رغم اختلاف تسمية الدرجة.
        val hdEfg =
            "eyJ2ZW5jb2RlX3RhZyI6Inh2cF9wcm9ncmVzc2l2ZS5GQUNFQk9PSy4uQzMuNzIwLnByb2dyZXNzaXZlX2gyNjQtYmFzaWMtZ2VuMl83MjBwIiwieHB2X2Fzc2V0X2lkIjoxODE3MjA4NDE5MjY0NDE1LCJhc3NldF9hZ2VfZGF5cyI6MTE1LCJ2aV91c2VjYXNlX2lkIjoxMDA5OSwiZHVyYXRpb25fcyI6OTAsInVybGdlbl9zb3VyY2UiOiJ3d3cifQ"
        val options = listOf(
            ResolvedMediaOption(
                FacebookVideoQuality.P720,
                "https://video-sea5-1.xx.fbcdn.net/o1/v/t2/f2/m367/AQOYm3fx.mp4?_nc_cat=102&efg=$hdEfg&ccb=17-1"
            )
        )
        val original =
            "https://video-sea5-1.xx.fbcdn.net/o1/v/t2/f2/m367/AQOYm3fx.mp4?_nc_cat=102&efg=$hdEfg&ccb=17-1"
        val choice = selectResumeOption(options, original, MediaType.VIDEO)
        assertTrue(choice is ResumeChoice.SameFile)
    }

    // ---------------------------------------------------------------
    // خطوة 8 — كشف التوقف
    // ---------------------------------------------------------------

    @Test
    fun `isDownloadStalled detects a full window without bytes`() {
        assertTrue(isDownloadStalled(nowMs = 120_000L, lastCheckMs = 0L, bytesSinceCheck = 0L))
        assertTrue(isDownloadStalled(nowMs = 120_000L, lastCheckMs = 0L, bytesSinceCheck = 512L))
        assertFalse(isDownloadStalled(nowMs = 120_000L, lastCheckMs = 0L, bytesSinceCheck = 2048L))
        assertFalse(isDownloadStalled(nowMs = 30_000L, lastCheckMs = 0L, bytesSinceCheck = 0L))
    }

    // ---------------------------------------------------------------
    // خطوة 9 — كشف روابط المتصفح الداخلي
    // ---------------------------------------------------------------

    @Test
    fun `isDownloadableVideoLink accepts canonical videos only`() {
        assertTrue(isDownloadableVideoLink("https://www.facebook.com/watch/?v=123"))
        assertTrue(isDownloadableVideoLink("https://www.facebook.com/reel/42/"))
        assertTrue(isDownloadableVideoLink("https://www.instagram.com/p/AbCdEfG123/"))
        assertTrue(isDownloadableVideoLink("https://www.tiktok.com/@user/video/1234567890123456789"))
        assertFalse(isDownloadableVideoLink("https://www.facebook.com/somepage/"))
        // الجولة 13 (تدقيق P1): كل المنصات المسجّلة لا
        // ثلاثاً فقط — يوتيوب القانوني قابل للتنزيل.
        assertTrue(
            isDownloadableVideoLink(
                "https://www.youtube.com/watch?v=dQw4w9WgXcQ"
            )
        )
        assertFalse(isDownloadableVideoLink("https://example.com/video.mp4"))
    }
}

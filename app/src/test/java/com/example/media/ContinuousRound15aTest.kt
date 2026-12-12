package com.example.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * الجولة 15 حزمة A (باقي P2 منصات): تثبيت أول تطابق
 * بمعرّف المنشور/الفيديو (إنستغرام/تيك توك/LinkedIn/
 * Reddit)، مؤلف Pinterest من كائن الـpin، Archive.org
 * ألبوم/حلقات بلا طيّ صامت، Drive بلا تجاوز فحص
 * فيروسات، Vimeo hash غير المدرج وجودة HLS حقيقية،
 * Dailymotion درجات حقيقية وحجب جغرافي. دروز نقية.
 */
class ContinuousRound15aTest {

    // --- إنستغرام: تثبيت بالـshortcode ---

    @Test
    fun `instagram shortcode parsed from post and reel urls`() {
        assertEquals(
            "Cabc123XYZ_",
            instagramShortcodeFromUrl(
                "https://www.instagram.com/p/Cabc123XYZ_/"
            )
        )
        assertEquals(
            "Cxyz987",
            instagramShortcodeFromUrl(
                "https://www.instagram.com/user.name/reel/Cxyz987/"
            )
        )
        assertNull(
            instagramShortcodeFromUrl("https://www.instagram.com/user.name/")
        )
    }

    @Test
    fun `instagram suggested post video does not replace wanted`() {
        // مقترح أولاً في الصفحة، والمطلوب بعده بعلامته.
        val html = """
            {"shortcode":"Suggested1","video_url":"https://cdn.example/suggested.mp4"}
            {"shortcode":"WantedPost1","video_url":"https://cdn.example/wanted.mp4"}
        """.trimIndent()
        val options = extractInstagramMediaOptions(html, "WantedPost1")
        assertEquals(1, options.size)
        assertTrue(options[0].url.contains("wanted.mp4"))
    }

    @Test
    fun `instagram only suggested media fails honestly`() {
        val html = """
            <html><head><title>Post</title></head><body>
            {"shortcode":"Suggested1","video_url":"https://cdn.example/suggested.mp4"}
            </body></html>
        """.trimIndent()
        val outcome = instagramPageOutcome(html, "WantedPost1")
        assertTrue(outcome is InstagramPageOutcome.Failed)
        assertEquals(
            InstagramFailureKind.NO_MEDIA_FOUND,
            (outcome as InstagramPageOutcome.Failed).kind
        )
    }

    @Test
    fun `instagram login wall 200 classified as private`() {
        val html = """
            <html><head><title>Login • Instagram</title></head>
            <body>{"is_private":true}</body></html>
        """.trimIndent()
        val outcome = instagramPageOutcome(html, "WantedPost1")
        assertEquals(
            InstagramFailureKind.LOGIN_WALL_OR_PRIVATE,
            (outcome as InstagramPageOutcome.Failed).kind
        )
    }

    // --- تيك توك: تثبيت بمعرّف الفيديو ---

    @Test
    fun `tiktok video id parsed from url`() {
        assertEquals(
            "7300000000000000001",
            tikTokVideoIdFromUrl(
                "https://www.tiktok.com/@user/video/7300000000000000001"
            )
        )
        assertNull(tikTokVideoIdFromUrl("https://vm.tiktok.com/ZMabc/"))
    }

    @Test
    fun `tiktok suggested playAddr does not replace wanted`() {
        val html = """
            {"ItemModule":{"7300000000000000002":{"id":"7300000000000000002",
              "video":{"playAddr":"https://cdn.example/suggested.mp4"}}}}
            {"itemStruct":{"id":"7300000000000000001",
              "video":{"playAddr":"https://cdn.example/wanted.mp4"}}}
        """.trimIndent()
        val options = extractTikTokVideoOptions(
            html, "7300000000000000001"
        )
        assertEquals(1, options.size)
        assertTrue(options[0].url.contains("wanted.mp4"))
    }

    @Test
    fun `tiktok only suggested video and private item fail honestly`() {
        val suggestedOnly = """
            <html><head><title>Video</title></head><body>
            {"itemStruct":{"id":"7300000000000000002",
              "video":{"playAddr":"https://cdn.example/suggested.mp4"}}}
            </body></html>
        """.trimIndent()
        assertEquals(
            TikTokFailureKind.NO_VIDEO_FOUND,
            (tikTokPageOutcome(
                suggestedOnly, "7300000000000000001"
            ) as TikTokPageOutcome.Failed).kind
        )
        val privateItem = """
            <html><head><title>Video</title></head><body>
            {"itemStruct":{"id":"7300000000000000001","privateItem":true}}
            </body></html>
        """.trimIndent()
        assertEquals(
            TikTokFailureKind.LOGIN_WALL_OR_PRIVATE,
            (tikTokPageOutcome(
                privateItem, "7300000000000000001"
            ) as TikTokPageOutcome.Failed).kind
        )
    }

    // --- LinkedIn: تثبيت بمعرّف النشاط ---

    @Test
    fun `linkedin activity id parsed from both url shapes`() {
        assertEquals(
            "7130000000000000001",
            linkedInActivityIdFromUrl(
                "https://www.linkedin.com/posts/user_slug-activity-" +
                    "7130000000000000001-abcd"
            )
        )
        assertEquals(
            "7130000000000000001",
            linkedInActivityIdFromUrl(
                "https://www.linkedin.com/feed/update/" +
                    "urn%3Ali%3Aactivity%3A7130000000000000001"
            )
        )
    }

    @Test
    fun `linkedin comment video does not replace wanted post`() {
        val html = """
            <html><head>
            <meta property="og:title" content="Ahmad on LinkedIn: محاضرة">
            </head><body>
            <div data-urn="urn:li:activity:7130000000000000002"></div>
            <video data-sources="[{&quot;src&quot;:&quot;https://dms.licdn.com/vid/mp4-720p-30fp/comment/0/1&quot;,&quot;type&quot;:&quot;video/mp4&quot;}]"></video>
            <div data-urn="urn:li:activity:7130000000000000001"></div>
            <video data-sources="[{&quot;src&quot;:&quot;https://dms.licdn.com/vid/mp4-720p-30fp/wanted/0/1&quot;,&quot;type&quot;:&quot;video/mp4&quot;}]"></video>
            </body></html>
        """.trimIndent()
        val outcome = parseLinkedInPage(html, "7130000000000000001")
            as PlatformMediaOutcome.Resolved
        assertEquals(1, outcome.options.size)
        assertTrue(outcome.options[0].url.contains("wanted"))
    }

    @Test
    fun `linkedin authwall 200 classified as login wall`() {
        val html = "<html><body><div class=\"authwall\">" +
            "Sign in to LinkedIn</div></body></html>"
        val outcome = parseLinkedInPage(html, "7130000000000000001")
        assertEquals(
            PlatformFailureKind.LOGIN_WALL_OR_PRIVATE,
            (outcome as PlatformMediaOutcome.Failed).kind
        )
    }

    // --- Reddit: تثبيت معرّف الفيديو ---

    @Test
    fun `reddit video id pinned by post context and player`() {
        val html = """
            <a href="https://www.reddit.com/r/x/comments/other99/title/">x</a>
            <img src="https://v.redd.it/related111/HLSPlaylist.m3u8">
            <shreddit-post id="t3_wanted123">
            <shreddit-player src="https://v.redd.it/wantedvid/HLSPlaylist.m3u8">
        """.trimIndent()
        assertEquals(
            "wantedvid", extractRedditVideoId(html, "wanted123")
        )
        assertEquals(
            "wanted123",
            redditPostIdFromUrl("https://redd.it/wanted123")
        )
        assertEquals(
            "wanted123",
            redditPostIdFromUrl(
                "https://www.reddit.com/r/videos/comments/wanted123/t/"
            )
        )
    }

    @Test
    fun `reddit multiple unlinked videos refused not guessed`() {
        val html = """
            <img src="https://v.redd.it/first1111/HLSPlaylist.m3u8">
            <img src="https://v.redd.it/second222/HLSPlaylist.m3u8">
        """.trimIndent()
        assertNull(extractRedditVideoId(html, "wanted123"))
        // معرّف وحيد يبقى يعمل كما كان.
        assertEquals(
            "onlyone11",
            extractRedditVideoId(
                "https://v.redd.it/onlyone11/HLSPlaylist.m3u8",
                "wanted123"
            )
        )
    }

    // --- Pinterest: المؤلف من كائن الـpin ---

    @Test
    fun `pinterest author from pinner object not first full name`() {
        val html = """
            {"full_name":"Suggested Owner","id":"111"}
            {"pin":{"pinner":{"full_name":"Pin Owner","username":"owner"},
             "videos":{"video_list":{"V_720P":
               {"url":"https://v1.pinimg.com/videos/mc/720p/a/b/c/pin.mp4"}}}}}
            {"full_name":"Later Suggested"}
        """.trimIndent()
        val outcome = pinterestPageOutcome(html)
            as PlatformMediaOutcome.Resolved
        assertEquals("Pin Owner", outcome.author)
    }

    // --- Archive.org: ألبوم/حلقات ---

    @Test
    fun `archive album tracks are distinct labelled options`() {
        val outcome = parseArchiveOrgMetadata(
            "album1",
            """
            {"metadata":{"title":"ألبوم","creator":"الشيخ"},
             "files":[
              {"name":"01-intro.flac","size":"30000000","track":"1","title":"المقدمة"},
              {"name":"01-intro.mp3","size":"5000000","track":"1","title":"المقدمة"},
              {"name":"02-lesson.flac","size":"40000000","track":"2","title":"الدرس"},
              {"name":"02-lesson.mp3","size":"6000000","track":"2","title":"الدرس"},
              {"name":"03-outro.mp3","size":"4000000","track":"3","title":"الخاتمة"}
             ]}
            """.trimIndent()
        ) as PlatformMediaOutcome.Resolved
        // ثلاث مقاطع مميزة لا خيار صوت واحد مطوي.
        assertEquals(3, outcome.options.size)
        assertEquals(
            listOf("المقدمة", "الدرس", "الخاتمة"),
            outcome.options.map { it.label }
        )
        // مشتق mp3 العملي لا flac الضخم.
        assertTrue(outcome.options.all { it.url.endsWith(".mp3") })
        assertTrue(
            outcome.options.all {
                it.quality == FacebookVideoQuality.AUDIO_ONLY
            }
        )
    }

    @Test
    fun `archive episodes and requested file and restricted item`() {
        val json = """
            {"metadata":{"title":"سلسلة"},
             "files":[
              {"name":"ep1.mp4","size":"100","height":"720","track":"1"},
              {"name":"ep2.mp4","size":"200","height":"720","track":"2"}
             ]}
        """.trimIndent()
        val episodes = parseArchiveOrgMetadata("series1", json)
            as PlatformMediaOutcome.Resolved
        assertEquals(2, episodes.options.size)
        assertEquals(listOf("ep1", "ep2"), episodes.options.map { it.label })

        val single = parseArchiveOrgMetadata("series1", json, "ep2.mp4")
            as PlatformMediaOutcome.Resolved
        assertEquals(1, single.options.size)
        assertTrue(single.options[0].url.endsWith("/ep2.mp4"))
        assertEquals(
            "ep2.mp4",
            archiveOrgRequestedFile(
                "https://archive.org/download/series1/ep2.mp4"
            )
        )

        val restricted = parseArchiveOrgMetadata(
            "locked1",
            """{"metadata":{"access-restricted-item":"true"},
                "files":[{"name":"a.mp3","size":"1"}]}"""
        )
        assertEquals(
            PlatformFailureKind.LOGIN_WALL_OR_PRIVATE,
            (restricted as PlatformMediaOutcome.Failed).kind
        )
    }

    // --- Google Drive: لا تجاوز فحص الفيروسات ---

    @Test
    fun `drive download url carries no confirm bypass`() {
        val url = googleDriveDownloadUrl("1AbC_dEfGhIjKlMnOpQrStUv")
        assertFalse(url.contains("confirm"))
        assertTrue(url.contains("export=download"))
    }

    @Test
    fun `drive virus scan page classified honestly`() {
        val id = "1AbC_dEfGhIjKlMnOpQrStUv"
        val scanPage = "<html><body>Google Drive can't scan " +
            "this file for viruses. <a id=\"uc-download-link\">" +
            "Download anyway</a></body></html>"
        assertTrue(isDriveVirusScanPage(scanPage))
        val outcome = parseGoogleDriveProbe(
            id, 200, "text/html; charset=utf-8", null, null, scanPage
        )
        assertEquals(
            PlatformFailureKind.VIRUS_SCAN_CONFIRMATION,
            (outcome as PlatformMediaOutcome.Failed).kind
        )
        assertTrue(
            platformFailureMessage(
                "Google Drive",
                PlatformFailureKind.VIRUS_SCAN_CONFIRMATION
            ).contains("الفيروسات")
        )
        // صفحة HTML عادية تبقى جدار دخول كما كانت.
        val wall = parseGoogleDriveProbe(
            id, 200, "text/html", null, null, "<html>Sign in</html>"
        )
        assertEquals(
            PlatformFailureKind.LOGIN_WALL_OR_PRIVATE,
            (wall as PlatformMediaOutcome.Failed).kind
        )
    }

    // --- Vimeo: hash وجودة HLS حقيقية ---

    @Test
    fun `vimeo unlisted hash preserved from path and query`() {
        assertEquals(
            "123456789" to "a1b2c3d4e5",
            extractVimeoVideoRef("https://vimeo.com/123456789/a1b2c3d4e5")
        )
        assertEquals(
            "123456789" to "a1b2c3d4e5",
            extractVimeoVideoRef(
                "https://player.vimeo.com/video/123456789?h=a1b2c3d4e5"
            )
        )
        assertEquals(
            "76979871" to null,
            extractVimeoVideoRef("https://vimeo.com/76979871")
        )
    }

    @Test
    fun `vimeo hls quality from streams not claimed hd`() {
        // شكل config الحي 2026-12-13: progressive فارغ،
        // streams بارتفاعات حقيقية، cdns متعددة.
        val json = """
            {"video":{"height":720},
             "request":{"files":{"progressive":[],"hls":{
               "default_cdn":"fastly_skyfire",
               "streams":[{"quality":"240p"},{"quality":"720p"},
                          {"quality":"540p"}],
               "cdns":{
                 "akfire":{"url":"https://vod.example/master.m3u8"},
                 "fastly_skyfire":{"url":"https://skyfire.example/master.m3u8"}
               }}}}}
        """.trimIndent()
        val options = vimeoConfigOptions(json)
        assertEquals(1, options.size)
        assertEquals(FacebookVideoQuality.P720, options[0].quality)
        assertTrue(options[0].url.contains("skyfire.example"))
    }

    @Test
    fun `vimeo hls without heights is unknown and 403 classified`() {
        val json = """
            {"request":{"files":{"progressive":[],"hls":{
               "cdns":{"a":{"url":"https://vod.example/master.m3u8"}}}}}}
        """.trimIndent()
        val options = vimeoConfigOptions(json)
        assertEquals(FacebookVideoQuality.UNKNOWN, options[0].quality)

        assertEquals(
            PlatformFailureKind.PLATFORM_BLOCKED,
            vimeoFailureKind(oembedCode = 200, configCode = 403)
        )
        assertEquals(
            PlatformFailureKind.LOGIN_WALL_OR_PRIVATE,
            vimeoFailureKind(oembedCode = 403, configCode = 403)
        )
        assertEquals(
            PlatformFailureKind.NO_VIDEO_FOUND,
            vimeoFailureKind(oembedCode = 404, configCode = 403)
        )
    }

    // --- Dailymotion: درجات حقيقية وحجب جغرافي ---

    @Test
    fun `dailymotion auto hls quality from stream formats`() {
        // شكل metadata الحي 2026-12-13.
        val json = """
            {"title":"T","owner":{"screenname":"chan"},
             "private":false,"protected_delivery":false,
             "stream_formats":{"380":"fMP4","480":"fMP4",
                               "720":"fMP4","1080":"fMP4"},
             "qualities":{"auto":[{"type":"application/x-mpegURL",
               "url":"https://cdn.example/manifest.m3u8?sec=x"}]}}
        """.trimIndent()
        val outcome = dailymotionMetadataOutcome(json)
            as PlatformMediaOutcome.Resolved
        assertEquals(1, outcome.options.size)
        assertEquals(
            FacebookVideoQuality.P1080, outcome.options[0].quality
        )
    }

    @Test
    fun `dailymotion numeric qualities all offered`() {
        val json = """
            {"title":"T","qualities":{
              "240":[{"type":"video/mp4","url":"https://cdn.example/240.mp4"}],
              "720":[{"type":"video/mp4","url":"https://cdn.example/720.mp4"}],
              "auto":[{"type":"application/x-mpegURL",
                       "url":"https://cdn.example/manifest.m3u8"}]}}
        """.trimIndent()
        val outcome = dailymotionMetadataOutcome(json)
            as PlatformMediaOutcome.Resolved
        assertEquals(2, outcome.options.size)
        assertEquals(
            FacebookVideoQuality.P720, outcome.options.last().quality
        )
    }

    @Test
    fun `dailymotion geo block and unknown quality honest`() {
        val geo = dailymotionMetadataOutcome(
            """{"error":{"title":"Not available",
               "message":"This video is not available in your country"}}"""
        )
        assertEquals(
            PlatformFailureKind.GEO_BLOCKED,
            (geo as PlatformMediaOutcome.Failed).kind
        )
        assertTrue(
            platformFailureMessage(
                "Dailymotion", PlatformFailureKind.GEO_BLOCKED
            ).contains("محجوب جغرافياً")
        )
        val unknown = dailymotionMetadataOutcome(
            """{"title":"T","qualities":{"auto":[
               {"type":"application/x-mpegURL",
                "url":"https://cdn.example/manifest.m3u8"}]}}"""
        ) as PlatformMediaOutcome.Resolved
        assertEquals(
            FacebookVideoQuality.UNKNOWN, unknown.options[0].quality
        )
    }

    @Test
    fun `option label shows album track name before quality and size`() {
        val track = ResolvedMediaOption(
            FacebookVideoQuality.AUDIO_ONLY, "https://x/02.mp3",
            label = "الحلقة الثانية"
        )
        assertEquals(
            "الحلقة الثانية • صوت فقط (M4A) • 3 MB",
            resolvedOptionLabel(track, "3 MB")
        )
        val plain = ResolvedMediaOption(
            FacebookVideoQuality.P720, "https://x/v.mp4"
        )
        assertEquals("720p • 10 MB", resolvedOptionLabel(plain, "10 MB"))
    }
}

package com.example.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * دعم جميع المنصات العامة (أمر علي 2026-12-12): يوتيوب
 * وإكس وتيليغرام وريديت وفيميو وديلي موشن وساوند كلاود
 * وبنترست وسناب شات وثريدز — تصنيف وتحليل خالص بلا شبكة.
 * الأدلة الحية في تقرير youtube-download.md.
 */
class AllPlatformsDownloadTest {

    @Test
    fun `youtube video id from watch shorts youtu-be live embed`() {
        assertEquals(
            "nFIJYshYQNE",
            extractYouTubeVideoId("https://youtube.com/shorts/nFIJYshYQNE")
        )
        assertEquals(
            "nFIJYshYQNE",
            extractYouTubeVideoId("https://www.youtube.com/watch?v=nFIJYshYQNE&si=abc")
        )
        assertEquals(
            "nFIJYshYQNE",
            extractYouTubeVideoId("https://youtu.be/nFIJYshYQNE?si=abc")
        )
        assertEquals(
            "nFIJYshYQNE",
            extractYouTubeVideoId("https://www.youtube.com/live/nFIJYshYQNE")
        )
        assertEquals(
            "nFIJYshYQNE",
            extractYouTubeVideoId("https://www.youtube-nocookie.com/embed/nFIJYshYQNE")
        )
        assertNull(extractYouTubeVideoId("https://www.youtube.com/@channel"))
        assertNull(extractYouTubeVideoId("https://www.youtube.com/watch?v=1"))
        assertNull(extractYouTubeVideoId("https://notyoutube.com/watch?v=nFIJYshYQNE"))
    }

    @Test
    fun `youtube player outcome builds ladder with mux and audio only`() {
        val json = """
        {"playabilityStatus":{"status":"OK"},
         "videoDetails":{"title":"عنوان","author":"قناة","thumbnail":{"thumbnails":[{"url":"https://i.ytimg.com/vi/x/hq.jpg"}]}},
         "streamingData":{"expiresInSeconds":21540,"adaptiveFormats":[
           {"itag":136,"mimeType":"video/mp4; codecs=\"avc1.4D401F\"","width":720,"height":1280,"contentLength":"3776772","url":"https://rr.googlevideo.com/v720"},
           {"itag":247,"mimeType":"video/webm; codecs=\"vp09\"","width":720,"height":1280,"contentLength":"2789900","url":"https://rr.googlevideo.com/v720webm"},
           {"itag":134,"mimeType":"video/mp4; codecs=\"avc1.4D401E\"","width":360,"height":640,"contentLength":"659409","url":"https://rr.googlevideo.com/v360"},
           {"itag":140,"mimeType":"audio/mp4; codecs=\"mp4a.40.2\"","bitrate":130000,"contentLength":"246201","url":"https://rr.googlevideo.com/a140"},
           {"itag":251,"mimeType":"audio/webm; codecs=\"opus\"","bitrate":140000,"contentLength":"230339","url":"https://rr.googlevideo.com/a251"}
         ]}}
        """.trimIndent()
        val outcome = youTubePlayerOutcome(json)
        assertTrue(outcome is PlatformMediaOutcome.Resolved)
        outcome as PlatformMediaOutcome.Resolved
        assertEquals("عنوان", outcome.title)
        assertEquals("قناة", outcome.author)
        assertEquals("https://i.ytimg.com/vi/x/hq.jpg", outcome.thumbnailUrl)
        assertEquals(
            listOf(
                FacebookVideoQuality.P360,
                FacebookVideoQuality.P720,
                FacebookVideoQuality.AUDIO_ONLY
            ),
            outcome.options.map { it.quality }
        )
        val p720 = outcome.options.first { it.quality == FacebookVideoQuality.P720 }
        assertTrue(p720.needsAudioMux)
        assertEquals("https://rr.googlevideo.com/a140", p720.audioUrl)
        assertEquals(3776772L + 246201L, p720.sizeBytes)
        assertTrue(p720.expiresAtMs > System.currentTimeMillis())
    }

    @Test
    fun `youtube playability failures are classified honestly`() {
        fun kind(json: String): PlatformFailureKind =
            (youTubePlayerOutcome(json) as PlatformMediaOutcome.Failed).kind
        assertEquals(
            PlatformFailureKind.PLATFORM_BLOCKED,
            kind("""{"playabilityStatus":{"status":"LOGIN_REQUIRED","reason":"Sign in to confirm you're not a bot"}}""")
        )
        assertEquals(
            PlatformFailureKind.LOGIN_WALL_OR_PRIVATE,
            kind("""{"playabilityStatus":{"status":"LOGIN_REQUIRED","reason":"This video is private"}}""")
        )
        assertEquals(
            PlatformFailureKind.AGE_RESTRICTED,
            kind("""{"playabilityStatus":{"status":"LOGIN_REQUIRED","reason":"Sign in to confirm your age"}}""")
        )
        assertEquals(
            PlatformFailureKind.NO_VIDEO_FOUND,
            kind("""{"playabilityStatus":{"status":"ERROR","reason":"Video unavailable"}}""")
        )
    }

    @Test
    fun `new platforms are detected and registered`() {
        assertEquals("Telegram", detectExternalPlatform("https://t.me/channel/123"))
        assertEquals("Reddit", detectExternalPlatform("https://www.reddit.com/r/x/comments/abc/t/"))
        assertEquals("Vimeo", detectExternalPlatform("https://vimeo.com/76979871"))
        assertEquals("Dailymotion", detectExternalPlatform("https://www.dailymotion.com/video/x7abc"))
        assertEquals("SoundCloud", detectExternalPlatform("https://soundcloud.com/artist/track"))
        assertEquals("Pinterest", detectExternalPlatform("https://www.pinterest.com/pin/123/"))
        assertEquals("Snapchat", detectExternalPlatform("https://www.snapchat.com/@u/spotlight/abc"))
        assertEquals("Threads", detectExternalPlatform("https://www.threads.com/@nasa/post/DfVbdbGAhkX"))
        assertEquals("YouTube", detectExternalPlatform("https://youtube.com/shorts/nFIJYshYQNE"))
        for (platform in listOf(
            "YouTube", "X / Twitter", "Telegram", "Reddit", "Vimeo",
            "Dailymotion", "SoundCloud", "Pinterest", "Snapchat", "Threads"
        )) {
            assertTrue(platform, hasRegisteredExtractor(platform))
        }
        // الجولة 20 (حزمة B): Bluesky المنصة 24،
        // والجولة 21 (حزمة B): Mastodon المنصة 25.
        assertEquals(41, ExtractorSite.values().size) // الجولة 27ب: VK Video وVocaroo وiFunny
    }

    @Test
    fun `canonical video urls for new platforms`() {
        assertTrue(isCanonicalVideoUrl("YouTube", "https://youtube.com/shorts/nFIJYshYQNE"))
        assertFalse(isCanonicalVideoUrl("YouTube", "https://www.youtube.com/@channel"))
        assertTrue(isCanonicalVideoUrl("Telegram", "https://t.me/channel/123"))
        assertFalse(isCanonicalVideoUrl("Telegram", "https://t.me/channel"))
        assertTrue(isCanonicalVideoUrl("Threads", "https://www.threads.com/@nasa/post/DfVbdbGAhkX"))
        assertTrue(isCanonicalVideoUrl("Vimeo", "https://vimeo.com/76979871"))
        assertTrue(isCanonicalVideoUrl("Dailymotion", "https://www.dailymotion.com/video/x7abc"))
        assertTrue(isCanonicalVideoUrl("Pinterest", "https://www.pinterest.com/pin/123456/"))
    }

    @Test
    fun `twitter syndication token and outcome`() {
        assertEquals(
            "1830904354494095597",
            extractTweetId("https://x.com/HenshawKate/status/1830904354494095597")
        )
        assertTrue(twitterSyndicationToken("1830904354494095597").isNotBlank())
        val json = """
        {"text":"نص التغريدة","user":{"name":"Kate","screen_name":"HenshawKate"},
         "mediaDetails":[{"media_url_https":"https://pbs.twimg.com/thumb.jpg",
           "video_info":{"variants":[
             {"content_type":"application/x-mpegURL","url":"https://video.twimg.com/x.m3u8"},
             {"content_type":"video/mp4","bitrate":632000,"url":"https://video.twimg.com/ext_tw_video/1/pu/vid/avc1/320x564/a.mp4"},
             {"content_type":"video/mp4","bitrate":950000,"url":"https://video.twimg.com/ext_tw_video/1/pu/vid/avc1/480x848/b.mp4"}
           ]}}]}
        """.trimIndent()
        val outcome = twitterSyndicationOutcome(json)
        assertTrue(outcome is PlatformMediaOutcome.Resolved)
        outcome as PlatformMediaOutcome.Resolved
        assertEquals("Kate", outcome.author)
        assertEquals(2, outcome.options.size)
        assertEquals(FacebookVideoQuality.P480, outcome.options.last().quality)
    }

    @Test
    fun `threads options anchor to post code not replies`() {
        val html = """{"video_versions":[{"type":101,"url":"https://scontent.cdninstagram.com/main.mp4?oe=1","width":720,"height":1280}],"code":"DfVbdbGAhkX","video_versions":[{"type":101,"url":"https://scontent.cdninstagram.com/reply.mp4","width":720,"height":1280}],"code":"ReplyCode1"}"""
        val options = extractThreadsVideoOptions(html, "DfVbdbGAhkX")
        assertEquals(1, options.size)
        assertTrue(options[0].url.contains("main.mp4"))
        assertEquals(FacebookVideoQuality.P720, options[0].quality)
    }

    @Test
    fun `snapchat og video outcome`() {
        val html = """
        <html><head>
        <meta property="og:video" content="https://cf-st.sc-cdn.net/d/abc?mo=1"/>
        <meta property="og:video:width" content="540"/>
        <meta property="og:video:height" content="960"/>
        <meta property="og:title" content="916 likes | NOT HAPPENING! | JusLikeDeb (@juslikedeb) | Posted Dec 6 | Spotlight"/>
        <meta property="og:description" content="NOT HAPPENING!"/>
        <meta property="og:image" content="https://cf-st.sc-cdn.net/preview.jpeg"/>
        </head></html>
        """.trimIndent()
        val outcome = snapchatPageOutcome(html)
        assertTrue(outcome is PlatformMediaOutcome.Resolved)
        outcome as PlatformMediaOutcome.Resolved
        assertEquals("JusLikeDeb", outcome.author)
        assertEquals(FacebookVideoQuality.P480, outcome.options[0].quality)
    }

    @Test
    fun `platform download title joins author and title`() {
        assertEquals("قناة - عنوان", platformDownloadTitle("قناة", "عنوان"))
        assertEquals("عنوان", platformDownloadTitle(null, "عنوان"))
        assertEquals("قناة", platformDownloadTitle("قناة", " "))
        assertNull(platformDownloadTitle(null, null))
    }

    @Test
    fun `failure messages name the platform honestly`() {
        assertTrue(
            platformFailureMessage("YouTube", PlatformFailureKind.AGE_RESTRICTED)
                .contains("YouTube")
        )
        assertTrue(platformFailureShowsRecheck(PlatformFailureKind.PLATFORM_BLOCKED))
        assertFalse(platformFailureShowsRecheck(PlatformFailureKind.AGE_RESTRICTED))
    }

    @Test
    fun `vimeo id and config options`() {
        assertEquals("76979871", extractVimeoVideoId("https://vimeo.com/76979871"))
        assertNull(extractVimeoVideoId("https://vimeo.com/channels/staffpicks"))
        val json = """{"request":{"files":{"progressive":[
            {"url":"https://vod.vimeocdn.com/a.mp4","height":360},
            {"url":"https://vod.vimeocdn.com/b.mp4","height":720}]}}}"""
        val options = vimeoConfigOptions(json)
        assertEquals(2, options.size)
        assertEquals(FacebookVideoQuality.P720, options.last().quality)
    }

    @Test
    fun `dailymotion metadata outcome`() {
        assertEquals("xc3mwva", extractDailymotionVideoId("https://www.dailymotion.com/video/xc3mwva"))
        assertEquals("xc3mwva", extractDailymotionVideoId("https://dai.ly/xc3mwva"))
        val json = """{"title":"T","owner":{"screenname":"GNUBSD 404"},
            "thumbnails":{"720":"https://s1.dmcdn.net/t.jpg"},
            "private":false,"protected_delivery":false,
            "qualities":{"auto":[{"type":"application/x-mpegURL",
            "url":"https://cdndirector.dailymotion.com/cdn/manifest/video/xc3mwva.m3u8?sec=x"}]}}"""
        val outcome = dailymotionMetadataOutcome(json)
        assertTrue(outcome is PlatformMediaOutcome.Resolved)
        outcome as PlatformMediaOutcome.Resolved
        assertEquals("GNUBSD 404", outcome.author)
        assertTrue(isHlsPlaylistUrl(outcome.options[0].url))
    }

    @Test
    fun `soundcloud hydration parse allow and block`() {
        val html = """{"apiClient":{"id":"abc123clientid"},
            "title":"محاضرة","username":"samirmoustafa",
            "artwork_url":"https://i1.sndcdn.com/art.jpg","policy":"ALLOW",
            "url":"https://api-v2.soundcloud.com/media/soundcloud:tracks:1/uuid/stream/hls",
            "preset":"aac_96k","duration":497156,"snipped":false,
            "format":{"protocol":"hls","mime_type":"audio/mp4"}}"""
        val info = parseSoundCloudHydration(html)
        assertEquals("abc123clientid", info.clientId)
        assertNotNull(info.transcodingUrl)
        assertNull(info.failure)
        val blocked = parseSoundCloudHydration("""{"policy":"BLOCK","title":"x"}""")
        assertEquals(PlatformFailureKind.NO_VIDEO_FOUND, blocked.failure)
    }

    @Test
    fun `hls playlist parse master media encrypted`() {
        val master = """
            #EXTM3U
            #EXT-X-STREAM-INF:BANDWIDTH=800000,RESOLUTION=640x360
            360/index.m3u8
            #EXT-X-STREAM-INF:BANDWIDTH=2000000,RESOLUTION=1280x720
            https://cdn.example.com/720/index.m3u8
        """.trimIndent()
        val parsedMaster = parseHlsPlaylist("https://cdn.example.com/master.m3u8", master)
        assertEquals(2, parsedMaster.variants.size)
        assertEquals("https://cdn.example.com/360/index.m3u8", parsedMaster.variants[0].url)
        assertEquals(720, parsedMaster.variants[1].height)

        val media = """
            #EXTM3U
            #EXT-X-MAP:URI="init.mp4"
            #EXTINF:6.0,
            seg0.m4s
            #EXTINF:6.0,
            /abs/seg1.m4s
            #EXT-X-ENDLIST
        """.trimIndent()
        val parsedMedia = parseHlsPlaylist("https://cdn.example.com/v/index.m3u8", media)
        assertEquals("https://cdn.example.com/v/init.mp4", parsedMedia.initSegmentUrl)
        assertEquals(2, parsedMedia.segmentUrls.size)
        assertEquals("https://cdn.example.com/abs/seg1.m4s", parsedMedia.segmentUrls[1])
        assertFalse(parsedMedia.encrypted)

        val encrypted = parseHlsPlaylist(
            "https://cdn.example.com/v/index.m3u8",
            "#EXTM3U\n#EXT-X-KEY:METHOD=SAMPLE-AES,URI=key\nseg.m4s"
        )
        assertTrue(encrypted.encrypted)
    }

    @Test
    fun `telegram embed outcome and too big`() {
        val html = """
            <a class="tgme_widget_message_owner_name"><span>Pavel Durov</span></a>
            <div class="tgme_widget_message_text">Apple finally made a phone</div>
            <i class="tgme_widget_message_video_thumb" style="background-image:url('https://cdn4.telesco.pe/file/thumb.jpg')"></i>
            <video src="https://cdn4.telesco.pe/file/abc.mp4?token=x" class="tgme_widget_message_video"></video>
        """.trimIndent()
        val outcome = telegramEmbedOutcome(html)
        assertTrue(outcome is PlatformMediaOutcome.Resolved)
        outcome as PlatformMediaOutcome.Resolved
        assertEquals("Pavel Durov", outcome.author)
        assertTrue(outcome.options[0].url.contains("abc.mp4"))
        val tooBig = telegramEmbedOutcome("<div>Media is too big</div>")
        assertEquals(
            // الجولة 16: أكبر من التضمين — لا رفض مؤقتاً.
            PlatformFailureKind.MEDIA_TOO_BIG,
            (tooBig as PlatformMediaOutcome.Failed).kind
        )
    }

    @Test
    fun `reddit dash options with audio mux`() {
        val mpd = """
            <MPD><Period>
            <AdaptationSet mimeType="video/mp4">
              <Representation bandwidth="800000" width="640" height="360" mimeType="video/mp4"><BaseURL>CMAF_360.mp4</BaseURL></Representation>
              <Representation bandwidth="2000000" width="1280" height="720" mimeType="video/mp4"><BaseURL>CMAF_720.mp4</BaseURL></Representation>
            </AdaptationSet>
            <AdaptationSet mimeType="audio/mp4">
              <Representation bandwidth="128000" mimeType="audio/mp4"><BaseURL>CMAF_AUDIO_128.mp4</BaseURL></Representation>
            </AdaptationSet>
            </Period></MPD>
        """.trimIndent()
        val options = redditDashOptions("fko4j44oa9g81", mpd)
        assertEquals(2, options.size)
        assertEquals("https://v.redd.it/fko4j44oa9g81/CMAF_720.mp4", options.last().url)
        assertTrue(options.all { it.needsAudioMux })
        assertEquals(
            "https://v.redd.it/fko4j44oa9g81/CMAF_AUDIO_128.mp4",
            options.last().audioUrl
        )
        assertEquals(
            "fko4j44oa9g81",
            extractRedditVideoId("""<shreddit-player src="https://v.redd.it/fko4j44oa9g81/HLSPlaylist.m3u8">""")
        )
    }

    @Test
    fun `pinterest page outcome both shapes`() {
        val html = """
            <meta property="og:title" content="DIY origami"/>
            <meta property="og:image" content="https://i.pinimg.com/thumb.jpg"/>
            {"full_name":"Dany Becker","videos":{"video_list":{
              "V_720P":{"url":"https://v1.pinimg.com/videos/mc/720p/94/0a/e0/abc.mp4"}}}}
        """.trimIndent()
        val outcome = pinterestPageOutcome(html)
        assertTrue(outcome is PlatformMediaOutcome.Resolved)
        outcome as PlatformMediaOutcome.Resolved
        assertEquals("Dany Becker", outcome.author)
        assertEquals(FacebookVideoQuality.P720, outcome.options[0].quality)
        val none = pinterestPageOutcome("<html>pin صورة</html>")
        assertTrue(none is PlatformMediaOutcome.Failed)
    }
}

package com.example.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * الجولة 16 حزمة A (باقي عيوب المنصات الموثقة في
 * تدقيق P2/P3 بعد جولات 12–15): درجات مدّعاة متبقية
 * (إنستغرام/تيك توك وارتفاعات مجهولة/صغيرة)، فيديوهات
 * متعددة مميزة (X/Telegram/كاروسيل إنستغرام)، تثبيت
 * Pinterest/Bandcamp/Kwai، أشكال Telegram وSnapchat،
 * SoundCloud progressive، Imgur صورة/مؤلف، Rumble
 * ترتيب حقول وبث، OK.ru رتبة، استئناف فيسبوك
 * P480/P1080، وملف غير وسائط بصدق. دروز نقية.
 */
class ContinuousRound16aTest {

    // --- درجة مقاسة لا مدّعاة ---

    @Test
    fun `measured height quality unknown and small are honest`() {
        assertEquals(
            FacebookVideoQuality.UNKNOWN, qualityForMeasuredHeight(0)
        )
        assertEquals(
            FacebookVideoQuality.SD, qualityForMeasuredHeight(240)
        )
        assertEquals(
            FacebookVideoQuality.P360, qualityForMeasuredHeight(360)
        )
        assertEquals(
            FacebookVideoQuality.P1080, qualityForMeasuredHeight(1080)
        )
    }

    @Test
    fun `instagram quality from og dimensions else unknown`() {
        val withDims = """
            <meta property="og:video:width" content="720"/>
            <meta property="og:video:height" content="1280"/>
            {"video_url":"https://scontent.cdninstagram.com/v/a.mp4"}
        """.trimIndent()
        assertEquals(
            FacebookVideoQuality.P720,
            extractInstagramMediaOptions(withDims)[0].quality
        )
        val noDims =
            """{"video_url":"https://scontent.cdninstagram.com/v/a.mp4"}"""
        assertEquals(
            FacebookVideoQuality.UNKNOWN,
            extractInstagramMediaOptions(noDims)[0].quality
        )
    }

    @Test
    fun `tiktok quality from og dimensions else unknown`() {
        val withDims = """
            <meta property="og:video:width" content="576"/>
            <meta property="og:video:height" content="1024"/>
            {"playAddr":"https://v16.tiktok.com/play.mp4"}
        """.trimIndent()
        assertEquals(
            FacebookVideoQuality.P480,
            extractTikTokVideoOptions(withDims)[0].quality
        )
    }

    @Test
    fun `archive unknown height is unknown not sd`() {
        val json = """
            {"metadata":{"title":"x"},"files":[
              {"name":"movie.mp4","size":"1000"}]}
        """.trimIndent()
        val outcome = parseArchiveOrgMetadata("item", json)
            as PlatformMediaOutcome.Resolved
        assertEquals(
            FacebookVideoQuality.UNKNOWN, outcome.options[0].quality
        )
    }

    // --- وسائط متعددة مميزة ---

    @Test
    fun `twitter multi video labeled per video`() {
        val json = """
        {"text":"t","mediaDetails":[
          {"media_url_https":"https://pbs.twimg.com/first.jpg",
           "video_info":{"variants":[
             {"content_type":"video/mp4","url":"https://video.twimg.com/1/320x564/first.mp4"}]}},
          {"media_url_https":"https://pbs.twimg.com/second.jpg",
           "video_info":{"variants":[
             {"content_type":"video/mp4","url":"https://video.twimg.com/2/320x564/second.mp4"},
             {"content_type":"video/mp4","url":"https://video.twimg.com/2/720x1280/second-hd.mp4"}]}}
         ]}
        """.trimIndent()
        val outcome = twitterSyndicationOutcome(json)
            as PlatformMediaOutcome.Resolved
        assertEquals(3, outcome.options.size)
        assertEquals("فيديو 1", outcome.options[0].label)
        assertEquals("فيديو 2", outcome.options[1].label)
        assertEquals("فيديو 2", outcome.options[2].label)
        // الافتراضي من أول فيديو لا يقفز للثاني.
        assertEquals(
            "فيديو 1", selectDefaultQualityOption(outcome.options)?.label
        )
    }

    @Test
    fun `telegram album videos labeled and preview excluded`() {
        val html = """
            <a class="tgme_widget_message_owner_name"><span>قناة</span></a>
            <video class="link_preview_video" src="https://cdn4.telesco.pe/file/preview.mp4"></video>
            <video class="tgme_widget_message_video" src="https://cdn4.telesco.pe/file/one.mp4"></video>
            <video class="tgme_widget_message_video" src="https://cdn4.telesco.pe/file/two.mp4"></video>
        """.trimIndent()
        val outcome = telegramEmbedOutcome(html)
            as PlatformMediaOutcome.Resolved
        assertEquals(2, outcome.options.size)
        assertEquals("فيديو 1", outcome.options[0].label)
        assertTrue(outcome.options[0].url.contains("one.mp4"))
        assertEquals("فيديو 2", outcome.options[1].label)
    }

    @Test
    fun `instagram carousel pinned videos labeled`() {
        val html = """
            {"shortcode":"WantedPost1",
             "video_url":"https://scontent.cdninstagram.com/v/one.mp4",
             "video_url":"https://scontent.cdninstagram.com/v/two.mp4"}
        """.trimIndent()
        val options = extractInstagramMediaOptions(html, "WantedPost1")
        assertEquals(2, options.size)
        assertEquals("فيديو 1", options[0].label)
        assertEquals("فيديو 2", options[1].label)
        // بلا تثبيت الأول فقط حتى لا تدخل مقترحات.
        assertEquals(1, extractInstagramMediaOptions(html).size)
    }

    // --- Telegram / Snapchat أشكال ---

    @Test
    fun `telegram s form and private c form`() {
        assertEquals(
            "durov" to "568",
            telegramPostRef("https://t.me/s/durov/568")
        )
        assertEquals(
            "durov" to "568",
            telegramPostRef("https://t.me/durov/568")
        )
        assertNull(telegramPostRef("https://t.me/c/123456/78"))
        assertTrue(
            isTelegramPrivatePostUrl("https://t.me/c/123456/78")
        )
        assertTrue(
            isCanonicalVideoUrl("Telegram", "https://t.me/s/durov/568")
        )
        assertFalse(isCanonicalVideoUrl("Telegram", "https://t.me/durov"))
    }

    @Test
    fun `telegram too big is not temporary block`() {
        val outcome = telegramEmbedOutcome("<div>Media is too big</div>")
        assertEquals(
            PlatformFailureKind.MEDIA_TOO_BIG,
            (outcome as PlatformMediaOutcome.Failed).kind
        )
        assertFalse(
            platformFailureShowsRecheck(PlatformFailureKind.MEDIA_TOO_BIG)
        )
        assertTrue(
            platformFailureMessage("Telegram", PlatformFailureKind.MEDIA_TOO_BIG)
                .contains("أكبر")
        )
    }

    @Test
    fun `snapchat profile is not a video url`() {
        assertTrue(
            isSnapchatVideoUrl("https://www.snapchat.com/spotlight/abc123")
        )
        assertTrue(
            isSnapchatVideoUrl("https://www.snapchat.com/@user/spotlight/abc")
        )
        assertFalse(isSnapchatVideoUrl("https://www.snapchat.com/@user"))
        assertFalse(
            isCanonicalVideoUrl("Snapchat", "https://www.snapchat.com/@user")
        )
    }

    // --- تثبيت Pinterest / Bandcamp / Kwai ---

    @Test
    fun `pinterest suggested pin video does not replace wanted`() {
        val html = """
            {"id":"111","video_list":{"V_720P":
              {"url":"https://v1.pinimg.com/videos/720p/wanted.mp4"}}}
            {"pin_id":"222","video_list":{"V_720P":
              {"url":"https://v1.pinimg.com/videos/720p/suggested.mp4"}}}
        """.trimIndent()
        val outcome = pinterestPageOutcome(html, "111")
            as PlatformMediaOutcome.Resolved
        assertEquals(1, outcome.options.size)
        assertTrue(outcome.options[0].url.contains("wanted"))
        assertEquals(
            "111",
            pinterestPinIdFromUrl("https://www.pinterest.com/pin/111/")
        )
    }

    @Test
    fun `pinterest only suggested videos fails honestly`() {
        val html = """
            {"pin_id":"222","video_list":{"V_720P":
              {"url":"https://v1.pinimg.com/videos/720p/suggested.mp4"}}}
        """.trimIndent()
        val outcome = pinterestPageOutcome(html, "111")
        assertTrue(outcome is PlatformMediaOutcome.Failed)
    }

    private fun bandcampHtml(tracks: String): String {
        val json = """{"trackinfo":[$tracks]}"""
            .replace("\"", "&quot;")
        return """<meta property="og:site_name" content="Artist"/>
            <div data-tralbum="$json"></div>"""
    }

    @Test
    fun `bandcamp track pinned by slug not first`() {
        val html = bandcampHtml(
            """{"title":"Other","title_link":"/track/other","file":{"mp3-128":"https://bc/other.mp3"}},
               {"title":"Sweden","title_link":"/track/sweden","file":{"mp3-128":"https://bc/sweden.mp3"}}"""
        )
        val outcome = parseBandcampPage(html, "sweden")
            as PlatformMediaOutcome.Resolved
        assertEquals("Sweden", outcome.title)
        assertTrue(outcome.options[0].url.contains("sweden.mp3"))
        assertEquals(
            "sweden",
            bandcampTrackSlugFromUrl("https://c418.bandcamp.com/track/sweden")
        )
    }

    @Test
    fun `bandcamp slug mismatch fails honestly`() {
        val html = bandcampHtml(
            """{"title":"Other","title_link":"/track/other","file":{"mp3-128":"https://bc/other.mp3"}}"""
        )
        assertTrue(
            parseBandcampPage(html, "sweden")
                is PlatformMediaOutcome.Failed
        )
    }

    @Test
    fun `kwai missing identity does not bypass id check`() {
        val html = """
            <script id="VideoObject">
            {"@type":"VideoObject","name":"x",
             "contentUrl":"https://kwai.example/v.mp4","height":720}
            </script>
        """.trimIndent()
        assertTrue(
            parseKwaiPage(html, "5236710577228737003")
                is PlatformMediaOutcome.Failed
        )
        val withId = """
            <script id="VideoObject">
            {"@type":"VideoObject","name":"x",
             "@id":"https://www.kwai.com/@u/video/5236710577228737003",
             "contentUrl":"https://kwai.example/v.mp4","height":720}
            </script>
        """.trimIndent()
        assertTrue(
            parseKwaiPage(withId, "5236710577228737003")
                is PlatformMediaOutcome.Resolved
        )
    }

    // --- SoundCloud / Imgur / Rumble / OK.ru ---

    @Test
    fun `soundcloud progressive preferred over hls`() {
        val html = """
            {"apiClient":{"id":"client123"}}
            {"hydratable":"sound","data":{
              "title":"Track","permalink_url":"https://soundcloud.com/a/track",
              "user":{"username":"Artist"},"policy":"ALLOW",
              "media":{"transcodings":[
                {"url":"https://api-v2.soundcloud.com/media/hls/stream/hls","preset":"opus_0_0","duration":1000,"snipped":false,"format":{"protocol":"hls"}},
                {"url":"https://api-v2.soundcloud.com/media/prog/stream/progressive","preset":"mp3_0_1","duration":1000,"snipped":false,"format":{"protocol":"progressive"}}
              ]}}}
        """.trimIndent()
        val info = parseSoundCloudHydration(html, "track")
        assertTrue(info.transcodingUrl!!.contains("progressive"))
        assertNull(info.failure)
    }

    @Test
    fun `imgur image post is not media file and author parsed`() {
        val image = """
            <meta property="og:title" content="Nice pic on Imgur"/>
            <meta property="og:image" content="https://i.imgur.com/x.jpg"/>
        """.trimIndent()
        assertEquals(
            PlatformFailureKind.NOT_MEDIA_FILE,
            (parseImgurPage(image) as PlatformMediaOutcome.Failed).kind
        )
        val video = """
            <meta property="og:title" content="Clip on Imgur"/>
            <meta name="twitter:player:stream" content="https://i.imgur.com/x.mp4"/>
            <meta property="og:video:height" content="720"/>
        """.trimIndent()
        val outcome = parseImgurPage(video)
            as PlatformMediaOutcome.Resolved
        assertEquals("Clip", outcome.author)
        assertEquals(FacebookVideoQuality.P720, outcome.options[0].quality)
    }

    @Test
    fun `rumble field order flexible and live classified`() {
        val html = """
            {"mp4":{"720":{"meta":{"size":12345,"bitrate":1000},"url":"https:\/\/rumble.example\/v720.mp4"},
                    "360":{"url":"https:\/\/rumble.example\/v360.mp4","meta":{"bitrate":500,"size":6789}}}}
        """.trimIndent()
        val outcome = parseRumbleEmbedPage(html)
            as PlatformMediaOutcome.Resolved
        assertEquals(2, outcome.options.size)
        assertEquals(FacebookVideoQuality.P720, outcome.options[0].quality)
        assertEquals(12345L, outcome.options[0].sizeBytes)
        val live = parseRumbleEmbedPage("""{"is_live":true}""")
        assertEquals(
            PlatformFailureKind.LIVE_STREAM,
            (live as PlatformMediaOutcome.Failed).kind
        )
    }

    @Test
    fun `ok ru lowest beats mobile within sd`() {
        val metadata = """{"videos":[
            {"name":"mobile","url":"https://vd695.okcdn.ru/mobile.mp4"},
            {"name":"lowest","url":"https://vd695.okcdn.ru/lowest.mp4"},
            {"name":"hd","url":"https://vd695.okcdn.ru/hd.mp4"}],
            "movie":{"title":"t"}}"""
            .replace("\"", "&quot;")
        val html = """<div data-options="{&quot;flashvars&quot;:{&quot;metadata&quot;:$metadata}}"></div>"""
            .replace("$metadata", metadata)
        val outcome = parseOkRuEmbedPage(html)
            as PlatformMediaOutcome.Resolved
        val sd = outcome.options.first {
            it.quality == FacebookVideoQuality.SD
        }
        assertTrue(sd.url.contains("lowest"))
    }

    // --- ملف غير وسائط + استئناف فيسبوك ---

    @Test
    fun `drive pdf is not media file not deleted`() {
        val outcome = parseGoogleDriveProbe(
            "1CGfuuk-tCG_EYDPgXaig0Q_913T8fOs9", 206, "application/pdf",
            "attachment; filename=\"doc.pdf\"", "bytes 0-0/1234"
        )
        assertEquals(
            PlatformFailureKind.NOT_MEDIA_FILE,
            (outcome as PlatformMediaOutcome.Failed).kind
        )
    }

    private fun facebookEfg(tagHeight: Int, assetId: Long): String {
        val json = """{"vencode_tag":"xvp_progressive.FACEBOOK..C3.$tagHeight.progressive_h264-basic-gen2_${tagHeight}p","xpv_asset_id":$assetId}"""
        return java.util.Base64.getUrlEncoder().withoutPadding()
            .encodeToString(json.toByteArray(Charsets.UTF_8))
    }

    @Test
    fun `facebook resume p480 and p1080 same file not restart`() {
        for ((height, quality) in listOf(
            480 to FacebookVideoQuality.P480,
            1080 to FacebookVideoQuality.P1080
        )) {
            val efg = facebookEfg(height, 1817208419264415L)
            val original =
                "https://video.xx.fbcdn.net/v.mp4?efg=$efg&oh=abc"
            val fresh =
                "https://video.xx.fbcdn.net/v2.mp4?efg=$efg&oh=def"
            val choice = selectResumeOption(
                listOf(ResolvedMediaOption(quality, fresh)),
                original, MediaType.VIDEO
            )
            assertTrue(
                "$height: $choice", choice is ResumeChoice.SameFile
            )
        }
    }

    @Test
    fun `audio choice follows selected labeled work`() {
        val first = ResolvedMediaOption(
            FacebookVideoQuality.P720, "https://x/1.mp4", label = "فيديو 1"
        )
        val second = ResolvedMediaOption(
            FacebookVideoQuality.P720, "https://x/2.mp4", label = "فيديو 2"
        )
        val choice = audioDownloadChoice(listOf(first, second), second)
            as DownloadKindChoice.Available
        assertEquals("https://x/2.mp4", choice.url)
        val defaultChoice = audioDownloadChoice(listOf(first, second))
            as DownloadKindChoice.Available
        assertEquals("https://x/1.mp4", defaultChoice.url)
    }

    @Test
    fun `default option stays in first labeled work`() {
        val options = listOf(
            ResolvedMediaOption(
                FacebookVideoQuality.P720, "https://x/1-hd.mp4",
                sizeBytes = 10_000, label = "فيديو 1"
            ),
            ResolvedMediaOption(
                FacebookVideoQuality.SD, "https://x/2-sd.mp4",
                sizeBytes = 100, label = "فيديو 2"
            )
        )
        assertEquals(
            "https://x/1-hd.mp4",
            selectDefaultQualityOption(options)?.url
        )
    }
}

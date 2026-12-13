package com.example.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * الجولة 14 (حزمة C) — عيوب منصات P2 من التدقيق الشامل:
 * فيسبوك أول تطابق بلا تحقق معرّف، X يدمج فيديوهات
 * التغريدة، Telegram HD مدّعاة، SoundCloud أول بيانات
 * الصفحة، Bandcamp حجم تقديري كفعلي، Drive/Dropbox SD
 * مدّعاة، ثقة مجلد شخص مضخمة، expiresAtMs لا يُقارن،
 * thumbnailUrl لا يدخل Room (ترحيله في اختبار v9)،
 * وكود ميت (قناة Instagram api/v1 وregisteredExtractorSites
 * حُذفا — لا اختبار لغياب، الحارس هو التجميع).
 */
class ContinuousRound14cTest {

    // ---- فيسبوك: التثبيت بمعرّف الفيديو المطلوب ----

    private fun fbUrl(name: String) =
        "https://video.xx.fbcdn.net/v/$name.mp4?oh=abc&oe=65F00000"

    @Test
    fun `facebook suggested video does not replace requested one`() {
        // مقترح أولاً في الصفحة بمعرّفه، ثم المطلوب بمعرّفه.
        val html = """
            <html><body>
            {"video_id":"111111111","browser_native_sd_url":"${fbUrl("suggested")}",
             "browser_native_hd_url":"${fbUrl("suggested-hd")}"}
            {"video_id":"222222222","browser_native_sd_url":"${fbUrl("wanted")}"}
            </body></html>
        """.trimIndent()
        val options = extractFacebookVideoOptions(html, "222222222")
        assertEquals(1, options.size)
        assertTrue(options[0].url.contains("wanted.mp4"))
        assertEquals(FacebookVideoQuality.SD, options[0].quality)
    }

    @Test
    fun `facebook only other-owned matches yields no options`() {
        // كل التطابقات لفيديو آخر: فشل صادق للاستراتيجية
        // التالية بدل تنزيل فيديو آخر صامتاً.
        val html = """
            <html><body>
            {"video_id":"111111111","browser_native_sd_url":"${fbUrl("other")}"}
            </body></html>
        """.trimIndent()
        assertTrue(extractFacebookVideoOptions(html, "222222222").isEmpty())
        val outcome = facebookPageOutcome(html, "222222222")
        assertTrue(outcome is FacebookPageOutcome.Failed)
    }

    @Test
    fun `facebook page without id markers keeps old behavior`() {
        // شكل صفحة بلا علامات معرّف: لا ينكسر استخراج يعمل.
        val html = """
            <html><body>
            {"browser_native_sd_url":"${fbUrl("plain")}",
             "browser_native_hd_url":"${fbUrl("plain-hd")}"}
            </body></html>
        """.trimIndent()
        val options = extractFacebookVideoOptions(html, "222222222")
        assertEquals(2, options.size)
        assertTrue(options[0].url.contains("plain.mp4"))
        assertTrue(options[1].url.contains("plain-hd.mp4"))
        // وبلا معرّف أصلاً كما كان.
        assertEquals(2, extractFacebookVideoOptions(html).size)
    }

    @Test
    fun `facebook playable url anchored to requested id`() {
        val html = """
            <html><body>
            {"video_id":"111111111","playable_url":"${fbUrl("suggested")}"}
            {"videoID":222222222,"playable_url":"${fbUrl("wanted")}"}
            </body></html>
        """.trimIndent()
        val options = extractFacebookVideoOptions(html, "222222222")
        assertEquals(1, options.size)
        assertTrue(options[0].url.contains("wanted.mp4"))
    }

    // ---- X: أول فيديو فقط ----

    @Test
    fun `twitter multi video tweet keeps first video options only`() {
        // الجولة 16: كل فيديو خياراته المميزة بتسمية —
        // التوقعات في ContinuousRound16aTest؛ هنا الغلاف
        // والأول يبقيان كما كانا.
        val json = """
        {"text":"تغريدة","user":{"name":"Kate","screen_name":"HenshawKate"},
         "mediaDetails":[
          {"media_url_https":"https://pbs.twimg.com/first.jpg",
           "video_info":{"variants":[
             {"content_type":"video/mp4","url":"https://video.twimg.com/ext_tw_video/1/pu/vid/avc1/320x564/first-sd.mp4"},
             {"content_type":"video/mp4","url":"https://video.twimg.com/ext_tw_video/1/pu/vid/avc1/720x1280/first-hd.mp4"}]}},
          {"media_url_https":"https://pbs.twimg.com/second.jpg",
           "video_info":{"variants":[
             {"content_type":"video/mp4","url":"https://video.twimg.com/ext_tw_video/2/pu/vid/avc1/480x848/second.mp4"},
             {"content_type":"video/mp4","url":"https://video.twimg.com/ext_tw_video/2/pu/vid/avc1/1080x1920/second-hd.mp4"}]}}
         ]}
        """.trimIndent()
        val outcome = twitterSyndicationOutcome(json)
        assertTrue(outcome is PlatformMediaOutcome.Resolved)
        outcome as PlatformMediaOutcome.Resolved
        assertEquals(4, outcome.options.size)
        assertTrue(outcome.options.take(2).all { it.url.contains("first") })
        assertEquals("https://pbs.twimg.com/first.jpg", outcome.thumbnailUrl)
    }

    @Test
    fun `twitter photo first then video still resolves video`() {
        val json = """
        {"text":"تغريدة","user":{"name":"Kate"},
         "mediaDetails":[
          {"media_url_https":"https://pbs.twimg.com/photo.jpg"},
          {"media_url_https":"https://pbs.twimg.com/video.jpg",
           "video_info":{"variants":[
             {"content_type":"video/mp4","url":"https://video.twimg.com/ext_tw_video/1/pu/vid/avc1/480x848/v.mp4"}]}}
         ]}
        """.trimIndent()
        val outcome = twitterSyndicationOutcome(json)
            as PlatformMediaOutcome.Resolved
        assertEquals(1, outcome.options.size)
        assertEquals("https://pbs.twimg.com/video.jpg", outcome.thumbnailUrl)
    }

    // ---- جودة غير مقاسة لا تُسمّى SD/HD ----

    @Test
    fun `telegram quality is unknown not claimed hd`() {
        val html = """
            <a class="tgme_widget_message_owner_name"><span>قناة</span></a>
            <video src="https://cdn4.telesco.pe/file/abc.mp4?token=x"></video>
        """.trimIndent()
        val outcome = telegramEmbedOutcome(html)
            as PlatformMediaOutcome.Resolved
        assertEquals(
            FacebookVideoQuality.UNKNOWN, outcome.options[0].quality
        )
        assertEquals(
            "الملف الأصلي",
            facebookQualityLabel(FacebookVideoQuality.UNKNOWN)
        )
    }

    @Test
    fun `drive and dropbox video quality is unknown not claimed sd`() {
        val drive = parseGoogleDriveProbe(
            "1CGfuuk-tCG_EYDPgXaig0Q_913T8fOs9", 206, "video/mp4",
            "attachment; filename=\"lecture.mp4\"", "bytes 0-0/9463711"
        ) as PlatformMediaOutcome.Resolved
        assertEquals(
            FacebookVideoQuality.UNKNOWN, drive.options[0].quality
        )
        assertEquals(9463711L, drive.options[0].sizeBytes)

        val dropbox = parseDropboxProbe(
            "https://www.dropbox.com/scl/fi/x/lecture.mp4?dl=1",
            206, "application/binary",
            "attachment; filename=\"lecture.mp4\"", "bytes 0-0/12345"
        ) as PlatformMediaOutcome.Resolved
        assertEquals(
            FacebookVideoQuality.UNKNOWN, dropbox.options[0].quality
        )
    }

    @Test
    fun `pinterest unknown height is not claimed hd`() {
        val html = """{"video_list":{"url":"https://v1.pinimg.com/videos/abc.mp4"}}"""
        val outcome = pinterestPageOutcome(html)
            as PlatformMediaOutcome.Resolved
        assertEquals(
            FacebookVideoQuality.UNKNOWN, outcome.options[0].quality
        )
    }

    // ---- SoundCloud: كائن المقطع نفسه ----

    private fun soundCloudHtml(
        title: String = "المحاضرة المطلوبة",
        username: String = "samirmoustafa",
        permalink: String = "https://soundcloud.com/samirmoustafa/wanted-track",
        policy: String = "ALLOW",
        trackId: Int = 2
    ) = """
        <html><body><script>window.__sc_hydration =
        [{"hydratable":"user","data":{"username":"otheruser",
          "title":"عنوان مستخدم","policy":"BLOCK",
          "artwork_url":"https://i1.sndcdn.com/user.jpg"}},
         {"hydratable":"sound","data":{"title":"$title",
          "permalink_url":"$permalink","policy":"$policy",
          "artwork_url":"https://i1.sndcdn.com/track.jpg",
          "user":{"username":"$username"},
          "media":{"transcodings":[
            {"url":"https://api-v2.soundcloud.com/media/soundcloud:tracks:$trackId/uuid/stream/hls",
             "preset":"aac_96k","duration":497156,"snipped":false,
             "format":{"protocol":"hls","mime_type":"audio/mp4"}}]}}}];
        </script></body></html>
    """.trimIndent()

    @Test
    fun `soundcloud fields come from sound object not page first`() {
        val info = parseSoundCloudHydration(soundCloudHtml(), "wanted-track")
        assertNull(info.failure)
        assertEquals("المحاضرة المطلوبة", info.title)
        assertEquals("samirmoustafa", info.author)
        assertEquals("https://i1.sndcdn.com/track.jpg", info.artworkUrl)
        assertTrue(info.transcodingUrl!!.contains("tracks:2"))
    }

    @Test
    fun `soundcloud permalink mismatch is rejected`() {
        val info = parseSoundCloudHydration(soundCloudHtml(), "another-track")
        assertEquals(PlatformFailureKind.NO_VIDEO_FOUND, info.failure)
        assertNull(info.transcodingUrl)
    }

    @Test
    fun `soundcloud set page without sound object fails honestly`() {
        val html = """
            <script>window.__sc_hydration =
            [{"hydratable":"playlist","data":{"title":"مجموعة",
              "tracks":[{"title":"أول مقطع","policy":"ALLOW"}]}}];
            </script>
        """.trimIndent()
        val info = parseSoundCloudHydration(html)
        assertEquals(PlatformFailureKind.NOT_SINGLE_VIDEO, info.failure)
        assertNull(info.transcodingUrl)
    }

    // ---- Bandcamp: لا حجم تقديري ----

    @Test
    fun `bandcamp size unknown until probed not estimated from duration`() {
        val html = """
            <html><head>
            <meta property="og:site_name" content="C418">
            </head><body>
            <div data-tralbum="{&quot;trackinfo&quot;:[{&quot;title&quot;:&quot;Sweden&quot;,&quot;duration&quot;:215.5,&quot;file&quot;:{&quot;mp3-128&quot;:&quot;https://t4.bcbits.com/stream/abc/mp3-128/890894942?p=0&quot;}}]}"></div>
            </body></html>
        """.trimIndent()
        val outcome = parseBandcampPage(html)
            as PlatformMediaOutcome.Resolved
        assertEquals(-1L, outcome.options[0].sizeBytes)
    }

    // ---- ثقة مجلد الشخص ----

    private fun personItem(
        id: String,
        artist: String,
        channel: String
    ) = MediaItemData(
        id = id, title = "محاضرة $id", artistOrDesc = "",
        mediaUri = "content://media/external/audio/media/$id",
        artworkUri = "", mediaType = MediaType.AUDIO,
        artist = artist, sourceChannel = channel
    )

    @Test
    fun `single track unrelated channel is not high confidence`() {
        // الاسم من اسم الملف لا من بيانات وصفية، والقناة
        // مختلفة تماماً عنه: لا تأكيد فلا ثقة عالية.
        val item = MediaItemData(
            id = "1",
            title = "محاضرة في الصبر - الشيخ سمير مصطفى.mp4",
            artistOrDesc = "",
            mediaUri = "content://media/external/downloads/101",
            artworkUri = "", mediaType = MediaType.VIDEO,
            sourceChannel = "قناة دروس عامة"
        )
        val result = groupPersonFolders(listOf(item))
        val group = result.groups.single()
        assertTrue(PersonSignal.NAME in group.signals)
        assertTrue(PersonSignal.CHANNEL in group.signals)
        assertEquals(PersonFolderConfidence.MEDIUM, group.confidence)
    }

    @Test
    fun `channel carrying the name corroborates high confidence`() {
        val result = groupPersonFolders(
            listOf(
                personItem(
                    "1", "سمير مصطفى", "قناة الشيخ سمير مصطفى الرسمية"
                )
            )
        )
        assertEquals(
            PersonFolderConfidence.HIGH, result.groups.single().confidence
        )
    }

    @Test
    fun `repeated name and channel across tracks corroborates`() {
        fun lecture(id: String, title: String) = MediaItemData(
            id = id, title = title, artistOrDesc = "",
            mediaUri = "content://media/external/downloads/$id",
            artworkUri = "", mediaType = MediaType.VIDEO,
            sourceChannel = "قناة دروس عامة"
        )
        val result = groupPersonFolders(
            listOf(
                lecture("1", "محاضرة الصبر - الشيخ سمير مصطفى.mp4"),
                lecture("2", "محاضرة الشكر - الشيخ سمير مصطفى.mp4")
            )
        )
        assertEquals(
            PersonFolderConfidence.HIGH, result.groups.single().confidence
        )
    }

    // ---- expiresAtMs يُقارن ----

    @Test
    fun `signed url validity compares expiry with safety margin`() {
        val now = 1_700_000_000_000L
        assertTrue(signedUrlStillValid(now + 3_600_000L, now))
        assertFalse(signedUrlStillValid(now + 60_000L, now))
        assertFalse(signedUrlStillValid(now - 1L, now))
        assertFalse(signedUrlStillValid(0L, now))
    }

    // ---- thumbnailUrl ذهاب وإياب Room ----

    @Test
    fun `download thumbnail url survives room mapping`() {
        val item = DownloadItem(
            id = "d1", url = "https://x/v.mp4", fileName = "v.mp4",
            thumbnailUrl = "https://cdn.example.com/cover.jpg"
        )
        val restored = item.toEntity().toDownloadItem()
        assertEquals(
            "https://cdn.example.com/cover.jpg", restored.thumbnailUrl
        )
    }
}

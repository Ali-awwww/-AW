package com.example.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * الجولة 34 (حزمة B) — إصلاح عيوب مستخرجات من طابور
 * كونان: كل اختبار هنا يقابل عيباً مرقماً في المهمة.
 */
class Round34bExtractorsTest {

    // ---- 1: رابط TikTok القصير لا ينزّل مقترحاً ----

    @Test
    fun `tiktok short link id comes from redirect target`() {
        assertEquals(
            "7300000000000000002",
            tikTokResolvedVideoId(
                "https://vm.tiktok.com/ZMabc123/",
                "https://www.tiktok.com/@owner/video/7300000000000000002"
            )
        )
        // معرّف الأصلي يسبق النهائي، وغيابهما null صادق.
        assertEquals(
            "7300000000000000001",
            tikTokResolvedVideoId(
                "https://www.tiktok.com/@a/video/7300000000000000001",
                "https://www.tiktok.com/@b/video/7300000000000000002"
            )
        )
        assertNull(
            tikTokResolvedVideoId(
                "https://vm.tiktok.com/ZMabc123/",
                "https://www.tiktok.com/foryou"
            )
        )
    }

    @Test
    fun `tiktok redirected page downloads wanted not suggested`() {
        // مقترح قبل المطلوب في الصفحة؛ التثبيت بمعرّف
        // رابط ما بعد التوجيه يختار المطلوب وحده.
        val html = """
            {"ItemModule":{"7300000000000000001":{"id":"7300000000000000001",
              "video":{"playAddr":"https://v16.tiktok.com/suggested.mp4"}}},
             "itemStruct":{"id":"7300000000000000002",
              "video":{"playAddr":"https://v16.tiktok.com/wanted.mp4"}}}
        """.trimIndent()
        val videoId = tikTokResolvedVideoId(
            "https://vm.tiktok.com/ZMabc123/",
            "https://www.tiktok.com/@owner/video/7300000000000000002"
        )
        val outcome = tikTokPageOutcome(
            html, videoId,
            "https://www.tiktok.com/@owner/video/7300000000000000002"
        ) as TikTokPageOutcome.Resolved
        assertEquals(1, outcome.options.size)
        assertTrue(outcome.options[0].url.contains("wanted.mp4"))
    }

    // ---- 2: اسم قناة إنستغرام من og:title لا أول full_name ----

    @Test
    fun `instagram channel og title beats earlier full name`() {
        val html = """
            {"full_name":"شخص آخر","username":"other.person"}
            <meta property="og:title" content="سمير مصطفى (@samir.mustafa) • Instagram photos and videos">
        """.trimIndent()
        assertEquals("سمير مصطفى", extractInstagramChannelName(html))
        // بلا og:title يبقى full_name احتياطاً.
        assertEquals(
            "شخص آخر",
            extractInstagramChannelName(
                "{\"full_name\":\"شخص آخر\",\"username\":\"other.person\"}"
            )
        )
    }

    // ---- 3: قناة تيك توك مثبَّتة على الفيديو المطلوب ----

    @Test
    fun `tiktok channel pinned to wanted video not suggested`() {
        val html = """
            {"ItemModule":{"7300000000000000001":{"id":"7300000000000000001",
              "author":{"uniqueId":"suggested.user","nickname":"صاحب المقترح"},
              "video":{"playAddr":"https://v16.tiktok.com/suggested.mp4"}}},
             "itemStruct":{"id":"7300000000000000002",
              "author":{"uniqueId":"owner.user","nickname":"صاحب الفيديو"},
              "video":{"playAddr":"https://v16.tiktok.com/wanted.mp4"}}}
        """.trimIndent()
        assertEquals(
            "صاحب الفيديو",
            extractTikTokChannelName(
                html,
                "https://www.tiktok.com/@owner.user/video/7300000000000000002",
                "7300000000000000002"
            )
        )
        // علامات موجودة ولا اسم للمطلوب: @user من الرابط
        // لا لقب المقترح.
        val noOwner = """
            {"ItemModule":{"7300000000000000001":{"id":"7300000000000000001",
              "author":{"uniqueId":"suggested.user","nickname":"صاحب المقترح"}}},
             "itemStruct":{"id":"7300000000000000002",
              "video":{"playAddr":"https://v16.tiktok.com/wanted.mp4"}}}
        """.trimIndent()
        assertEquals(
            "owner.user",
            extractTikTokChannelName(
                noOwner,
                "https://www.tiktok.com/@owner.user/video/7300000000000000002",
                "7300000000000000002"
            )
        )
    }

    // ---- 4: Mastodon وPeerTube يحفظان المنفذ وIPv6 ----

    @Test
    fun `url authority keeps port and ipv6 brackets`() {
        assertEquals(
            "example.org:8443",
            extractUrlAuthority("https://example.org:8443/@user/1")
        )
        assertEquals(
            "[2001:db8::1]:8443",
            extractUrlAuthority("https://[2001:DB8::1]:8443/w/abc")
        )
        assertEquals(
            "example.org",
            extractUrlAuthority("https://user@example.org/@user/1")
        )
        assertNull(extractUrlAuthority("https://example.org:99999/x"))
        assertNull(extractUrlAuthority("https://example.org:abc/x"))
    }

    @Test
    fun `mastodon and peertube refs keep instance authority`() {
        assertEquals(
            "social.example.org:8443",
            extractMastodonStatusRef(
                "https://social.example.org:8443/@user/112345678901234567"
            )?.host
        )
        assertEquals(
            "[2001:db8::2]:8443",
            extractMastodonStatusRef(
                "https://[2001:db8::2]:8443/@user/112345678901234567"
            )?.host
        )
        // نسخة معروفة بمنفذ: فحص المعروفة بالمضيف العاري
        // فيكفي معرّف قصير، والسلطة تحفظ المنفذ للجلب.
        assertEquals(
            "mastodon.social:8443",
            extractMastodonStatusRef(
                "https://mastodon.social:8443/@Gargron/12345"
            )?.host
        )
        val shortUuid = "aBcDeFgHiJkLmNoPqRsTuV"
        assertEquals(22, shortUuid.length)
        assertEquals(
            "tube.example.org:9000",
            extractPeerTubeVideoRef(
                "https://tube.example.org:9000/w/$shortUuid"
            )?.host
        )
        assertEquals(
            "[2001:db8::3]",
            extractPeerTubeVideoRef(
                "https://[2001:db8::3]/w/$shortUuid"
            )?.host
        )
        // غلاف PeerTube يُبنى على السلطة نفسها بالمنفذ.
        val ref = extractPeerTubeVideoRef(
            "https://tube.example.org:9000/w/$shortUuid"
        )!!
        val outcome = parsePeerTubeVideo(
            """{"uuid":"123e4567-e89b-12d3-a456-426614174000",
               "shortUUID":"$shortUuid","privacy":{"id":1},
               "name":"فيديو","previewPath":"/lazy-static/previews/x.jpg",
               "files":[{"fileUrl":"https://tube.example.org:9000/static/x.mp4",
                 "resolution":{"id":720},"width":1280,"height":720,
                 "size":1000}]}""",
            ref
        ) as PlatformMediaOutcome.Resolved
        assertEquals(
            "https://tube.example.org:9000/lazy-static/previews/x.jpg",
            outcome.thumbnailUrl
        )
    }

    // ---- 5: رابط Drive يحفظ resourcekey ----

    @Test
    fun `drive resourcekey reaches download and thumbnail urls`() {
        val id = "1AbC_dEfGhIjKlMnOpQrStUv"
        val key = "0-AbC_dEfGhIjKlMnOpQrSt"
        val share =
            "https://drive.google.com/file/d/$id/view?resourcekey=$key"
        assertEquals(key, extractGoogleDriveResourceKey(share))
        assertTrue(
            googleDriveDownloadUrl(id, key)
                .contains("resourcekey=$key")
        )
        assertTrue(
            googleDriveThumbnailUrl(id, key)
                .contains("resourcekey=$key")
        )
        // بلا مفتاح يبقى الرابطان كما كانا، والمشوّه يُسقط.
        assertNull(
            extractGoogleDriveResourceKey(
                "https://drive.google.com/file/d/$id/view"
            )
        )
        assertEquals(
            "https://drive.usercontent.google.com/download" +
                "?id=$id&export=download",
            googleDriveDownloadUrl(id)
        )
        assertNull(
            extractGoogleDriveResourceKey(
                "https://drive.google.com/file/d/$id/view" +
                    "?resourcekey=bad%20key%26x%3D1"
            )
        )
        // نتيجة الفحص تحمل المفتاح في خيارها وغلافها.
        val outcome = parseGoogleDriveProbe(
            fileId = id, code = 206, contentType = "video/mp4",
            contentDisposition = "attachment; filename=\"a.mp4\"",
            contentRange = "bytes 0-0/1000",
            resourceKey = key
        ) as PlatformMediaOutcome.Resolved
        assertTrue(outcome.options[0].url.contains("resourcekey=$key"))
        assertTrue(
            outcome.thumbnailUrl!!.contains("resourcekey=$key")
        )
    }

    // ---- 6: Archive بالمجلد و«+» حرفية ----

    @Test
    fun `archive same stem in different folders stays two works`() {
        val json = """
            {"metadata":{"title":"ألبوم"},
             "files":[
               {"name":"disc1/01.mp3","size":"1000","track":"1"},
               {"name":"disc2/01.mp3","size":"2000","track":"1"}]}
        """.trimIndent()
        val outcome = parseArchiveOrgMetadata("album1", json)
            as PlatformMediaOutcome.Resolved
        assertEquals(2, outcome.options.size)
        assertTrue(
            outcome.options.any { it.url.contains("disc1") }
        )
        assertTrue(
            outcome.options.any { it.url.contains("disc2") }
        )
    }

    @Test
    fun `literal plus survives archive drive and dropbox names`() {
        assertEquals(
            "a+b.mp4",
            archiveOrgRequestedFile(
                "https://archive.org/download/item1/a+b.mp4"
            )
        )
        assertEquals(
            "a b.mp4",
            archiveOrgRequestedFile(
                "https://archive.org/download/item1/a%20b.mp4"
            )
        )
        // ملف الأرشيف بـ+ يُطابَق في البيانات لا يُرفض.
        val json = """
            {"metadata":{"title":"عنصر"},
             "files":[{"name":"a+b.mp4","size":"1000","height":"720"}]}
        """.trimIndent()
        val outcome = parseArchiveOrgMetadata(
            "item1", json,
            archiveOrgRequestedFile(
                "https://archive.org/download/item1/a+b.mp4"
            )
        ) as PlatformMediaOutcome.Resolved
        assertEquals(1, outcome.options.size)

        assertEquals(
            "a+b.mp4",
            driveFileNameFromDisposition(
                "attachment; filename*=UTF-8''a+b.mp4"
            )
        )
        assertEquals(
            "a+b.mp4",
            driveFileNameFromDisposition(
                "attachment; filename=\"a+b.mp4\""
            )
        )
        assertEquals(
            "a b.mp4",
            driveFileNameFromDisposition(
                "attachment; filename*=UTF-8''a%20b.mp4"
            )
        )
        assertEquals(
            "a+b.mp4",
            dropboxFileNameFromUrl(
                "https://www.dropbox.com/scl/fi/abc/a+b.mp4?rlkey=x&dl=1"
            )
        )
        assertEquals(
            "a b.mp4",
            dropboxFileNameFromUrl(
                "https://www.dropbox.com/scl/fi/abc/a%20b.mp4?rlkey=x&dl=1"
            )
        )
    }

    // ---- 7: يوتيوب تحت 360p لا يُسقط ----

    @Test
    fun `youtube 240p only still offers sd video option`() {
        val json = """
            {"playabilityStatus":{"status":"OK"},
             "videoDetails":{"title":"قديم","author":"قناة"},
             "streamingData":{"expiresInSeconds":3600,
              "adaptiveFormats":[
                {"url":"https://rr.googlevideo.com/v240.mp4",
                 "mimeType":"video/mp4; codecs=\"avc1.42001E\"",
                 "width":426,"height":240,"contentLength":"1000"},
                {"url":"https://rr.googlevideo.com/a.m4a",
                 "mimeType":"audio/mp4; codecs=\"mp4a.40.2\"",
                 "bitrate":64000,"contentLength":"500"}]}}
        """.trimIndent()
        val outcome = youTubePlayerOutcome(json)
            as PlatformMediaOutcome.Resolved
        val sd = outcome.options.firstOrNull {
            it.quality == FacebookVideoQuality.SD
        }
        assertTrue(sd != null)
        assertTrue(sd!!.url.contains("v240.mp4"))
        assertTrue(sd.needsAudioMux)
        // الصوت فقط يبقى خياراً أخيراً أيضاً.
        assertEquals(
            FacebookVideoQuality.AUDIO_ONLY,
            outcome.options.last().quality
        )
    }

    // ---- 8: انتهاء VK بالثواني في حقل مللي ثانية ----

    @Test
    fun `vk expires seconds become milliseconds`() {
        val json = """
            {"response":{"items":[{
              "owner_id":-8906758,"id":456239217,
              "title":"فيديو","width":1280,"height":720,
              "files":{"mp4_720":
                "https://vd123.okcdn.ru/v.mp4?expires=1766000000&sig=x"}}],
             "groups":[{"id":8906758,"name":"قناة"}]}}
        """.trimIndent()
        val outcome = parseVkVideoResponse(
            json, VkVideoRef(-8906758L, 456239217L)
        ) as PlatformMediaOutcome.Resolved
        assertEquals(
            1766000000000L, outcome.options[0].expiresAtMs
        )
    }

    // ---- 9: قناة فيسبوك مثبَّتة على الفيديو المطلوب ----

    @Test
    fun `facebook channel pinned to wanted video owner`() {
        val html = """
            {"video_id":"111","owner":{"id":"1","name":"صاحب المقترح"}}
            {"video_id":"222","owner":{"id":"2","name":"صاحب الفيديو"}}
        """.trimIndent()
        assertEquals(
            "صاحب الفيديو",
            extractFacebookChannelName(html, "222")
        )
        assertEquals(
            "صاحب المقترح",
            extractFacebookChannelName(html, "111")
        )
        // مالك قبل علامة فيديوه في الكائن نفسه يُثبَّت
        // أيضاً متى كان أقرب إليها من علامة المقترح
        // (بقية كائن المقترح تفصل بينهما في الصفحة).
        val filler = "\"x\":\"" + "y".repeat(3000) + "\","
        val ownerFirst = """
            {"owner":{"id":"1","name":"صاحب المقترح"},"video_id":"111",$filler}
            {"owner":{"id":"2","name":"صاحب الفيديو"},"video_id":"222"}
        """.trimIndent()
        assertEquals(
            "صاحب الفيديو",
            extractFacebookChannelName(ownerFirst, "222")
        )
        // علامات بلا اسم للمطلوب: null لا اسم المقترح.
        val noOwner = """
            {"video_id":"111","owner":{"id":"1","name":"صاحب المقترح"}}
            {"video_id":"222","playable_url":"https://video.fbcdn.net/x.mp4"}
        """.trimIndent()
        assertNull(extractFacebookChannelName(noOwner, "222"))
        // بلا معرّف يبقى السلوك القديم.
        assertEquals(
            "صاحب المقترح", extractFacebookChannelName(html)
        )
    }

    // ---- 10: كاروسيل إنستغرام المختلط لا يفقد صوره ----

    @Test
    fun `instagram mixed carousel keeps images beside video`() {
        // فيديو بغلافه ثم صورتان، كلها مثبَّتة للمنشور.
        val html = """
            {"shortcode":"WantedPost1",
             "display_url":"https://scontent.cdninstagram.com/cover.jpg",
             "video_url":"https://scontent.cdninstagram.com/v/one.mp4",
             "display_url":"https://scontent.cdninstagram.com/p/two.jpg",
             "display_url":"https://scontent.cdninstagram.com/p/three.jpg"}
        """.trimIndent()
        val options = extractInstagramMediaOptions(html, "WantedPost1")
        assertEquals(3, options.size)
        assertEquals("فيديو 1", options[0].label)
        assertTrue(options[0].url.contains("one.mp4"))
        assertEquals("صورة 1", options[1].label)
        assertTrue(options[1].url.contains("two.jpg"))
        assertEquals("صورة 2", options[2].label)
        assertTrue(options[2].url.contains("three.jpg"))
        // الغلاف نفسه ليس خيار صورة مكرراً.
        assertTrue(options.none { it.url.contains("cover.jpg") })
    }

    @Test
    fun `instagram single video poster is not an image option`() {
        val html = """
            {"shortcode":"WantedPost1",
             "display_url":"https://scontent.cdninstagram.com/cover.jpg",
             "video_url":"https://scontent.cdninstagram.com/v/one.mp4"}
        """.trimIndent()
        val options = extractInstagramMediaOptions(html, "WantedPost1")
        assertEquals(1, options.size)
        assertTrue(options[0].url.contains("one.mp4"))
        // بلا تثبيت يبقى الأول فقط (فيديو قبل صورة).
        assertEquals(1, extractInstagramMediaOptions(html).size)
    }
}

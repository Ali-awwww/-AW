package com.example.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * حزمة batch2-share — مهام 1532 و1550 و1554 و1555:
 * مشاركة لا تصنع مرفقاً لا يفتح، وروابط ملف/قائمة/
 * صورة من ردود المنصات تُفحص مخططاً ومضيفاً عبر
 * `HttpUrl` وتُرفض إن لم تطابق المنصة/الخادم المتوقع
 * (بادئة https وحدها كانت تقبل أي مضيف غريب).
 */
class ShareAndExtractorHostPinningTest {

    // ---- 1532: قرار المشاركة ----

    @Test
    fun `share content uri stays attachment`() {
        assertEquals(
            ShareMediaDecision.Attachment(
                "content://media/external/audio/media/42"
            ),
            shareMediaDecision(
                "content://media/external/audio/media/42", "مقطع"
            )
        )
        // قصّ المسافات: content بمسافة بادئة مرفق أيضاً.
        assertEquals(
            ShareMediaDecision.Attachment(
                "content://com.android.providers.media.documents/" +
                    "document/audio%3A42"
            ),
            shareMediaDecision(
                "  content://com.android.providers.media.documents/" +
                    "document/audio%3A42  ",
                "مقطع"
            )
        )
    }

    @Test
    fun `share https with leading space is trimmed text`() {
        assertEquals(
            ShareMediaDecision.Text("https://example.com/v.mp4"),
            shareMediaDecision("  https://example.com/v.mp4 ", "مقطع")
        )
        assertEquals(
            ShareMediaDecision.Text("http://example.com/v.mp4"),
            shareMediaDecision("http://example.com/v.mp4", "مقطع")
        )
    }

    @Test
    fun `share empty and authorityless content rejected`() {
        assertEquals(
            ShareMediaDecision.Rejected,
            shareMediaDecision("", "مقطع")
        )
        assertEquals(
            ShareMediaDecision.Rejected,
            shareMediaDecision("   ", "مقطع")
        )
        assertEquals(
            ShareMediaDecision.Rejected,
            shareMediaDecision("content://", "مقطع")
        )
        assertEquals(
            ShareMediaDecision.Rejected,
            shareMediaDecision("content:///audio/42", "مقطع")
        )
    }

    @Test
    fun `share explicit path relative and file are text`() {
        // مسار صريح: كان يصير مرفقاً لا يفتح.
        assertEquals(
            ShareMediaDecision.Text(
                "مقطع\n/storage/emulated/0/Music/a.mp3"
            ),
            shareMediaDecision(
                "/storage/emulated/0/Music/a.mp3", "مقطع"
            )
        )
        // نسبي: كذلك نص لا مرفق.
        assertEquals(
            ShareMediaDecision.Text("مقطع\nMusic/a.mp3"),
            shareMediaDecision("Music/a.mp3", "مقطع")
        )
        // file:// يبقى نصاً كما كان (FileUriExposedException).
        assertEquals(
            ShareMediaDecision.Text(
                "مقطع\nfile:///storage/emulated/0/Music/a.mp3"
            ),
            shareMediaDecision(
                "file:///storage/emulated/0/Music/a.mp3", "مقطع"
            )
        )
        // مخطط غريب آخر: نص لا مرفق.
        assertEquals(
            ShareMediaDecision.Text("مقطع\nftp://example.com/a.mp3"),
            shareMediaDecision("ftp://example.com/a.mp3", "مقطع")
        )
    }

    // ---- 1550: ملف PeerTube على سلطة النسخة ----

    private fun peerTubeJson(fileUrl: String): String = """
        {"uuid":"1a45063d-669d-4390-97dd-9f09d6892f98",
         "shortUUID":"4f9qYWd4X5gE1Ffr2knZGL",
         "name":"فيديو","privacy":{"id":1},"isLive":false,
         "channel":{"displayName":"قناة"},
         "files":[{"resolution":{"id":720},"width":1280,
           "height":720,"size":1000,"fileUrl":"$fileUrl"}],
         "streamingPlaylists":[]}
    """.trimIndent()

    @Test
    fun `peertube file on instance host resolves`() {
        val ref = PeerTubeVideoRef(
            "video.blender.org",
            "1a45063d-669d-4390-97dd-9f09d6892f98"
        )
        val outcome = parsePeerTubeVideo(
            peerTubeJson(
                "https://video.blender.org/object-storage/x-720.mp4"
            ),
            ref
        )
        assertTrue(outcome is PlatformMediaOutcome.Resolved)
        // منفذ افتراضي صريح مكافئ لغيابه.
        assertTrue(
            parsePeerTubeVideo(
                peerTubeJson(
                    "https://video.blender.org:443/static/x.mp4"
                ),
                ref
            ) is PlatformMediaOutcome.Resolved
        )
    }

    @Test
    fun `peertube file on foreign host rejected`() {
        val ref = PeerTubeVideoRef(
            "video.blender.org",
            "1a45063d-669d-4390-97dd-9f09d6892f98"
        )
        fun kind(fileUrl: String): PlatformFailureKind =
            (parsePeerTubeVideo(peerTubeJson(fileUrl), ref)
                as PlatformMediaOutcome.Failed).kind
        // مضيف غريب ولو https سليم الشكل: لا خيار يُقدَّم.
        assertEquals(
            PlatformFailureKind.NO_VIDEO_FOUND,
            kind("https://evil.example/x-720.mp4")
        )
        // نطاق فرعي من النسخة ليس النسخة نفسها.
        assertEquals(
            PlatformFailureKind.NO_VIDEO_FOUND,
            kind("https://cdn.video.blender.org/x-720.mp4")
        )
        // تمويه بمعلومات مستخدم: المضيف الفعلي غريب.
        assertEquals(
            PlatformFailureKind.NO_VIDEO_FOUND,
            kind("https://video.blender.org@evil.example/x.mp4")
        )
        // http على النسخة نفسها مرفوض كما كان.
        assertEquals(
            PlatformFailureKind.NO_VIDEO_FOUND,
            kind("http://video.blender.org/static/x.mp4")
        )
        // منفذ غير منفذ النسخة: خادم آخر.
        assertEquals(
            PlatformFailureKind.NO_VIDEO_FOUND,
            kind("https://video.blender.org:8443/static/x.mp4")
        )
    }

    // ---- 1554: قائمة Rutube الرئيسية ----

    private val rutubeVideoId = "681b8a29200208fa330eb427af69c12d"

    private fun rutubeJson(masterUrl: String): String = """
        {"acl_access":{"allowed":true},"author":{"name":"RUTUBE TV"},
         "has_video":true,"is_adult":false,"is_hidden":false,
         "live_streams":{},"stream_type":null,
         "thumbnail_url":"https://pic.rtbcdn.ru/video/x.jpg",
         "title":"عنوان",
         "video_balancer":{"m3u8":"$masterUrl"},
         "video_id":"$rutubeVideoId"}
    """.trimIndent()

    @Test
    fun `rutube master on platform hosts resolves`() {
        // الشكل الحي: bl.rutube.ru.
        val live = parseRutubePlayOptions(
            rutubeJson(
                "https://bl.rutube.ru/route/$rutubeVideoId.m3u8" +
                    "?expire=1797802942"
            ),
            rutubeVideoId
        )
        assertTrue(live is RutubeParseResult.Info)
        // شبكة توصيلها المثبتة في درجات القائمة الحية.
        assertTrue(
            parseRutubePlayOptions(
                rutubeJson(
                    "https://salam-us-iptp-81.rtbcdn.ru/hls-vod/" +
                        "a/master.m3u8"
                ),
                rutubeVideoId
            ) is RutubeParseResult.Info
        )
    }

    @Test
    fun `rutube master on foreign host rejected`() {
        fun kind(masterUrl: String): PlatformFailureKind =
            (parseRutubePlayOptions(
                rutubeJson(masterUrl), rutubeVideoId
            ) as RutubeParseResult.Failed).kind
        assertEquals(
            PlatformFailureKind.NO_VIDEO_FOUND,
            kind("https://evil.example/route/x.m3u8")
        )
        // لاحقة مشابهة ليست نطاقاً فرعياً.
        assertEquals(
            PlatformFailureKind.NO_VIDEO_FOUND,
            kind("https://rutube.ru.evil.example/x.m3u8")
        )
        assertEquals(
            PlatformFailureKind.NO_VIDEO_FOUND,
            kind("https://notrutube.ru/x.m3u8")
        )
        // تمويه بمعلومات مستخدم.
        assertEquals(
            PlatformFailureKind.NO_VIDEO_FOUND,
            kind("https://bl.rutube.ru@evil.example/x.m3u8")
        )
        // http مرفوض كما كان.
        assertEquals(
            PlatformFailureKind.NO_VIDEO_FOUND,
            kind("http://bl.rutube.ru/route/x.m3u8")
        )
    }

    // ---- 1555: صورة Spreaker المصغرة ----

    private fun spreakerJson(
        imageOriginalUrl: String,
        imageUrl: String
    ): String = """
        {"response":{"episode":{
          "episode_id":75635519,"type":"RECORDED",
          "title":"حلقة","download_enabled":true,
          "has_video":false,
          "image_original_url":"$imageOriginalUrl",
          "image_url":"$imageUrl",
          "download_url":"https://api.spreaker.com/v2/episodes/75635519/download.mp3",
          "playback_url":"https://api.spreaker.com/v2/episodes/75635519/play.mp3",
          "show":{"title":"برنامج"}
        }}}
    """.trimIndent()

    @Test
    fun `spreaker thumbnail on evidenced cdn kept`() {
        // الشكل الحي المثبت في الجولة 32.
        val outcome = parseSpreakerResponse(
            spreakerJson(
                "https://d3wo5wojvuv7l.cloudfront.net/" +
                    "images.spreaker.com/original/x.jpg",
                "https://d3wo5wojvuv7l.cloudfront.net/" +
                    "t_square_limited_160/images.spreaker.com/" +
                    "original/x.jpg"
            ),
            "75635519"
        ) as PlatformMediaOutcome.Resolved
        assertEquals(
            "https://d3wo5wojvuv7l.cloudfront.net/" +
                "images.spreaker.com/original/x.jpg",
            outcome.thumbnailUrl
        )
        // نطاق المنصة نفسه مشروع أيضاً.
        val onPlatform = parseSpreakerResponse(
            spreakerJson(
                "https://images.spreaker.com/original/x.jpg",
                ""
            ),
            "75635519"
        ) as PlatformMediaOutcome.Resolved
        assertEquals(
            "https://images.spreaker.com/original/x.jpg",
            onPlatform.thumbnailUrl
        )
    }

    @Test
    fun `spreaker thumbnail on foreign host dropped`() {
        // غريب في الأصلية: يسقط إلى الاحتياطية المشروعة.
        val fallback = parseSpreakerResponse(
            spreakerJson(
                "https://evil.example/x.jpg",
                "https://d3wo5wojvuv7l.cloudfront.net/" +
                    "t_square_limited_160/images.spreaker.com/" +
                    "original/x.jpg"
            ),
            "75635519"
        ) as PlatformMediaOutcome.Resolved
        assertTrue(
            fallback.thumbnailUrl!!.contains("cloudfront.net")
        )
        // توزيع CloudFront آخر ولو بمسار مشابه: مرفوض.
        val otherDistribution = parseSpreakerResponse(
            spreakerJson(
                "https://d9999999999999.cloudfront.net/" +
                    "images.spreaker.com/original/x.jpg",
                "https://evil.example/y.jpg"
            ),
            "75635519"
        ) as PlatformMediaOutcome.Resolved
        assertNull(otherDistribution.thumbnailUrl)
        // التوزيع المثبت بمسار غير أصل Spreaker: مرفوض.
        val wrongPath = parseSpreakerResponse(
            spreakerJson(
                "https://d3wo5wojvuv7l.cloudfront.net/" +
                    "other/original/x.jpg",
                ""
            ),
            "75635519"
        ) as PlatformMediaOutcome.Resolved
        assertNull(wrongPath.thumbnailUrl)
        // http مرفوض كما كان، والحلقة نفسها لا تموت بصورة.
        val httpThumb = parseSpreakerResponse(
            spreakerJson(
                "http://d3wo5wojvuv7l.cloudfront.net/" +
                    "images.spreaker.com/original/x.jpg",
                ""
            ),
            "75635519"
        ) as PlatformMediaOutcome.Resolved
        assertNull(httpThumb.thumbnailUrl)
        assertEquals(1, httpThumb.options.size)
    }
}

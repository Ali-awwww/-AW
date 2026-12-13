package com.example.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * الجولة 19 (حزمة B) — عيوب منصات باقية من التدقيق
 * الشامل، بعد التحقق من كل بند في الكود الحالي والتحقق
 * الحي بطلب يحاكي الهاتف (gzip فقط، بلا كوكيز، بلا
 * Accept-Encoding يدوي — 2026-12-13):
 * - X: طيّ متغيرات الدرجة نفسها (4K يُحذف خلف 1080p).
 * - Telegram: أبعاد مقاسة من غلاف embed لا UNKNOWN.
 * - SoundCloud: شكل apiClient الحي كسر client_id كلياً،
 *   وHLS أول ظهور لا أعلى بت‌ريت.
 * - Bandcamp: طول صفحة HTML لا يُحسب حجم ملف.
 * - Drive/Dropbox: حجم 200 من Content-Length، والجودة
 *   UNKNOWN بصدق كما ثبت حياً (206 بحجم فعلي).
 */
class ContinuousRound19bTest {

    // ---- X: كل متغير خياره بأبعاده المقاسة ----

    @Test
    fun `twitter same quality bucket variants are not folded`() {
        // شكل حي: 1920x1080 و3840x2160 كلاهما P1080،
        // والمصفوفة تصاعدية البت‌ريت فالأول كان يفوز
        // ويُحذف 4K صامتاً.
        val json = """
        {"text":"t","user":{"name":"NASA"},"mediaDetails":[
          {"media_url_https":"https://pbs.twimg.com/v.jpg",
           "video_info":{"variants":[
             {"content_type":"application/x-mpegURL","url":"https://video.twimg.com/pl.m3u8"},
             {"bitrate":256000,"content_type":"video/mp4","url":"https://video.twimg.com/amplify_video/1/vid/avc1/480x270/a.mp4"},
             {"bitrate":832000,"content_type":"video/mp4","url":"https://video.twimg.com/amplify_video/1/vid/avc1/640x360/b.mp4"},
             {"bitrate":10368000,"content_type":"video/mp4","url":"https://video.twimg.com/amplify_video/1/vid/avc1/1920x1080/c.mp4"},
             {"bitrate":25128000,"content_type":"video/mp4","url":"https://video.twimg.com/amplify_video/1/vid/avc1/3840x2160/d.mp4"}]}}
         ]}
        """.trimIndent()
        val outcome = twitterSyndicationOutcome(json)
            as PlatformMediaOutcome.Resolved
        assertEquals(4, outcome.options.size)
        val fourK = outcome.options.last()
        assertEquals(3840, fourK.width)
        assertEquals(2160, fourK.height)
        assertEquals(FacebookVideoQuality.P1080, fourK.quality)
        assertEquals("3840×2160", resolvedOptionQualityLabel(fourK))
        // الافتراضي يبقى الأصغر لا يقفز للأكبر.
        assertEquals(
            "480×270",
            resolvedOptionQualityLabel(
                selectDefaultQualityOption(outcome.options)!!
            )
        )
    }

    @Test
    fun `twitter duplicate dimensions keep highest bitrate`() {
        val json = """
        {"text":"t","mediaDetails":[
          {"video_info":{"variants":[
             {"bitrate":500000,"content_type":"video/mp4","url":"https://video.twimg.com/1/720x720/low.mp4"},
             {"bitrate":2000000,"content_type":"video/mp4","url":"https://video.twimg.com/1/720x720/high.mp4"}]}}
         ]}
        """.trimIndent()
        val outcome = twitterSyndicationOutcome(json)
            as PlatformMediaOutcome.Resolved
        assertEquals(1, outcome.options.size)
        assertTrue(outcome.options[0].url.contains("high.mp4"))
        assertEquals(720, outcome.options[0].width)
    }

    @Test
    fun `twitter variant without dimensions falls to unknown last`() {
        val json = """
        {"text":"t","mediaDetails":[
          {"video_info":{"variants":[
             {"content_type":"video/mp4","url":"https://video.twimg.com/1/plain.mp4"},
             {"bitrate":900000,"content_type":"video/mp4","url":"https://video.twimg.com/1/480x852/sd.mp4"}]}}
         ]}
        """.trimIndent()
        val outcome = twitterSyndicationOutcome(json)
            as PlatformMediaOutcome.Resolved
        assertEquals(2, outcome.options.size)
        assertEquals(
            FacebookVideoQuality.UNKNOWN, outcome.options.last().quality
        )
        assertEquals(0, outcome.options.last().width)
    }

    // ---- Telegram: أبعاد الغلاف المقاسة ----

    @Test
    fun `telegram wrap dimensions derive measured height`() {
        // قيم حية طابقت tkhd تماماً.
        assertEquals(
            1920 to 1080,
            telegramWrapDimensions("width:1920px;padding-top:56.25%")
        )
        assertEquals(
            1920 to 1920,
            telegramWrapDimensions("width:1920px;padding-top:100%")
        )
        assertEquals(
            1280 to 720,
            telegramWrapDimensions("width:1280px;padding-top:56.25%")
        )
        assertEquals(
            496 to 661,
            telegramWrapDimensions(
                "width:496px;padding-top:133.33333333333%"
            )
        )
        assertNull(telegramWrapDimensions("width:100%"))
        assertNull(telegramWrapDimensions("padding-top:56.25%"))
        assertNull(
            telegramWrapDimensions("width:8px;padding-top:56.25%")
        )
    }

    @Test
    fun `telegram quality from measured wrap not unknown`() {
        val html = """
            <a class="tgme_widget_message_owner_name"><span>قناة</span></a>
            <div class="tgme_widget_message_video_wrap" style="width:1920px;padding-top:56.25%">
              <video src="https://cdn4.telesco.pe/file/abc.mp4?token=x" class="tgme_widget_message_video js-message_video" width="100%" height="100%"></video>
            </div>
        """.trimIndent()
        val outcome = telegramEmbedOutcome(html)
            as PlatformMediaOutcome.Resolved
        assertEquals(
            FacebookVideoQuality.P1080, outcome.options[0].quality
        )
        assertEquals(1920, outcome.options[0].width)
        assertEquals(1080, outcome.options[0].height)
        assertEquals(
            "1920×1080", resolvedOptionQualityLabel(outcome.options[0])
        )
    }

    @Test
    fun `telegram album each video keeps its own dimensions`() {
        val html = """
            <div class="tgme_widget_message_video_wrap" style="width:720px;padding-top:100%">
              <video class="tgme_widget_message_video" src="https://cdn4.telesco.pe/file/one.mp4"></video>
            </div>
            <div class="tgme_widget_message_video_wrap" style="width:496px;padding-top:133.33333333333%">
              <video class="tgme_widget_message_video" src="https://cdn4.telesco.pe/file/two.mp4"></video>
            </div>
            <video class="link_preview_video" src="https://cdn4.telesco.pe/file/preview.mp4"></video>
        """.trimIndent()
        val outcome = telegramEmbedOutcome(html)
            as PlatformMediaOutcome.Resolved
        assertEquals(2, outcome.options.size)
        assertEquals(720, outcome.options[0].width)
        assertEquals(720, outcome.options[0].height)
        assertEquals(496, outcome.options[1].width)
        assertEquals(661, outcome.options[1].height)
        assertEquals("فيديو 1", outcome.options[0].label)
        assertEquals("فيديو 2", outcome.options[1].label)
    }

    @Test
    fun `telegram without wrap stays unknown honestly`() {
        val html = """
            <video src="https://cdn4.telesco.pe/file/abc.mp4"></video>
        """.trimIndent()
        val outcome = telegramEmbedOutcome(html)
            as PlatformMediaOutcome.Resolved
        assertEquals(
            FacebookVideoQuality.UNKNOWN, outcome.options[0].quality
        )
        assertEquals(0, outcome.options[0].width)
    }

    // ---- SoundCloud: client_id الحي + ترتيب HLS ----

    private fun soundCloudLiveHtml(transcodings: String) = """
        <script>window.__sc_hydration =
        [{"hydratable":"apiClient","data":{"id":"liveClientId123","isExpiring":true}},
         {"hydratable":"user","data":{"username":"otheruser"}},
         {"hydratable":"sound","data":{
           "artwork_url":"https://i1.sndcdn.com/track.jpg",
           "permalink":"wanted-track",
           "permalink_url":"https://soundcloud.com/artist/wanted-track",
           "policy":"MONETIZE","title":"المقطع المطلوب",
           "user":{"username":"artist"},
           "media":{"transcodings":[$transcodings]}}}];
        </script>
    """.trimIndent()

    @Test
    fun `soundcloud client id from live hydration shape`() {
        val html = soundCloudLiveHtml(
            """{"url":"https://api-v2.soundcloud.com/media/soundcloud:tracks:1/uuid/stream/hls","preset":"aac_160k","duration":1000,"snipped":false,"format":{"protocol":"hls","mime_type":"audio/mp4"}}"""
        )
        val info = parseSoundCloudHydration(html, "wanted-track")
        assertEquals("liveClientId123", info.clientId)
        assertNull(info.failure)
        assertEquals("المقطع المطلوب", info.title)
        assertEquals("artist", info.author)
    }

    @Test
    fun `soundcloud hls picks highest declared bitrate not first`() {
        // ترتيب معكوس عن الحي قصداً: الأضعف أولاً.
        val html = soundCloudLiveHtml(
            """
            {"url":"https://api-v2.soundcloud.com/media/abr/stream/hls","preset":"abr_sq","duration":1000,"snipped":false,"format":{"protocol":"hls"}},
            {"url":"https://api-v2.soundcloud.com/media/aac96/stream/hls","preset":"aac_96k","duration":1000,"snipped":false,"format":{"protocol":"hls"}},
            {"url":"https://api-v2.soundcloud.com/media/aac160/stream/hls","preset":"aac_160k","duration":1000,"snipped":false,"format":{"protocol":"hls"}}
            """.trimIndent()
        )
        val info = parseSoundCloudHydration(html, "wanted-track")
        assertTrue(info.transcodingUrl!!.contains("/aac160/"))
        assertEquals(160, soundCloudPresetRankKbps("aac_160k"))
        assertEquals(96, soundCloudPresetRankKbps("aac_96k"))
        assertEquals(128, soundCloudPresetRankKbps("mp3_0_1"))
        assertEquals(64, soundCloudPresetRankKbps("opus_0_0"))
    }

    @Test
    fun `soundcloud encrypted and snipped hls never win ranking`() {
        val html = soundCloudLiveHtml(
            """
            {"url":"https://api-v2.soundcloud.com/media/enc/stream/hls","preset":"ctr-encrypted-hls","duration":1000,"snipped":false,"format":{"protocol":"hls"}},
            {"url":"https://api-v2.soundcloud.com/media/snip/stream/hls","preset":"aac_160k","duration":1000,"snipped":true,"format":{"protocol":"hls"}},
            {"url":"https://api-v2.soundcloud.com/media/aac96/stream/hls","preset":"aac_96k","duration":1000,"snipped":false,"format":{"protocol":"hls"}}
            """.trimIndent()
        )
        val info = parseSoundCloudHydration(html, "wanted-track")
        assertTrue(info.transcodingUrl!!.contains("/aac96/"))
    }

    // ---- Bandcamp: طول HTML ليس حجم ملف ----

    @Test
    fun `remote probe html length is not a file size`() {
        assertEquals(
            -1L,
            remoteProbeSizeBytes(200, "text/html; charset=utf-8", null, "12345")
        )
        assertEquals(
            -1L,
            remoteProbeSizeBytes(
                206, "text/html", "bytes 0-0/12345", "1"
            )
        )
        // الشكل الحي لملف Bandcamp: 206 صوتي بحجم كامل.
        assertEquals(
            3512496L,
            remoteProbeSizeBytes(
                206, "audio/mpeg", "bytes 0-0/3512496", "1"
            )
        )
        assertEquals(
            3512496L,
            remoteProbeSizeBytes(200, "audio/mpeg", null, "3512496")
        )
        assertEquals(
            -1L, remoteProbeSizeBytes(403, "audio/mpeg", null, "100")
        )
    }

    // ---- Drive/Dropbox: حجم 200 الفعلي وUNKNOWN صادقة ----

    @Test
    fun `drive 200 without range uses content length size`() {
        val outcome = parseGoogleDriveProbe(
            fileId = "1CGfuuk-tCG_EYDPgXaig0Q_913T8fOs9",
            code = 200,
            contentType = "video/mp4",
            contentDisposition = "attachment; filename=\"lecture.mp4\"",
            contentRange = null,
            contentLength = 9463711L
        ) as PlatformMediaOutcome.Resolved
        assertEquals(9463711L, outcome.options[0].sizeBytes)
        assertEquals(
            FacebookVideoQuality.UNKNOWN, outcome.options[0].quality
        )
    }

    @Test
    fun `drive 206 range length is never claimed as file size`() {
        val outcome = parseGoogleDriveProbe(
            fileId = "1CGfuuk-tCG_EYDPgXaig0Q_913T8fOs9",
            code = 206,
            contentType = "video/mp4",
            contentDisposition = "attachment; filename=\"lecture.mp4\"",
            contentRange = null,
            contentLength = 1L
        ) as PlatformMediaOutcome.Resolved
        assertEquals(-1L, outcome.options[0].sizeBytes)
    }

    @Test
    fun `dropbox 200 without range uses content length size`() {
        val outcome = parseDropboxProbe(
            directUrl = "https://www.dropbox.com/scl/fi/x/lecture.mp4?dl=1",
            code = 200,
            contentType = "application/binary",
            contentDisposition = "attachment; filename=\"lecture.mp4\"",
            contentRange = null,
            contentLength = 44791188L
        ) as PlatformMediaOutcome.Resolved
        assertEquals(44791188L, outcome.options[0].sizeBytes)
        assertEquals(
            FacebookVideoQuality.UNKNOWN, outcome.options[0].quality
        )
    }

    @Test
    fun `dropbox 206 without range stays unknown size`() {
        val outcome = parseDropboxProbe(
            directUrl = "https://www.dropbox.com/scl/fi/x/lecture.mp4?dl=1",
            code = 206,
            contentType = "application/binary",
            contentDisposition = "attachment; filename=\"lecture.mp4\"",
            contentRange = null,
            contentLength = 1L
        ) as PlatformMediaOutcome.Resolved
        assertEquals(-1L, outcome.options[0].sizeBytes)
    }
}

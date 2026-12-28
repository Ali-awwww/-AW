package com.example.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * دفعة 7 — عيوب كونان في المستخرجات:
 * 1658 Coub بلا مضيف، 1977 نقطة أخيرة في المضيف،
 * 2000 مسارات Rumble الكلمية، 2001 نسبة أبعاد Bluesky،
 * 2193 تفضيل mp3 في عمل Archive.org الواحد،
 * 2247 Mastodon بلا مضيف، 2253 DASH فيسبوك بلا فحص fbcdn.
 */
class Batch7ExtractorsTest {

    // ---- 1658: روابط ملفات Coub وغلافه بلا فحص مضيف ----

    private fun coubJson(shareUrl: String, template: String): String = """
        {"permalink":"abc123","title":"Loop","banned":false,
         "channel":{"title":"Chan","banned":false},
         "dimensions":{"big":[640,360]},
         "image_versions":{"template":"$template"},
         "file_versions":{"share":{"default":"$shareUrl"},
           "html5":{"audio":{"high":{"url":"https://cdn.example.com/a.mp3","size":10}}}}}
    """.trimIndent()

    @Test
    fun `1658 coub file and thumbnail urls without host are rejected`() {
        for (bad in listOf("https://", "https:///x.mp4", "https://?expire=1")) {
            val outcome = parseCoubResponse(
                coubJson(bad, "https://cdn.example.com/pic/%{version}.jpg"),
                "abc123"
            ) as PlatformMediaOutcome.Resolved
            // خيار share المكسور لا يظهر؛ يبقى الصوت السليم وحده.
            assertEquals(
                "share=$bad",
                listOf("https://cdn.example.com/a.mp3"),
                outcome.options.map { it.url }
            )
            val thumbOutcome = parseCoubResponse(
                coubJson("https://cdn.example.com/share.mp4", bad),
                "abc123"
            ) as PlatformMediaOutcome.Resolved
            assertNull("template=$bad", thumbOutcome.thumbnailUrl)
        }
        // رابط Coub سليم يمرّ ملفاً وغلافاً.
        val ok = parseCoubResponse(
            coubJson(
                "https://coub-attachments.akamaized.net/share/abc123.mp4",
                "https://coub-attachments.akamaized.net/pic/%{version}.jpg"
            ),
            "abc123"
        ) as PlatformMediaOutcome.Resolved
        assertEquals(2, ok.options.size)
        assertEquals(
            "https://coub-attachments.akamaized.net/pic/big.jpg",
            ok.thumbnailUrl
        )
    }

    // ---- 1977: مضيف منصة بنقطة أخيرة ----

    @Test
    fun `1977 trailing dot host is detected and upgraded`() {
        assertEquals(
            "www.youtube.com",
            extractUrlHost("https://www.youtube.com./watch?v=x")
        )
        assertEquals(
            "YouTube",
            detectExternalPlatform("https://www.youtube.com./watch?v=x")
        )
        assertEquals(
            "https://youtube.com./watch?v=x",
            upgradeKnownPlatformToHttps("http://youtube.com./watch?v=x")
        )
        // السلطة والمطابقة المباشرة للمضيف أيضاً.
        assertEquals(
            "mastodon.social:8443",
            extractUrlAuthority("https://mastodon.social.:8443/@a/1")
        )
        assertTrue(
            isHttpsUrlOnAuthority(
                "https://files.example.com./v.mp4",
                "files.example.com"
            )
        )
        assertTrue(isHostOrSubdomain("bl.rutube.ru.", "rutube.ru"))
        assertFalse(isHostOrSubdomain("rutube.ru.evil.example", "rutube.ru"))
    }

    // ---- 2000: مسارات Rumble الكلمية ----

    @Test
    fun `2000 rumble word paths are not single videos`() {
        assertFalse(isRumbleVideoUrl("https://rumble.com/videos"))
        assertFalse(isRumbleVideoUrl("https://rumble.com/video"))
        assertTrue(
            isRumbleVideoUrl(
                "https://rumble.com/v1laoqz-ft-mini-dr1.html"
            )
        )
        assertTrue(isRumbleVideoUrl("https://rumble.com/embed/v1laoqz/"))
        // معرّف مجرّد برقم وصيغة شرطة بلا .html يبقيان فيديو.
        assertTrue(isRumbleVideoUrl("https://rumble.com/v1laoqz"))
        assertTrue(
            isRumbleVideoUrl("https://rumble.com/v1laoqz-ft-mini-dr1")
        )
    }

    // ---- 2001: نسبة أبعاد Bluesky ليست بكسلات ----

    @Test
    fun `2001 bluesky aspect ratio fallback quality is honest`() {
        fun info(w: Int, h: Int) = BlueskyVideoInfo(
            playlistUrl = "https://video.bsky.app/x/playlist.m3u8",
            title = null,
            author = null,
            thumbnailUrl = null,
            aspectWidth = w,
            aspectHeight = h
        )
        assertEquals(
            FacebookVideoQuality.UNKNOWN,
            blueskyVideoOptions(info(16, 9), null)[0].quality
        )
        assertEquals(
            FacebookVideoQuality.UNKNOWN,
            blueskyVideoOptions(info(9, 16), null)[0].quality
        )
        assertEquals(
            FacebookVideoQuality.P1080,
            blueskyVideoOptions(info(2800, 1610), null)[0].quality
        )
        // أبعاد بكسل حقيقية صغيرة تبقى مقاسة.
        assertEquals(
            FacebookVideoQuality.P360,
            blueskyVideoOptions(info(640, 360), null)[0].quality
        )
    }

    // ---- 2193: عمل Archive.org صوتي واحد flac+mp3 ----

    @Test
    fun `2193 archive single audio work prefers mp3 over flac`() {
        val outcome = parseArchiveOrgMetadata(
            "item1",
            """
            {"metadata":{"title":"درس"},
             "files":[
              {"name":"lesson.flac","size":"30000000"},
              {"name":"lesson.mp3","size":"5000000"}
             ]}
            """.trimIndent()
        ) as PlatformMediaOutcome.Resolved
        assertEquals(1, outcome.options.size)
        assertTrue(outcome.options[0].url.endsWith("/lesson.mp3"))
    }

    // ---- 2247: روابط Mastodon بلا مضيف ----

    private fun mastodonJson(mediaUrl: String, previewUrl: String): String = """
        {"id":"117634749643899696","visibility":"public",
         "content":"<p>hi</p>",
         "account":{"username":"Gargron","display_name":"Eugen"},
         "media_attachments":[{
           "type":"video","url":"$mediaUrl",
           "preview_url":"$previewUrl",
           "meta":{"original":{"width":720,"height":1280}}}],
         "reblog":null}
    """.trimIndent()

    private val mastodonRef =
        MastodonStatusRef("mastodon.social", "Gargron", "117634749643899696")

    @Test
    fun `2247 mastodon media and preview urls without host are rejected`() {
        for (bad in listOf("https://", "https:///x.mp4")) {
            val outcome = parseMastodonStatus(
                mastodonJson(bad, "https://files.example.com/p.png"),
                mastodonRef
            )
            assertTrue(
                "url=$bad",
                outcome is PlatformMediaOutcome.Failed
            )
            val previewOutcome = parseMastodonStatus(
                mastodonJson("https://files.example.com/v.mp4", bad),
                mastodonRef
            ) as PlatformMediaOutcome.Resolved
            assertNull("preview=$bad", previewOutcome.thumbnailUrl)
        }
        // وسائط فدرالية على مضيف ملفات بعيد مشروعة وتمرّ.
        val ok = parseMastodonStatus(
            mastodonJson(
                "https://media.remote-instance.example/v.mp4",
                "https://media.remote-instance.example/p.png"
            ),
            mastodonRef
        ) as PlatformMediaOutcome.Resolved
        assertEquals(
            "https://media.remote-instance.example/v.mp4",
            ok.options[0].url
        )
        assertEquals(
            "https://media.remote-instance.example/p.png",
            ok.thumbnailUrl
        )
    }

    // ---- 2253: روابط DASH في فيسبوك تتجاوز فحص الوسائط ----

    private fun dashXmlHtml(): String {
        fun rep(
            width: Int,
            height: Int,
            mime: String,
            url: String
        ): String =
            "<Representation bandwidth=\\\"1000\\\" codecs=\\\"avc1.4d401f\\\" " +
                "mimeType=\\\"$mime\\\" width=\\\"$width\\\" " +
                "height=\\\"$height\\\"><BaseURL>$url</BaseURL></Representation>"
        val mpd = "<MPD><Period>" +
            rep(640, 360, "video/mp4", "https://evil.example.com/v/360.mp4?oe=1") +
            rep(1280, 720, "video/mp4", "http://video.xx.fbcdn.net/v/720.mp4?oe=1") +
            rep(
                1920, 1080, "video/mp4",
                "https://video.xx.fbcdn.net/v/1080.mp4?oe=695A1234"
            ) +
            rep(0, 0, "audio/mp4", "https://evil.example.com/a/audio.mp4?oe=1") +
            "</Period></MPD>"
        return "<html><body>\"dash_manifest\":\"$mpd\"</body></html>"
    }

    private fun dashJsonHtml(): String {
        fun rep(width: Int, height: Int, url: String): String =
            "{\\\"codecs\\\":\\\"avc1.4d401f\\\",\\\"width\\\":$width," +
                "\\\"height\\\":$height,\\\"bandwidth\\\":1000," +
                "\\\"baseUrl\\\":\\\"$url\\\"}"
        val manifest = "{\\\"video\\\":[" +
            rep(640, 360, "https://evil.example.com/v/360.mp4?oe=1") + "," +
            rep(1280, 720, "http://scontent.xx.fbcdn.net/v/720.mp4?oe=1") + "," +
            rep(1920, 1080, "https://scontent.xx.fbcdn.net/v/1080.mp4?oe=695A1234") +
            "],\\\"audio\\\":[" +
            "{\\\"codecs\\\":\\\"mp4a.40.2\\\",\\\"bandwidth\\\":128000," +
            "\\\"mimeType\\\":\\\"audio/mp4\\\"," +
            "\\\"baseUrl\\\":\\\"https://evil.example.com/a/audio.mp4?oe=1\\\"}]}"
        return "<html><body>\"dash_manifest\":\"$manifest\"</body></html>"
    }

    @Test
    fun `2253 facebook dash reps must pass fbcdn media check`() {
        for (html in listOf(dashXmlHtml(), dashJsonHtml())) {
            val options = parseFacebookDashOptions(html)
            // المضيف الغريب وhttp مرفوضان فيديو وصوتاً؛
            // يبقى رابط fbcdn الصالح وحده بلا صوت غريب.
            assertEquals(html.take(80), 1, options.size)
            assertEquals(FacebookVideoQuality.P1080, options[0].quality)
            assertTrue(options[0].url.contains("xx.fbcdn.net"))
            assertNull(options[0].audioUrl)
            assertFalse(options[0].needsAudioMux)
        }
    }
}
